package dimblend.experience.compat.firefighting;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import com.simibubi.create.content.fluids.FluidPropagator;
import com.simibubi.create.content.fluids.FluidTransportBehaviour;
import com.simibubi.create.content.fluids.PipeConnection;
import com.simibubi.create.content.fluids.pipes.FluidPipeBlock;
import com.simibubi.create.content.fluids.pipes.VanillaFluidTargets;
import com.simibubi.create.content.fluids.pump.PumpBlock;
import com.simibubi.create.content.fluids.pump.PumpBlockEntity;
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.BehaviourType;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import net.createmod.catnip.data.Pair;
import net.createmod.catnip.math.BlockFace;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.SectionPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.jetbrains.annotations.Nullable;

/**
 * 虚空超频抽水机的管网布压（与 Create 6.0.10 {@code PumpBlockEntity} 的
 * {@code distributePressureTo} 同构，只修掉 addon 自带的三个 BFS 缺陷，并把"每 tick
 * 无脑叠压"换成幂等同步）。
 *
 * <h2>为什么不能直接调 addon 的 {@code distributePressureTo}</h2>
 * <ol>
 *   <li>它的 {@code hasReachedValidOutputEndpoint} 不认 {@code FluidPropagator.isOpenEnd}，
 *       开口管道拿不到压力，机器内部罐满着不动；</li>
 *   <li>它先判 {@code getPipe} 再判能力，把同时带 {@code FluidTransportBehaviour} 与
 *       {@code Capabilities.FluidHandler.BLOCK} 的端点（消防水带）当死路；</li>
 *   <li>每 tick 直接 {@code addPressure} 且无清理，压力无限累加、不给新管建连接、
 *       退出超频/换出口面也不释放压力。本类改为"算目标压力表 → 稳态零操作 →
 *       拓扑变化只按压力纪元逐面释放本机贡献再重布"。</li>
 * </ol>
 *
 * <p><b>开口管道政策：</b>识别 {@code FluidPropagator.isOpenEnd} 只是为了镜像 Create
 * {@code PumpBlockEntity#hasReachedValidEndpoint} 的端点判定，让非 YAT 世界里的开口管道
 * 照常按 Create 语义把流体倒出去。在装有 YAT 的世界（本整合包 / TrainTripWorld）里，
 * 脏水排放仍由 {@code FluidRoutingWaterMixin} 逐端点校验
 * {@code WaterRules.acceptsDirtyPipeWater}：开口端被拒绝时调用
 * {@code PipeWaterStatus.reject} 并保持出口格为空气。这里只负责给管网布压，
 * 不会绕过脏水白名单或改变任何排放政策。</p>
 *
 * <p>本类只依赖 Create / catnip / 原版 / NeoForge，不引用 {@code createfirefightingadd}
 * 的任何类型（mixin 目标类缺席时仍可安全加载）。</p>
 */
public final class WaterIntakeVoidPipes {

    /**
     * 每个 ServerLevel 当前活跃（已布压且仍在维持）的虚空抽水机：抽水机位置 → 它自己的压力表
     * 与所在区块引用。用于共享管网释放时识别还有没有别的虚空抽水机在供压，以及区块不再
     * FULL 加载时主动收尾（并直接把原区块对象标脏，避免掉出 FULL 后拿不到区块而丢存档）。
     */
    private static final Map<ServerLevel, Map<BlockPos, ActiveIntake>> ACTIVE_INTAKES = new WeakHashMap<>();

    /** 活跃抽水机：压力表 + 最近一次仍处于 FULL 时的区块引用（仅内存，不落盘）。 */
    private record ActiveIntake(PressureTracker tracker, @Nullable LevelChunk chunk) { }

    /**
     * 释放时管道所在区块尚未加载（或已不在 FULL 层）的按面待释放贡献；
     * 持久化在 {@link PendingReleaseData} 中，区块重新加载 / 回到 FULL 后由
     * {@link #onChunkLoad} 与 {@link #onLevelTick} 补做按面减法。
     */
    private static final String PENDING_RELEASE_KEY = "dimblend_void_pipe_releases";

    /** 每个关卡已加载的待释放数据（只在确实存在 pending 或首次入队时触及 SavedData）。 */
    private static final Map<ServerLevel, PendingReleaseData> PENDING_DATA = new WeakHashMap<>();

    /** 首次探测标记：空表时 onLevelTick/onChunkLoad 不再反复访问数据存储。 */
    private static final Set<ServerLevel> PROBED_LEVELS = Collections.newSetFromMap(new WeakHashMap<>());

    /**
     * 跨区块卸载 / 存档重启保留的待释放记录：逐面保存本机实际贡献的压力量与压力纪元，
     * 同一面同一纪元多次贡献求和；不同纪元的贡献分开存，释放时按纪元校验后再减。
     */
    static final class PendingReleaseData extends SavedData {

        record PendingKey(BlockPos pos, Direction face, boolean inward, long epoch) { }

        private static final SavedData.Factory<PendingReleaseData> FACTORY =
                new SavedData.Factory<>(PendingReleaseData::new, PendingReleaseData::load, null);

        private final Map<PendingKey, Float> contributions = new HashMap<>();

        static PendingReleaseData load(CompoundTag tag, HolderLookup.Provider registries) {
            PendingReleaseData data = new PendingReleaseData();
            for (Tag value : tag.getList("contributions", Tag.TAG_COMPOUND)) {
                CompoundTag entry = (CompoundTag) value;
                int faceIndex = entry.getInt("face");
                float pressure = entry.getFloat("pressure");
                if (faceIndex < 0 || faceIndex >= Direction.values().length || pressure <= 0.01F) {
                    continue;
                }
                BlockPos pos = new BlockPos(entry.getInt("x"), entry.getInt("y"), entry.getInt("z"));
                long epoch = entry.getLong("epoch");
                if (epoch == 0L) {
                    continue;
                }
                PendingKey key = new PendingKey(pos, Direction.from3DDataValue(faceIndex),
                        entry.getBoolean("inward"), epoch);
                data.contributions.merge(key, pressure, Float::sum);
            }
            return data;
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            ListTag contributionList = new ListTag();
            for (Map.Entry<PendingKey, Float> entry : contributions.entrySet()) {
                PendingKey key = entry.getKey();
                CompoundTag item = new CompoundTag();
                item.putInt("x", key.pos().getX());
                item.putInt("y", key.pos().getY());
                item.putInt("z", key.pos().getZ());
                item.putInt("face", key.face().get3DDataValue());
                item.putBoolean("inward", key.inward());
                item.putLong("epoch", key.epoch());
                item.putFloat("pressure", entry.getValue());
                contributionList.add(item);
            }
            tag.put("contributions", contributionList);
            return tag;
        }

        boolean isEmpty() {
            return contributions.isEmpty();
        }

        void addContribution(BlockFace face, boolean inward, float amount, long epoch) {
            if (amount <= 0.01F) {
                return;
            }
            PendingKey key = new PendingKey(face.getPos().immutable(), face.getFace(), inward, epoch);
            contributions.merge(key, amount, (first, second) -> first + second);
            setDirty();
        }

        void removeContribution(PendingKey key) {
            if (contributions.remove(key) != null) {
                setDirty();
            }
        }

        Map<PendingKey, Float> contributions() {
            return Collections.unmodifiableMap(contributions);
        }
    }

    /** 某个管道侧面应施加的压力：{@code inward} 为 true 表示流体从该侧进入管道。 */
    public record FacePressure(boolean inward, float pressure) { }

    /** 本抽水机实际加到某个管面上的压力量、方向以及当时管道的压力纪元。 */
    public record AppliedContribution(boolean inward, float pressure, long epoch) { }

    /** 挂在抽水机 BE 自己的 mixin 字段上：退出世界即随 BE 回收，零静态表。 */
    public static final class PressureTracker {

        private Direction lastOutFace;

        private Map<BlockFace, FacePressure> lastApplied = Map.of();

        /**
         * 本抽水机实际加到每个管面上的压力量（不是目标值）及其压力纪元。共享管网上别的泵/
         * 抽水机也可能叠压，所以释放时只能减掉自己真正加进去、且尚未被 Create 清掉的那一份。
         */
        private Map<BlockFace, AppliedContribution> contributed = Map.of();

        public boolean hasApplied() {
            return !this.lastApplied.isEmpty() || !this.contributed.isEmpty();
        }

        public Direction lastOutFace() {
            return this.lastOutFace;
        }

        public Map<BlockFace, AppliedContribution> contributions() {
            return this.contributed;
        }

        private boolean matchesTopology(Direction outFace, Map<BlockFace, FacePressure> desired) {
            return this.lastOutFace == outFace && this.lastApplied.equals(desired);
        }

        private void recordApplied(Direction outFace, Map<BlockFace, FacePressure> desired,
                Map<BlockFace, AppliedContribution> nextContributed) {
            this.lastOutFace = outFace;
            this.lastApplied = Map.copyOf(desired);
            this.contributed = Map.copyOf(nextContributed);
        }

        private void recordContribution(BlockFace face, boolean inward, float delta, float currentBefore,
                long epoch) {
            if (delta <= 0.01F) {
                return;
            }
            AppliedContribution old = this.contributed.get(face);
            float total;
            if (old != null && old.inward() == inward && old.epoch() == epoch) {
                total = currentBefore < old.pressure() - 0.01F ? delta : old.pressure() + delta;
            } else {
                total = delta;
            }
            Map<BlockFace, AppliedContribution> next = new HashMap<>(this.contributed);
            next.put(face, new AppliedContribution(inward, total, epoch));
            this.contributed = Map.copyOf(next);
        }

        private void clear() {
            this.lastOutFace = null;
            this.lastApplied = Map.of();
            this.contributed = Map.of();
        }

        /** 把出口面与逐面贡献（含压力纪元）写成 NBT；无贡献时不写空列表。 */
        public CompoundTag saveToTag() {
            CompoundTag tag = new CompoundTag();
            if (this.lastOutFace != null) {
                tag.putInt("outFace", this.lastOutFace.get3DDataValue());
            }
            ListTag list = new ListTag();
            for (Map.Entry<BlockFace, AppliedContribution> entry : this.contributed.entrySet()) {
                AppliedContribution contribution = entry.getValue();
                if (contribution.pressure() <= 0.01F) {
                    continue;
                }
                BlockFace face = entry.getKey();
                CompoundTag item = new CompoundTag();
                item.putInt("x", face.getPos().getX());
                item.putInt("y", face.getPos().getY());
                item.putInt("z", face.getPos().getZ());
                item.putInt("face", face.getFace().get3DDataValue());
                item.putBoolean("inward", contribution.inward());
                item.putFloat("pressure", contribution.pressure());
                item.putLong("epoch", contribution.epoch());
                list.add(item);
            }
            if (!list.isEmpty()) {
                tag.put("contributions", list);
            }
            return tag;
        }

        /**
         * 从 NBT 恢复出口面与逐面贡献。只恢复释放所需的贡献表；{@code lastApplied} 留空，
         * 重载后第一拍 {@code maintainPressure} 会识别为拓扑不匹配，先按纪元精确释放旧贡献再重布。
         */
        public void loadFromTag(CompoundTag tag) {
            this.lastOutFace = null;
            this.lastApplied = Map.of();
            this.contributed = Map.of();
            if (tag == null || tag.isEmpty()) {
                return;
            }
            if (tag.contains("outFace", Tag.TAG_INT)) {
                int outFaceIndex = tag.getInt("outFace");
                if (outFaceIndex >= 0 && outFaceIndex < Direction.values().length) {
                    this.lastOutFace = Direction.from3DDataValue(outFaceIndex);
                }
            }
            Map<BlockFace, AppliedContribution> loaded = new HashMap<>();
            for (Tag value : tag.getList("contributions", Tag.TAG_COMPOUND)) {
                CompoundTag item = (CompoundTag) value;
                int faceIndex = item.getInt("face");
                float pressure = item.getFloat("pressure");
                if (faceIndex < 0 || faceIndex >= Direction.values().length || pressure <= 0.01F) {
                    continue;
                }
                BlockPos pos = new BlockPos(item.getInt("x"), item.getInt("y"), item.getInt("z"));
                BlockFace face = new BlockFace(pos, Direction.from3DDataValue(faceIndex));
                long epoch = item.getLong("epoch");
                if (epoch == 0L) {
                    continue;
                }
                loaded.put(face, new AppliedContribution(item.getBoolean("inward"), pressure, epoch));
            }
            this.contributed = Map.copyOf(loaded);
        }
    }

    /**
     * 拆除 / 区块卸载时由 {@code SmartBlockEntity#setRemoved → invalidate → forEachBehaviour(unload)}
     * 回调，释放本机布下的管网压力。挂在 BE 自己的 behaviours 上，不引入静态表。
     */
    public static final class UnloadHook extends BlockEntityBehaviour {

        private static final BehaviourType<UnloadHook> TYPE =
                new BehaviourType<>("dimblend_void_intake_unload");

        private final WaterIntakeVoidAccess intake;

        public UnloadHook(SmartBlockEntity blockEntity, WaterIntakeVoidAccess intake) {
            super(blockEntity);
            this.intake = intake;
        }

        @Override
        public BehaviourType<?> getType() {
            return TYPE;
        }

        @Override
        public void unload() {
            if (this.blockEntity.getLevel() instanceof ServerLevel serverLevel) {
                this.intake.dimblend$releaseVoidPipePressure(serverLevel);
            }
        }
    }

    /**
     * 每 tick 由抽水机 mixin 调一次：只在"压力表/拓扑变了或管道压力被清掉"时动手，
     * 稳态下只做一次内存比较和若干压力读值，不调 {@code addPressure}、不刷 {@code sendData()}。
     */
    public static boolean maintainPressure(ServerLevel level, BlockPos intakePos, Direction outFace,
            PressureTracker tracker) {
        if (outFace == null) {
            return releasePressure(level, intakePos, tracker);
        }
        boolean changed = false;
        if (tracker.lastOutFace != null && tracker.lastOutFace != outFace && tracker.hasApplied()) {
            if (releasePressure(level, intakePos, tracker)) {
                changed = true;
            }
        }
        Map<BlockFace, FacePressure> desired = computeDesired(level, intakePos, outFace);
        if (desired.isEmpty()) {
            boolean released = releasePressure(level, intakePos, tracker);
            return changed || released;
        }
        if (tracker.matchesTopology(outFace, desired)
                && allCurrentPressuresAtLeast(level, tracker, desired)) {
            registerActive(level, intakePos, tracker);
            return changed;
        }
        if (tracker.hasApplied() && !tracker.matchesTopology(outFace, desired)) {
            // 拓扑变化（或重载后 lastApplied 为空）只释放本机自己按纪元校验的贡献，
            // 绝不整网 propagateChangedPipe：否则共享管网上的普通 Create 机械泵压力会被顺手清掉。
            Map<BlockFace, AppliedContribution> oldContributed = tracker.contributed;
            Direction oldOut = tracker.lastOutFace;
            tracker.clear();
            markIntakeDirty(level, intakePos, null);
            BlockPos oldOutPos = oldOut == null ? null : intakePos.relative(oldOut);
            releaseApplied(level, oldOutPos, oldContributed);
        }
        Map<BlockFace, AppliedContribution> nextContributed = new HashMap<>();
        for (Map.Entry<BlockFace, FacePressure> entry : desired.entrySet()) {
            BlockFace face = entry.getKey();
            FacePressure target = entry.getValue();
            if (!level.isLoaded(face.getPos())) {
                continue;
            }
            FluidTransportBehaviour pipe = FluidPropagator.getPipe(level, face.getPos());
            if (pipe == null) {
                continue;
            }
            long epoch = pressureEpochOf(pipe);
            PipeConnection connection = pipe.getConnection(face.getFace());
            float current = connection == null ? 0.0F : connection.getPressure().get(target.inward());
            AppliedContribution old = tracker.contributed.get(face);
            float oldPressure = old != null && old.inward() == target.inward() && old.epoch() == epoch
                    ? old.pressure() : 0.0F;
            float delta = target.pressure() - current;
            if (delta <= 0.01F) {
                if (oldPressure > 0.01F && current >= oldPressure - 0.01F) {
                    nextContributed.put(face, new AppliedContribution(target.inward(), oldPressure, epoch));
                }
                continue;
            }
            pipe.addPressure(face.getFace(), target.inward(), delta);
            pipe.blockEntity.setChanged();
            float total = oldPressure > 0.01F && current >= oldPressure - 0.01F
                    ? oldPressure + delta : delta;
            nextContributed.put(face, new AppliedContribution(target.inward(), total, epoch));
        }
        tracker.recordApplied(outFace, desired, nextContributed);
        registerActive(level, intakePos, tracker);
        markIntakeDirty(level, intakePos, null);
        return true;
    }

    /** 退出超频 / 出口面改变 / 出口不再是管道 / BE 拆除或卸载时，按面释放本机贡献的压力。 */
    public static boolean releasePressure(ServerLevel level, BlockPos intakePos, PressureTracker tracker) {
        return releasePressure(level, intakePos, tracker, null);
    }

    public static boolean releasePressure(ServerLevel level, BlockPos intakePos, PressureTracker tracker,
            @Nullable LevelChunk hintChunk) {
        if (!tracker.hasApplied()) {
            tracker.clear();
            unregisterActive(level, intakePos, tracker);
            return false;
        }
        Direction oldOut = tracker.lastOutFace;
        Map<BlockFace, AppliedContribution> contributed = tracker.contributed;
        tracker.clear();
        unregisterActive(level, intakePos, tracker);
        if (oldOut == null && contributed.isEmpty()) {
            markIntakeDirty(level, intakePos, hintChunk);
            return true;
        }
        BlockPos oldOutPos = oldOut == null ? null : intakePos.relative(oldOut);
        releaseApplied(level, oldOutPos, contributed);
        prunePendingIfEmpty(level);
        markIntakeDirty(level, intakePos, hintChunk);
        return true;
    }

    /**
     * 抽水机 BE 的压力表刚被本类改动：同时标脏 BE 与其所在区块。
     * 区块掉出 FULL / 正在卸载时 {@code getChunkNow} 已拿不到它，因此优先使用调用方手里的
     * 区块提示（卸载事件里的区块或活跃表里缓存的区块引用），否则仅在区块仍加载时走回退查找。
     */
    private static void markIntakeDirty(ServerLevel level, BlockPos intakePos, @Nullable LevelChunk hintChunk) {
        LevelChunk chunk = hintChunk != null ? hintChunk : level.getChunkSource().getChunkNow(
                SectionPos.blockToSectionCoord(intakePos.getX()),
                SectionPos.blockToSectionCoord(intakePos.getZ()));
        if (chunk != null) {
            BlockEntity be = chunk.getBlockEntity(intakePos);
            if (be != null) {
                be.setChanged();
            }
            chunk.setUnsaved(true);
            return;
        }
        if (level.isLoaded(intakePos)) {
            BlockEntity be = level.getBlockEntity(intakePos);
            if (be != null) {
                be.setChanged();
            }
        }
    }

    /**
     * 兼容旧调用保留的安全空实现：逐面贡献与压力纪元现在随抽水机 BE 的 NBT 持久化
     * （{@code DimBlendVoidPipeApplied}），重载后统一走 {@link #releasePressure} 的逐面纪元校验减法。
     * 旧的无 tracker 整网重置回退会误伤同网的普通 Create 机械泵，已移除。
     */
    public static void releasePressureAt(ServerLevel level, BlockPos intakePos, Direction outFace) {
    }

    /** 由 {@code DimBlend} 在 Create 在场时注册一次：区块卸载/加载/失载时维护虚空抽水机的管网压力。 */
    public static void registerUnloadListener() {
        NeoForge.EVENT_BUS.addListener(WaterIntakeVoidPipes::onChunkUnload);
        NeoForge.EVENT_BUS.addListener(WaterIntakeVoidPipes::onChunkLoad);
        NeoForge.EVENT_BUS.addListener(WaterIntakeVoidPipes::onLevelTick);
        NeoForge.EVENT_BUS.addListener(WaterIntakeVoidPipes::onLevelUnload);
    }

    private static void onChunkUnload(ChunkEvent.Unload event) {
        if (!(event.getLevel() instanceof ServerLevel serverLevel)
                || !(event.getChunk() instanceof LevelChunk chunk)) {
            return;
        }
        releaseActiveIntakesInChunk(serverLevel, chunk);
        List<WaterIntakeVoidAccess> intakes = new ArrayList<>();
        for (BlockEntity blockEntity : chunk.getBlockEntities().values()) {
            if (blockEntity instanceof WaterIntakeVoidAccess access) {
                intakes.add(access);
            }
        }
        for (WaterIntakeVoidAccess access : intakes) {
            access.dimblend$releaseVoidPipePressure(serverLevel, chunk);
        }
    }

    private static void onChunkLoad(ChunkEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel level)
                || !(event.getChunk() instanceof LevelChunk chunk)) {
            return;
        }
        drainPendingForChunk(level, chunk.getPos().x, chunk.getPos().z);
    }

    /**
     * 每 tick 兜底两件事：抽水机所在区块掉出 FULL 加载层（ticket level &gt; 33）但尚未触发
     * {@code ChunkEvent.Unload} 时立刻释放它的压力；待释放的管道所在区块回到 FULL 后补做按面释放。
     */
    private static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        Map<BlockPos, ActiveIntake> active = ACTIVE_INTAKES.get(level);
        if (active != null && !active.isEmpty()) {
            List<Map.Entry<BlockPos, ActiveIntake>> snapshot = new ArrayList<>(active.entrySet());
            for (Map.Entry<BlockPos, ActiveIntake> entry : snapshot) {
                if (!level.isLoaded(entry.getKey())) {
                    ActiveIntake intake = entry.getValue();
                    releasePressure(level, entry.getKey(), intake.tracker(), intake.chunk());
                }
            }
        }
        PendingReleaseData pending = pendingData(level);
        if (pending == null || pending.isEmpty()) {
            return;
        }
        Set<Long> readyChunks = new HashSet<>();
        for (PendingReleaseData.PendingKey key : pending.contributions().keySet()) {
            BlockPos pos = key.pos();
            int chunkX = pos.getX() >> 4;
            int chunkZ = pos.getZ() >> 4;
            if (level.getChunkSource().getChunkNow(chunkX, chunkZ) != null) {
                readyChunks.add(ChunkPos.asLong(chunkX, chunkZ));
            }
        }
        for (long chunk : readyChunks) {
            drainPendingForChunk(level, ChunkPos.getX(chunk), ChunkPos.getZ(chunk));
        }
    }

    private static PendingReleaseData pendingData(ServerLevel level) {
        PendingReleaseData cached = PENDING_DATA.get(level);
        if (cached != null) {
            return cached;
        }
        if (PROBED_LEVELS.contains(level)) {
            return null;
        }
        PROBED_LEVELS.add(level);
        PendingReleaseData loaded = level.getDataStorage().get(PendingReleaseData.FACTORY, PENDING_RELEASE_KEY);
        if (loaded == null || loaded.isEmpty()) {
            return null;
        }
        PENDING_DATA.put(level, loaded);
        return loaded;
    }

    private static PendingReleaseData pendingDataForWrite(ServerLevel level) {
        PendingReleaseData cached = PENDING_DATA.get(level);
        if (cached != null) {
            return cached;
        }
        PROBED_LEVELS.add(level);
        PendingReleaseData data = level.getDataStorage().computeIfAbsent(PendingReleaseData.FACTORY, PENDING_RELEASE_KEY);
        PENDING_DATA.put(level, data);
        return data;
    }

    private static void prunePendingIfEmpty(ServerLevel level) {
        PendingReleaseData data = PENDING_DATA.get(level);
        if (data != null && data.isEmpty()) {
            PENDING_DATA.remove(level);
        }
    }

    /**
     * 补齐某个已加载区块里的待释放面贡献；未就绪的（区块不在 FULL 或管道 BE 还没建）保留到下一 tick 再试。
     */
    private static void drainPendingForChunk(ServerLevel level, int chunkX, int chunkZ) {
        PendingReleaseData data = pendingData(level);
        if (data == null || data.isEmpty()) {
            return;
        }
        List<PendingReleaseData.PendingKey> matchingContributions = new ArrayList<>();
        for (PendingReleaseData.PendingKey key : data.contributions().keySet()) {
            if ((key.pos().getX() >> 4) == chunkX && (key.pos().getZ() >> 4) == chunkZ) {
                matchingContributions.add(key);
            }
        }
        if (matchingContributions.isEmpty()) {
            return;
        }
        Set<BlockPos> touched = new HashSet<>();
        boolean changed = false;
        for (PendingReleaseData.PendingKey key : matchingContributions) {
            BlockPos pos = key.pos();
            if (!level.isLoaded(pos)) {
                continue;
            }
            FluidTransportBehaviour pipe = FluidPropagator.getPipe(level, pos);
            if (pipe == null) {
                if (FluidPipeBlock.isPipe(level.getBlockState(pos))) {
                    continue;
                }
                data.removeContribution(key);
                continue;
            }
            float amount = data.contributions().getOrDefault(key, 0.0F);
            if (amount <= 0.01F) {
                data.removeContribution(key);
                continue;
            }
            touched.add(pos);
            subtractContribution(level, new BlockFace(pos, key.face()), key.inward(), amount, key.epoch());
            data.removeContribution(key);
            changed = true;
        }
        if (changed) {
            finishRelease(level, touched, null);
        }
        prunePendingIfEmpty(level);
    }

    private static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) {
            PENDING_DATA.remove(level);
            PROBED_LEVELS.remove(level);
            ACTIVE_INTAKES.remove(level);
        }
    }

    private static void registerActive(ServerLevel level, BlockPos intakePos, PressureTracker tracker) {
        Map<BlockPos, ActiveIntake> active = ACTIVE_INTAKES.computeIfAbsent(level, ignored -> new HashMap<>());
        BlockPos key = intakePos.immutable();
        LevelChunk chunk = level.getChunkSource().getChunkNow(
                SectionPos.blockToSectionCoord(intakePos.getX()),
                SectionPos.blockToSectionCoord(intakePos.getZ()));
        ActiveIntake previous = active.get(key);
        if (chunk == null && previous != null && previous.tracker() == tracker) {
            chunk = previous.chunk();
        }
        active.put(key, new ActiveIntake(tracker, chunk));
    }

    private static void unregisterActive(ServerLevel level, BlockPos intakePos, PressureTracker tracker) {
        Map<BlockPos, ActiveIntake> active = ACTIVE_INTAKES.get(level);
        if (active == null) {
            return;
        }
        ActiveIntake current = active.get(intakePos);
        if (current != null && current.tracker() == tracker) {
            active.remove(intakePos);
            if (active.isEmpty()) {
                ACTIVE_INTAKES.remove(level);
            }
        }
    }

    private static void releaseActiveIntakesInChunk(ServerLevel level, LevelChunk hintChunk) {
        Map<BlockPos, ActiveIntake> active = ACTIVE_INTAKES.get(level);
        if (active == null || active.isEmpty()) {
            return;
        }
        int chunkX = hintChunk.getPos().x;
        int chunkZ = hintChunk.getPos().z;
        List<Map.Entry<BlockPos, ActiveIntake>> matches = new ArrayList<>();
        for (Map.Entry<BlockPos, ActiveIntake> entry : active.entrySet()) {
            BlockPos pos = entry.getKey();
            if ((pos.getX() >> 4) == chunkX && (pos.getZ() >> 4) == chunkZ) {
                matches.add(entry);
            }
        }
        for (Map.Entry<BlockPos, ActiveIntake> entry : matches) {
            releasePressure(level, entry.getKey(), entry.getValue().tracker(), hintChunk);
        }
    }

    /**
     * 立即释放：逐面减掉本机实际贡献的压力量并与管道当前压力纪元校验；管道所在面区块未加载时
     * 带着纪元转入持久化待释放表。绝不整网 wipe：只有所有触碰面都不再有 &gt;0.01F 残余压力时
     * 才调用 {@code propagateChangedPipe} 让 Create 清理 FluidNetwork。
     */
    private static void releaseApplied(ServerLevel level, BlockPos oldOutPos,
            Map<BlockFace, AppliedContribution> contributed) {
        if (contributed.isEmpty()) {
            return;
        }
        Set<BlockPos> touched = new HashSet<>();
        boolean subtracted = false;
        for (Map.Entry<BlockFace, AppliedContribution> entry : contributed.entrySet()) {
            AppliedContribution contribution = entry.getValue();
            float amount = contribution.pressure();
            if (amount <= 0.01F) {
                continue;
            }
            BlockFace face = entry.getKey();
            touched.add(face.getPos());
            if (!level.isLoaded(face.getPos())) {
                pendingDataForWrite(level).addContribution(face, contribution.inward(), amount,
                        contribution.epoch());
                continue;
            }
            if (subtractContribution(level, face, contribution.inward(), amount, contribution.epoch())) {
                subtracted = true;
            }
        }
        if (subtracted) {
            if (oldOutPos != null) {
                touched.add(oldOutPos);
            }
            finishRelease(level, touched, null);
        }
    }

    /**
     * 逐面减掉一份归因明确的压力贡献。只减 {@code contributed} 中记录的自己的份额，
     * 同一面上其它来源（普通 Create 机械泵 / 另一个虚空抽水机 / 手动预埋）的压力原样保留。
     * 若管道当前压力纪元与贡献时不同，说明 Create 已经清掉/重建过这份压力，直接跳过，
     * 绝不能把新压力源（例如 wipe 后重新布压的机械泵）当成自己的份额减掉。
     * 返回本次调用是否真的从管道上减掉了压力。
     */
    private static boolean subtractContribution(ServerLevel level, BlockFace face, boolean inward,
            float contributed, long expectedEpoch) {
        if (contributed <= 0.01F || !level.isLoaded(face.getPos())) {
            return false;
        }
        FluidTransportBehaviour pipe = FluidPropagator.getPipe(level, face.getPos());
        if (pipe == null) {
            return false;
        }
        long currentEpoch = pressureEpochOf(pipe);
        if (expectedEpoch == 0L || currentEpoch == 0L || currentEpoch != expectedEpoch) {
            return false;
        }
        PipeConnection connection = pipe.getConnection(face.getFace());
        if (connection == null) {
            return false;
        }
        float current = connection.getPressure().get(inward);
        if (current <= 0.0F) {
            return false;
        }
        float remove = Math.min(current, contributed);
        if (remove <= 0.01F) {
            return false;
        }
        float delta = current - remove <= 0.01F ? -current : -remove;
        pipe.addPressure(face.getFace(), inward, delta);
        pipe.blockEntity.setChanged();
        return true;
    }

    /**
     * 释放收尾：先让仍在活跃的重叠虚空抽水机按目标压力接管，再检查是否还有任何
     * &gt;0.01F 的残余压力；只有全零时才让 Create 清理网络，避免误伤普通机械泵。
     */
    private static void finishRelease(ServerLevel level, Set<BlockPos> touched, PressureTracker exclude) {
        if (anyOtherActiveIntakeOverlaps(level, touched, exclude)) {
            reapplyOverlappingActiveIntakes(level, touched, exclude);
        }
        if (anyPressureInPositions(level, touched)) {
            return;
        }
        BlockPos root = findLoadedPipe(level, touched);
        if (root == null) {
            return;
        }
        Set<BlockPos> network = collectConnectedPipePositions(level, root);
        if (anyPressureInPositions(level, network)) {
            return;
        }
        FluidPropagator.propagateChangedPipe(level, root, level.getBlockState(root));
    }

    private static BlockPos findLoadedPipe(ServerLevel level, Set<BlockPos> positions) {
        for (BlockPos pos : positions) {
            if (level.isLoaded(pos) && FluidPropagator.getPipe(level, pos) != null) {
                return pos;
            }
        }
        return null;
    }

    private static boolean anyOtherActiveIntakeOverlaps(ServerLevel level, Set<BlockPos> touched,
            PressureTracker exclude) {
        Map<BlockPos, ActiveIntake> active = ACTIVE_INTAKES.get(level);
        if (active == null || active.isEmpty()) {
            return false;
        }
        for (ActiveIntake activeIntake : active.values()) {
            PressureTracker other = activeIntake == null ? null : activeIntake.tracker();
            if (other == null || other == exclude || !other.hasApplied()) {
                continue;
            }
            for (BlockFace face : other.lastApplied.keySet()) {
                if (touched.contains(face.getPos())) {
                    return true;
                }
            }
            for (BlockFace face : other.contributed.keySet()) {
                if (touched.contains(face.getPos())) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void reapplyOverlappingActiveIntakes(ServerLevel level, Set<BlockPos> touched,
            PressureTracker exclude) {
        Map<BlockPos, ActiveIntake> active = ACTIVE_INTAKES.get(level);
        if (active == null || active.isEmpty()) {
            return;
        }
        for (Map.Entry<BlockPos, ActiveIntake> activeEntry : new ArrayList<>(active.entrySet())) {
            BlockPos otherPos = activeEntry.getKey();
            ActiveIntake activeIntake = activeEntry.getValue();
            PressureTracker other = activeIntake == null ? null : activeIntake.tracker();
            if (other == null || other == exclude || other.lastApplied.isEmpty()) {
                continue;
            }
            boolean overlaps = false;
            for (BlockFace face : other.lastApplied.keySet()) {
                if (touched.contains(face.getPos())) {
                    overlaps = true;
                    break;
                }
            }
            if (!overlaps) {
                continue;
            }
            boolean mutated = false;
            for (Map.Entry<BlockFace, FacePressure> entry : other.lastApplied.entrySet()) {
                BlockFace face = entry.getKey();
                FacePressure target = entry.getValue();
                if (!level.isLoaded(face.getPos())) {
                    continue;
                }
                FluidTransportBehaviour pipe = FluidPropagator.getPipe(level, face.getPos());
                if (pipe == null) {
                    continue;
                }
                PipeConnection connection = pipe.getConnection(face.getFace());
                if (connection == null) {
                    continue;
                }
                long epoch = pressureEpochOf(pipe);
                float current = connection.getPressure().get(target.inward());
                float delta = target.pressure() - current;
                if (delta <= 0.01F) {
                    continue;
                }
                pipe.addPressure(face.getFace(), target.inward(), delta);
                pipe.blockEntity.setChanged();
                other.recordContribution(face, target.inward(), delta, current, epoch);
                mutated = true;
            }
            if (mutated) {
                markIntakeDirty(level, otherPos, activeIntake.chunk());
            }
        }
    }

    private static boolean anyPressureInPositions(ServerLevel level, Set<BlockPos> positions) {
        for (BlockPos pos : positions) {
            if (!level.isLoaded(pos)) {
                continue;
            }
            FluidTransportBehaviour pipe = FluidPropagator.getPipe(level, pos);
            if (pipe == null) {
                continue;
            }
            for (Direction direction : Direction.values()) {
                PipeConnection connection = pipe.getConnection(direction);
                if (connection == null) {
                    continue;
                }
                if (connection.getPressure().get(true) > 0.01F
                        || connection.getPressure().get(false) > 0.01F) {
                    return true;
                }
            }
        }
        return false;
    }

    private static Set<BlockPos> collectConnectedPipePositions(ServerLevel level, BlockPos start) {
        Set<BlockPos> seen = new HashSet<>();
        List<BlockPos> queue = new ArrayList<>();
        seen.add(start);
        queue.add(start);
        int maxCount = Math.max(64, FluidPropagator.getPumpRange() * FluidPropagator.getPumpRange() * 4);
        for (int head = 0; head < queue.size() && seen.size() < maxCount; head++) {
            BlockPos pos = queue.get(head);
            FluidTransportBehaviour pipe = FluidPropagator.getPipe(level, pos);
            if (pipe == null) {
                continue;
            }
            BlockState state = level.getBlockState(pos);
            for (Direction direction : FluidPropagator.getPipeConnections(state, pipe)) {
                BlockPos next = pos.relative(direction);
                if (!level.isLoaded(next)) {
                    continue;
                }
                if (FluidPropagator.getPipe(level, next) == null) {
                    continue;
                }
                if (seen.add(next)) {
                    queue.add(next);
                }
            }
        }
        return seen;
    }

    private static boolean allCurrentPressuresAtLeast(ServerLevel level, PressureTracker tracker,
            Map<BlockFace, FacePressure> desired) {
        for (Map.Entry<BlockFace, FacePressure> entry : desired.entrySet()) {
            BlockFace face = entry.getKey();
            FacePressure target = entry.getValue();
            FluidTransportBehaviour pipe = FluidPropagator.getPipe(level, face.getPos());
            if (pipe == null) {
                return false;
            }
            AppliedContribution recorded = tracker.contributed.get(face);
            if (recorded != null && (recorded.inward() != target.inward()
                    || recorded.epoch() != pressureEpochOf(pipe))) {
                // 管道被 wipePressure 过：旧贡献作废，必须走一遍重算刷新贡献与纪元。
                return false;
            }
            PipeConnection connection = pipe.getConnection(face.getFace());
            if (connection == null
                    || connection.getPressure().get(target.inward()) < target.pressure() - 0.01F) {
                return false;
            }
        }
        return true;
    }

    private static long pressureEpochOf(FluidTransportBehaviour pipe) {
        return pipe instanceof PipePressureEpochAccess access ? access.dimblend$pressureEpoch() : 0L;
    }

    /**
     * Create {@code PumpBlockEntity#distributePressureTo} 的纯计算部分（pull = false），
     * 返回 {@code BlockFace -> FacePressure}；不直接改世界，调用方负责幂等应用。
     */
    private static Map<BlockFace, FacePressure> computeDesired(ServerLevel level, BlockPos intakePos,
            Direction outFace) {
        boolean pull = false;
        BlockFace start = new BlockFace(intakePos, outFace);
        Map<BlockFace, FacePressure> desired = new HashMap<>();
        if (isValidOutputEndpoint(level, start)) {
            return desired;
        }
        Map<BlockPos, Pair<Integer, Map<Direction, Boolean>>> pipeGraph = new HashMap<>();
        pipeGraph.computeIfAbsent(intakePos, $ -> Pair.<Integer, Map<Direction, Boolean>>of(0, new HashMap<>()))
                .getSecond().put(outFace, pull);
        pipeGraph.computeIfAbsent(start.getConnectedPos(), $ -> Pair.<Integer, Map<Direction, Boolean>>of(1, new HashMap<>()))
                .getSecond().put(outFace.getOpposite(), !pull);
        Set<BlockFace> targets = new HashSet<>();
        List<Pair<Integer, BlockPos>> frontier = new ArrayList<>();
        Set<BlockPos> seen = new HashSet<>();
        int maxDistance = FluidPropagator.getPumpRange();
        frontier.add(Pair.of(1, start.getConnectedPos()));
        while (!frontier.isEmpty()) {
            Pair<Integer, BlockPos> entry = frontier.remove(0);
            int distance = entry.getFirst();
            BlockPos currentPos = entry.getSecond();
            if (!level.isLoaded(currentPos) || seen.contains(currentPos)) {
                continue;
            }
            seen.add(currentPos);
            BlockState state = level.getBlockState(currentPos);
            FluidTransportBehaviour pipe = FluidPropagator.getPipe(level, currentPos);
            if (pipe == null) {
                continue;
            }
            for (Direction direction : FluidPropagator.getPipeConnections(state, pipe)) {
                BlockFace face = new BlockFace(currentPos, direction);
                BlockPos connectedPos = face.getConnectedPos();
                if (!level.isLoaded(connectedPos)) {
                    continue;
                }
                if (face.isEquivalent(start)) {
                    continue;
                }
                if (isValidOutputEndpoint(level, face)) {
                    pipeGraph.computeIfAbsent(currentPos, $ -> Pair.<Integer, Map<Direction, Boolean>>of(distance, new HashMap<>()))
                            .getSecond().put(direction, pull);
                    targets.add(face);
                    continue;
                }
                FluidTransportBehaviour nextPipe = FluidPropagator.getPipe(level, connectedPos);
                if (nextPipe == null) {
                    continue;
                }
                if (level.getBlockEntity(connectedPos) instanceof PumpBlockEntity) {
                    continue;
                }
                if (seen.contains(connectedPos)) {
                    continue;
                }
                if (distance + 1 >= maxDistance) {
                    pipeGraph.computeIfAbsent(currentPos, $ -> Pair.<Integer, Map<Direction, Boolean>>of(distance, new HashMap<>()))
                            .getSecond().put(direction, pull);
                    targets.add(face);
                    continue;
                }
                pipeGraph.computeIfAbsent(currentPos, $ -> Pair.<Integer, Map<Direction, Boolean>>of(distance, new HashMap<>()))
                        .getSecond().put(direction, pull);
                pipeGraph.computeIfAbsent(connectedPos, $ -> Pair.<Integer, Map<Direction, Boolean>>of(distance + 1, new HashMap<>()))
                        .getSecond().put(direction.getOpposite(), !pull);
                frontier.add(Pair.of(distance + 1, connectedPos));
            }
        }
        Map<Integer, Set<BlockFace>> validFaces = new HashMap<>();
        searchForEndpointRecursively(pipeGraph, targets, validFaces,
                new BlockFace(start.getPos(), start.getOppositeFace()), pull);
        float speed = Math.abs(WaterIntakeVoidRules.VOID_OVERDRIVE_RPM);
        for (Set<BlockFace> faces : validFaces.values()) {
            int count = Math.max(1, faces.size() - 1);
            for (BlockFace face : faces) {
                BlockPos facePos = face.getPos();
                Direction faceDirection = face.getFace();
                if (facePos.equals(intakePos)) {
                    continue;
                }
                boolean inward = pipeGraph.get(facePos).getSecond().get(faceDirection);
                desired.put(face, new FacePressure(inward, speed / count));
            }
        }
        return desired;
    }

    private static boolean searchForEndpointRecursively(
            Map<BlockPos, Pair<Integer, Map<Direction, Boolean>>> pipeGraph,
            Set<BlockFace> targets, Map<Integer, Set<BlockFace>> validFaces,
            BlockFace currentFace, boolean pull) {
        BlockPos currentPos = currentFace.getPos();
        if (!pipeGraph.containsKey(currentPos)) {
            return false;
        }
        Pair<Integer, Map<Direction, Boolean>> data = pipeGraph.get(currentPos);
        int distance = data.getFirst();
        boolean hasReached = false;
        for (Direction direction : Direction.values()) {
            if (direction == currentFace.getFace()) {
                continue;
            }
            Map<Direction, Boolean> map = data.getSecond();
            if (!map.containsKey(direction)) {
                continue;
            }
            BlockFace nextFace = new BlockFace(currentPos, direction);
            if (targets.contains(nextFace)) {
                validFaces.computeIfAbsent(distance, $ -> new HashSet<>()).add(nextFace);
                hasReached = true;
                continue;
            }
            if (map.get(direction).booleanValue() != pull) {
                continue;
            }
            if (!searchForEndpointRecursively(pipeGraph, targets, validFaces,
                    new BlockFace(currentPos.relative(direction), direction.getOpposite()), pull)) {
                continue;
            }
            validFaces.computeIfAbsent(distance, $ -> new HashSet<>()).add(nextFace);
            hasReached = true;
        }
        if (hasReached) {
            validFaces.computeIfAbsent(distance, $ -> new HashSet<>()).add(currentFace);
        }
        return hasReached;
    }

    /**
     * Create {@code PumpBlockEntity#hasReachedValidEndpoint} 的修正版：
     * 流体能力先于"能通流的管道"判定（消防水带两者兼备，必须算端点而不是死路），
     * 并补上 {@code isOpenEnd}（开口管道必须算端点）。泵的判定与 Create 一致。
     */
    private static boolean isValidOutputEndpoint(ServerLevel level, BlockFace face) {
        BlockPos connectedPos = face.getConnectedPos();
        BlockState state = level.getBlockState(connectedPos);
        BlockEntity blockEntity = level.getBlockEntity(connectedPos);
        Direction attachedFace = face.getOppositeFace();
        if (PumpBlock.isPump(state)
                && state.getValue(PumpBlock.FACING).getAxis() == face.getFace().getAxis()
                && blockEntity instanceof PumpBlockEntity) {
            return attachedFace != state.getValue(PumpBlock.FACING);
        }
        if (FluidPropagator.hasFluidCapability(level, connectedPos, attachedFace)) {
            return true;
        }
        FluidTransportBehaviour pipe = FluidPropagator.getPipe(level, connectedPos);
        if (pipe != null && pipe.canHaveFlowToward(state, attachedFace)) {
            return false;
        }
        if (VanillaFluidTargets.canProvideFluidWithoutCapability(state)) {
            return true;
        }
        return FluidPropagator.isOpenEnd(level, face.getPos(), face.getFace());
    }

    private WaterIntakeVoidPipes() {
    }
}
