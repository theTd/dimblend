package dimblend.experience.compat.create.conduit;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.fluids.drain.ItemDrainBlockEntity;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;

/**
 * 车载潮涌核心的全部规则（不依赖任何客户端类；Sable/Create 的引用都放在惰性持有类或
 * 「mixin 已按 {@code create && sable} 门控」的路径里）。
 *
 * <p>为什么能承受每 tick 重扫：单个核心每 tick 只有 42+26 次 {@code getBlockState}
 * （都在同一 plot 的已加载区块里，Sable 为子层级持有 plot 区块），换来的好处是
 * 「结构被拆/被挡/水断」在下一 tick 就停，不存在 2 秒的假激活窗口。</p>
 *
 * <p>水费口径：<b>10 mB 一次、整付整扣</b>——SIMULATE 先验满 10 mB，再 EXECUTE
 * 10 mB，绝不出现扣 1–9 mB 的残次扣款；首次激活当拍就付，之后每 20 tick 续付一次
 * （{@code nextWaterTick} 保证同一 tick 不重复扣）。</p>
 */
public final class TrainConduitRules {

    /** 满框架格数（原版 {@code >= 42} 门槛）。 */
    public static final int FRAME_COUNT = 42;
    /** 内部遮挡检查格数（3×3×3 去掉核心自身）。 */
    public static final int INTERIOR_COUNT = 26;
    /** 单次水费（mB）。 */
    public static final int WATER_COST_MB = 10;
    /** 续费周期（服务器 tick）。 */
    public static final int WATER_PERIOD_TICKS = 20;
    /** 群体效果的刷新周期（与 {@code BeaconBlockEntity} 的 40 tick 同拍）。 */
    public static final int EFFECT_PERIOD_TICKS = 40;
    /** {@code CONDUIT_POWER} 持续时间（原版 260）。 */
    public static final int EFFECT_DURATION_TICKS = 260;
    /** 同步 tag 键（{@code getUpdateTag} 里挂在我们自己的子 compound 上）。 */
    public static final String SYNC_TAG = "dimblend_experience:train_conduit";
    /** 子 tag：状态序号。 */
    public static final String TAG_STATUS = "status";
    /** 子 tag：权威 active。 */
    public static final String TAG_ACTIVE = "active";
    /** 子 tag：hunting。 */
    public static final String TAG_HUNTING = "hunting";

    /** 42 格框架的相对偏移（{@code [-2,2]^3} 里「恰有一轴为 0 且另一轴为 ±2」的壳层中环带）。 */
    public static final List<BlockPos> FRAME_OFFSETS = buildFrameOffsets();
    /** 26 格内部的相对偏移。 */
    public static final List<BlockPos> INTERIOR_OFFSETS = buildInteriorOffsets();

    // ------------------------------------------------------------------ 模式判定

    /**
     * 是否是「车载」核心：只有位于 Sable 子层级（plot）内才算，地面核心 100% 走原版。
     * Sable 缺席 / 非子层级 → false（原版分支原样执行）。
     */
    public static boolean isTrainMode(Level level, BlockPos pos) {
        if (level == null || pos == null) {
            return false;
        }
        if (!ModList.get().isLoaded("create") || !ModList.get().isLoaded("sable")) {
            return false;
        }
        return SableAccess.isOnSubLevel(level, pos);
    }

    // ------------------------------------------------------------------ 状态机

    /**
     * 权威状态判定（不扣水）。严格短路，顺序与 {@link #resolve} 完全一致：
     * 42 格框架 → 正下方 {@code create:item_drain} → 26 格内圈 → 分液池水位。
     *
     * <p>短路不只是省开销：框架没搭好、池子没装时玩家看到的必须是「先修这一项」，
     * 而不是「内圈被挡」这种更靠后的结论。框架不全是搭车常态，此时连 26 次内部
     * {@code getBlockState} 与一次 fluid capability 查询都不做。</p>
     *
     * <p>纯规则入口 {@link #resolve} 与这里分开，便于单测在不加载世界的情况下覆盖优先级。</p>
     */
    public static TrainConduitStatus evaluate(Level level, BlockPos pos) {
        if (countFrames(level, pos) != FRAME_COUNT) {
            return TrainConduitStatus.NO_FRAME;
        }
        BlockPos drainPos = pos.below();
        if (!(level.getBlockEntity(drainPos) instanceof ItemDrainBlockEntity)) {
            return TrainConduitStatus.NO_DRAIN;
        }
        if (isObstructed(level, pos)) {
            return TrainConduitStatus.OBSTRUCTED;
        }
        if (waterMillibuckets(level, drainPos) < WATER_COST_MB) {
            return TrainConduitStatus.NO_WATER;
        }
        return TrainConduitStatus.ACTIVE;
    }

    /**
     * 纯优先级判定（{@code NO_FRAME → NO_DRAIN → OBSTRUCTED → NO_WATER → ACTIVE}）。
     * 单测直接喂数字，不碰世界。
     *
     * <p>注意：这个顺序与 {@link TrainConduitStatus} 的枚举声明顺序 / {@code ordinal()}
     * <b>不是</b>一回事——ordinal 只做同步编码，不参与语义排序（见该枚举的类注释）。</p>
     */
    public static TrainConduitStatus resolve(int frameCount, boolean obstructed, boolean drainPresent, int waterMb) {
        if (frameCount != FRAME_COUNT) {
            return TrainConduitStatus.NO_FRAME;
        }
        if (!drainPresent) {
            return TrainConduitStatus.NO_DRAIN;
        }
        if (obstructed) {
            return TrainConduitStatus.OBSTRUCTED;
        }
        if (waterMb < WATER_COST_MB) {
            return TrainConduitStatus.NO_WATER;
        }
        return TrainConduitStatus.ACTIVE;
    }

    /** 42 格框架里通过 {@code isConduitFrame} 的数量。 */
    public static int countFrames(Level level, BlockPos pos) {
        int count = 0;
        for (BlockPos offset : FRAME_OFFSETS) {
            BlockPos cell = pos.offset(offset);
            if (level.getBlockState(cell).isConduitFrame(level, cell, pos)) {
                count++;
            }
        }
        return count;
    }

    /** 26 格内部是否有非白名单方块（空气/纯水/7 个 Create 流体件之外一律算遮挡）。 */
    public static boolean isObstructed(Level level, BlockPos pos) {
        for (BlockPos offset : INTERIOR_OFFSETS) {
            if (!isInteriorAllowed(level.getBlockState(pos.offset(offset)))) {
                return true;
            }
        }
        return false;
    }

    /**
     * 内部白名单：空气、真正的 {@code minecraft:water} 方块（<b>不是</b>任意含水方块），
     * 以及列车流体系统里 7 个已验证的 Create 方块（分液池自身就在核心正下方那一格）。
     */
    public static boolean isInteriorAllowed(BlockState state) {
        if (state.isAir() || state.is(Blocks.WATER)) {
            return true;
        }
        Block block = state.getBlock();
        return block == AllBlocks.FLUID_PIPE.get()
                || block == AllBlocks.ENCASED_FLUID_PIPE.get()
                || block == AllBlocks.GLASS_FLUID_PIPE.get()
                || block == AllBlocks.SMART_FLUID_PIPE.get()
                || block == AllBlocks.MECHANICAL_PUMP.get()
                || block == AllBlocks.FLUID_VALVE.get()
                || block == AllBlocks.ITEM_DRAIN.get();
    }

    // ------------------------------------------------------------------ 水费

    /** 分液池水箱里的可用水量（只认水；无能力/无水箱 → 0）。 */
    public static int waterMillibuckets(Level level, BlockPos drainPos) {
        IFluidHandler handler = level.getCapability(Capabilities.FluidHandler.BLOCK, drainPos, Direction.DOWN);
        if (handler == null || handler.getTanks() < 1) {
            return 0;
        }
        FluidStack stored = handler.getFluidInTank(0);
        if (stored.isEmpty() || !stored.is(FluidTags.WATER)) {
            return 0;
        }
        return stored.getAmount();
    }

    /**
     * 整付 10 mB：SIMULATE 先验「能抽出满 10 mB」，再 EXECUTE；成功后标脏 + 同步
     * （capability 排液不走 ItemDrain 的 behaviour 回调）。
     */
    public static boolean payWater(Level level, BlockPos conduitPos) {
        BlockPos drainPos = conduitPos.below();
        if (!(level.getBlockEntity(drainPos) instanceof ItemDrainBlockEntity drain)) {
            return false;
        }
        IFluidHandler handler = level.getCapability(Capabilities.FluidHandler.BLOCK, drainPos, Direction.DOWN);
        if (handler == null || handler.getTanks() < 1) {
            return false;
        }
        FluidStack stored = handler.getFluidInTank(0);
        if (stored.isEmpty() || !stored.is(FluidTags.WATER) || stored.getAmount() < WATER_COST_MB) {
            return false;
        }
        FluidStack probe = stored.copyWithAmount(WATER_COST_MB);
        if (handler.drain(probe.copy(), FluidAction.SIMULATE).getAmount() < WATER_COST_MB) {
            return false;
        }
        FluidStack drained = handler.drain(probe, FluidAction.EXECUTE);
        if (drained.getAmount() != WATER_COST_MB) {
            return false;
        }
        drain.setChanged();
        drain.sendData();
        return true;
    }

    // ------------------------------------------------------------------ 效果 / 声音 / 世界坐标

    /** 全维度所有非旁观玩家上 {@code CONDUIT_POWER}（260, 0, true, true），无距离门。 */
    public static void applyWorldEffect(ServerLevel level) {
        for (ServerPlayer player : level.players()) {
            if (!player.isSpectator()) {
                // 每个玩家一份新实例：MobEffectInstance 带可变 duration，原版 applyEffects 也是逐个 new。
                player.addEffect(new MobEffectInstance(MobEffects.CONDUIT_POWER, EFFECT_DURATION_TICKS, 0, true, true));
            }
        }
    }

    /** 激活/失活音效：投影到世界坐标发，避免 plot 坐标把远处玩家过滤掉。 */
    public static void playTransition(Level level, BlockPos pos, boolean activate) {
        Vec3 origin = worldCenter(level, pos);
        level.playSound(null, origin.x, origin.y, origin.z,
                activate ? SoundEvents.CONDUIT_ACTIVATE : SoundEvents.CONDUIT_DEACTIVATE,
                SoundSource.BLOCKS, 1.0F, 1.0F);
    }

    /** 核心中心的世界坐标（Sable 投影；非子层级原样返回）。 */
    public static Vec3 worldCenter(Level level, BlockPos pos) {
        return SableAccess.project(level, Vec3.atCenterOf(pos));
    }

    /** 核心方块的世界坐标（用于 8 格索敌的 AABB 与距离判定）。 */
    public static BlockPos worldAnchor(Level level, BlockPos pos) {
        return BlockPos.containing(worldCenter(level, pos));
    }

    /** 原版 8 格索敌范围，但中心换到世界坐标。 */
    public static AABB worldDestroyRange(Level level, BlockPos pos) {
        BlockPos anchor = worldAnchor(level, pos);
        return new AABB(anchor).inflate(8.0D);
    }

    /** 把 42 格框架按相对偏移铺成绝对 plot 坐标（客户端/服务端共用）。 */
    public static void fillFramePositions(BlockPos origin, List<BlockPos> out) {
        for (BlockPos offset : FRAME_OFFSETS) {
            out.add(origin.offset(offset));
        }
    }

    // ------------------------------------------------------------------ 服务端每 tick 权威推进

    /**
     * 服务端每 tick 的权威推进（由 {@code serverTick} HEAD 注入调用）。
     *
     * <p>返回给原版 {@code serverTick} 的状态与 {@code isActive} 已在此同步好，原版
     * 40 tick 分支里的 {@code updateShape} 只负责把我们的判定翻译成 geometry，
     * 因此不会出现「原版把已停机的核心又点亮」。</p>
     */
    public static void serverTick(Level level, BlockPos pos, BlockState state, TrainConduitAccess access) {
        if (!(level instanceof ServerLevel)) {
            return;
        }
        long gameTime = level.getGameTime();
        TrainConduitStatus previousStatus = access.dimblend$trainStatus();
        boolean wasActive = access.dimblend$trainActive();

        TrainConduitStatus status = evaluate(level, pos);
        boolean active = wasActive;

        if (status == TrainConduitStatus.ACTIVE) {
            if (!active) {
                if (payWater(level, pos)) {
                    active = true;
                    access.dimblend$setNextWaterTick(gameTime + WATER_PERIOD_TICKS);
                    applyWorldEffect((ServerLevel) level);
                    playTransition(level, pos, true);
                } else {
                    status = TrainConduitStatus.NO_WATER;
                }
            } else if (gameTime >= access.dimblend$nextWaterTick()) {
                if (payWater(level, pos)) {
                    access.dimblend$setNextWaterTick(gameTime + WATER_PERIOD_TICKS);
                } else {
                    status = TrainConduitStatus.NO_WATER;
                }
            }
        }
        if (status != TrainConduitStatus.ACTIVE) {
            active = false;
        }
        if (wasActive && !active) {
            playTransition(level, pos, false);
        }

        access.dimblend$setTrainStatus(status);
        access.dimblend$setTrainActive(active);

        if (previousStatus != status || wasActive != active) {
            // plot 坐标必须原样传：Sable 的 ServerChunkCache 会把它路由回 plot 区块；
            // 换世界坐标会写到主世界的空区块上。
            level.sendBlockUpdated(pos, state, state, 2);
        }
    }

    // ------------------------------------------------------------------ 内部

    private static List<BlockPos> buildFrameOffsets() {
        List<BlockPos> out = new ArrayList<>(FRAME_COUNT);
        for (int dx = -2; dx <= 2; dx++) {
            for (int dy = -2; dy <= 2; dy++) {
                for (int dz = -2; dz <= 2; dz++) {
                    int ax = Math.abs(dx);
                    int ay = Math.abs(dy);
                    int az = Math.abs(dz);
                    if ((ax > 1 || ay > 1 || az > 1)
                            && (dx == 0 && (ay == 2 || az == 2)
                                    || dy == 0 && (ax == 2 || az == 2)
                                    || dz == 0 && (ax == 2 || ay == 2))) {
                        out.add(new BlockPos(dx, dy, dz));
                    }
                }
            }
        }
        return Collections.unmodifiableList(out);
    }

    private static List<BlockPos> buildInteriorOffsets() {
        List<BlockPos> out = new ArrayList<>(INTERIOR_COUNT);
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx != 0 || dy != 0 || dz != 0) {
                        out.add(new BlockPos(dx, dy, dz));
                    }
                }
            }
        }
        return Collections.unmodifiableList(out);
    }

    /** 只在 {@code isTrainMode} 通过后被触达；Sable 缺席时本类不会被加载。 */
    private static final class SableAccess {

        static boolean isOnSubLevel(Level level, BlockPos pos) {
            // 直接传 BlockPos（与 compat/sable/SableCoupledWireRules#containing 同一写法）：
            // 强转 Vec3i 反而会撞上 Sable 里 getContaining(Level, Vec3i) 的桥接重载。
            return dev.ryanhcode.sable.Sable.HELPER.getContaining(level, pos) != null;
        }

        static Vec3 project(Level level, Vec3 vec) {
            return dev.ryanhcode.sable.Sable.HELPER.projectOutOfSubLevel(level, vec);
        }
    }

    private TrainConduitRules() {
    }
}
