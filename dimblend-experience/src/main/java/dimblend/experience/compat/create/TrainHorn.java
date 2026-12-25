package dimblend.experience.compat.create;

import com.jesz.createdieselgenerators.content.diesel_engine.huge.HugeDieselEngineBlock;
import com.jesz.createdieselgenerators.content.diesel_engine.modular.ModularDieselEngineBlock;
import com.jesz.createdieselgenerators.content.diesel_engine.normal.DieselEngineBlock;
import com.mrh0.createaddition.blocks.electric_motor.ElectricMotorBlock;
import com.mrh0.createaddition.blocks.modular_accumulator.ModularAccumulatorBlock;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.decoration.steamWhistle.WhistleBlock;
import com.simibubi.create.content.decoration.steamWhistle.WhistleBlock.WhistleSize;
import com.simibubi.create.content.decoration.steamWhistle.WhistleExtenderBlock;
import com.simibubi.create.content.equipment.wrench.WrenchItem;
import com.simibubi.create.content.kinetics.steamEngine.SteamEngineBlock;
import com.simibubi.create.foundation.blockEntity.SyncedBlockEntity;

import dimblend.experience.DimBlend;
import dimblend.experience.ModSounds;
import dimblend.experience.advancement.DblAdvancements;
import dimblend.experience.advancement.PullRingHornTracker;
import dimblend.experience.compat.create.HornPlaybackMath.SignalHistory;
import dimblend.experience.compat.sable.SableWorldPosition;
import dimblend.experience.exploration.RotatingDimension;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.registries.DeferredHolder;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 列车汽笛（需求追加 2026-10-21、同日两轮拍板、2026-10-24 修订、2026-10-26 音高改版、
 * 2026-10-26 起播即完整播放、2026-10-31 改为「沿开始、电平结束」）。
 * 蒸汽笛六面邻接特定引擎方块时进入「特殊模式」，红石上升沿触发对应音效、下降沿立即停，
 * <b>不要求所附储罐有热源</b>（Create 原生汽笛只在锅炉激活时响，本功能补的是无热源
 * 场景的机车鸣笛）。
 *
 * <p>语义（用户拍板口径）：</p>
 * <ul>
 * <li><b>特殊模式</b>（2026-10-26 改版）：六面邻接引擎即成立，<b>与红石供电无关</b>；
 * 标志与音高都存 BE 且落盘。引擎新邻接、汽笛放置或读档后首次 tick 发现邻接而标志
 * 为假时算「进入」：音高重置 v=1.0、Create 尺寸重置 MEDIUM。离开只清标志，
 * 再进入再次重置。</li>
 * <li>触发（<b>2026-10-31 起改为「沿开始、电平结束」，取代 2026-10-26 规则 B</b>，
 * 用户拍板）：{@code WhistleBlock.neighborChanged} TAIL 处对比翻转前后的
 * {@code POWERED} 即得严格边沿（{@code WhistleHornBlockMixin}）。false→true 经
 * {@link #onPoweredEdge} 起播一次，true→false 经 {@link #onPoweredFall} 立即停播
 * 并清锁——<b>信号中断声音就中断</b>。锁只做 {@link HornPlaybackMath#DEBOUNCE_TICKS}
 * tick 的重复起播去抖，不再锁满整段素材时长；素材自然播完回 IDLE，持续高电平没有新沿
 * 故不重播，等断开后再来一个上升沿才重新起播。判定只在
 * {@link HornPlaybackMath#decide} 一处（纯函数，单测钉死）。特殊模式期间 Create
 * 原生汽笛声与蒸汽粒子完全禁用。</li>
 * <li>六面扫描按方向优先级取第一个命中：以汽笛朝向为基准
 * 正面 → 背面 → 左侧 → 右侧 → 上方 → 下方（附着储罐一面永不命中引擎）。</li>
 * <li>引擎映射：Create 蒸汽引擎 → 蒸汽音；CDG 三种柴油机
 * （普通/巨型/组合式，block instanceof 三类）→ 柴油音；CCA 电动马达/模块化电池
 * → 电动音（CCA 1.5.10 旧 {@code accumulator} 已从注册表移除，仅剩
 * {@code modular_accumulator}，字节码核实）。不考虑 Create: Sound of Steam。</li>
 * <li>音高（2026-10-26 改版，取代原「音效 × 尺寸 9 键配置」；2026-12-14 用户拍板把扳手
 * 循环方向反过来）：每支汽笛自带整数刻度
 * {@code tenths ∈ [0, 20]}（v = tenths / 10，整数存储避免浮点漂移），非潜行扳手右键
 * 逐格 −0.1、0.0 后回 2.0（{@link #cycleTenths}）。尺寸随档位反向映射（低音大、高音小）：
 * 0.0–0.6 大 / 0.7–1.3 中 / 1.4–2.0 小（{@link #sizeForTenths}）。播放音高 = 2^(v−1)（{@link #heardPitch}）：
 * 1.0 为原声，0.0 低一个八度（0.5），2.0 高一个八度（2.0）——恰好落在引擎
 * {@code SoundEngine.calculatePitch} 的 [0.5, 2.0] 钳制区间内。</li>
 * <li>素材时长（ffprobe：steam 2.60s / diesel 3.04s / elec 2.78s（2026-10-26 换新素材），
 * 换素材须同步改 {@link HornKind#durationTicks}）。2026-10-31 起它<b>只</b>用于客户端鸣笛
 * 窗口与声音实例的兜底自停（素材长度），<b>不再</b>作服务端锁定时长：服务端锁只剩
 * {@link HornPlaybackMath#DEBOUNCE_TICKS} tick 去抖，存服务端 BE
 * （{@link TrainHornStateAccess}，纯内存不落盘，区块卸载/重进清零——同 SteamEngineOverload
 * 口径）。音高刻度与特殊模式标志则相反：落盘并随 BE 更新包同步客户端。</li>
 * <li>声音下发：旋转维度全维度广播并跳过距离衰减，其他维度广播到投影后世界坐标 528 格内玩家；客户端
 * {@code TrainHornSoundInstance} 每 tick 按 256 格全音量 / 512 格衰减至零的曲线
 * 手算音量（Attenuation.NONE，OpenAL 不做距离衰减但保留方向性声像），
 * 无视遮挡。Sable 结构上按结构当前世界位置播（{@link SableWorldPosition} 投影）。</li>
 * </ul>
 */
public final class TrainHorn {

    private static final SignalHistory NO_SIGNAL = new SignalHistory(false, -1L);
    private static final SignalHistory INITIAL_HIGH = new SignalHistory(true, -1L);
    private static final Map<ResourceKey<Level>, Map<BlockPos, SignalHistory>> SIGNALS = new HashMap<>();

    /** 音高刻度下限/上限：v = tenths / 10 ∈ [0.0, 2.0]。 */
    public static final int PITCH_TENTHS_MIN = 0;
    public static final int PITCH_TENTHS_MAX = 20;
    /** 进入特殊模式的音高刻度：v = 1.0（原声、MEDIUM 尺寸）。 */
    public static final int PITCH_TENTHS_DEFAULT = 10;

    /**
     * 尺寸档位边界（用户口径，刻度值；低音大、高音小）：0.0–0.6 → LARGE、
     * 0.7–1.3 → MEDIUM、1.4–2.0 → SMALL，即 7 起为 MEDIUM、14 起为 SMALL。
     */
    private static final int MEDIUM_FROM_TENTHS = 7;
    private static final int SMALL_FROM_TENTHS = 14;

    /** 汽笛延长管向上连续格数上限（同 {@code WhistleBlockEntity.updatePitch} 的 24 格扫描）。 */
    private static final int EXTENDER_SCAN_LIMIT = 24;

    /** BE NBT：每支汽笛自己的音高刻度（0..20）。 */
    public static final String TAG_PITCH_TENTHS = "DimBlendWhistlePitch";
    /** BE NBT：持久化的「当前处于特殊模式」标志（与红石供电无关）。 */
    public static final String TAG_SPECIAL_MODE = "DimBlendWhistleSpecial";

    /** 护目镜第一行（仅特殊模式）：「当前处于特殊工作模式「列车汽笛」」。 */
    public static final String HUD_SPECIAL_MODE = "hud.dimblend_experience.train_horn.special_mode";
    /** 护目镜第二行：「<种类>：音高=<v>」。 */
    public static final String HUD_PITCH = "hud.dimblend_experience.train_horn.pitch";
    /** 扳手改音高的动作栏反馈：「列车汽笛 音高=<v>」。 */
    public static final String HUD_PITCH_SET = "hud.dimblend_experience.train_horn.pitch_set";

    /** 汽笛音效种类；不含任何外部 mod 类引用（客户端安全直接触达）。 */
    public enum HornKind {
        STEAM(ModSounds.TRAIN_HORN_STEAM, 55, 0.60D, "hud.dimblend_experience.train_horn.kind.steam"),
        DIESEL(ModSounds.TRAIN_HORN_DIESEL, 64, 0.08D, "hud.dimblend_experience.train_horn.kind.diesel"),
        ELEC(ModSounds.TRAIN_HORN_ELEC, 59, 0.35D, "hud.dimblend_experience.train_horn.kind.elec");

        private final DeferredHolder<SoundEvent, SoundEvent> sound;
        /** 锁定/张嘴时长（tick）：素材时长上取整 + 少量收尾余量。 */
        private final int durationTicks;
        /** 音符粒子色相参数（NoteParticle 第一槽为颜色而非速度）。 */
        private final double particleHue;
        /** 护目镜第二行的种类名文案键（蒸汽/柴油/电动）。 */
        private final String hudKey;

        HornKind(DeferredHolder<SoundEvent, SoundEvent> sound, int durationTicks, double particleHue, String hudKey) {
            this.sound = sound;
            this.durationTicks = durationTicks;
            this.particleHue = particleHue;
            this.hudKey = hudKey;
        }

        public SoundEvent sound() {
            return sound.get();
        }

        public int durationTicks() {
            return durationTicks;
        }

        public double particleHue() {
            return particleHue;
        }

        /** 护目镜「<种类>：音高=…」的种类名。 */
        public String hudKey() {
            return hudKey;
        }
    }

    /**
     * 红石上升沿入口（调用方保证：服务端、POWERED 刚翻转为 true、方块仍是蒸汽笛）。
     * 去抖锁内的重复上升沿直接无视；无引擎邻接时不动（保持 Create 原生行为）。
     *
     * <p>2026-10-31「沿开始、电平结束」：起播仍写「素材结束 tick」，但它只用来
     * <b>标记这段声音还在响</b>（下降沿据此决定要不要发停止包），<b>不再</b>作「锁住不许
     * 起播」的时长——重复起播只由 {@link HornPlaybackMath#DEBOUNCE_TICKS} tick 去抖挡住，
     * 所以打断后紧接的上升沿能立刻重新起播。</p>
     */
    public static void onPoweredEdge(ServerLevel level, BlockPos pos, BlockState state) {
        BlockEntity be = level.getBlockEntity(pos);
        if (!(be instanceof TrainHornStateAccess access)) {
            return;
        }
        long now = level.getGameTime();
        // 上升沿一律视为「素材尚未在响」：上一次如果是被下降沿掐断的，这里必须能重新起播
        boolean debounced = startedWithinDebounce(access, now);
        if (HornPlaybackMath.decide(false, true, debounced, true) != HornPlaybackMath.Action.START) {
            return;
        }
        HornKind kind = detectEngine(level, pos, state);
        if (kind == null) {
            return;
        }
        int tenths = access.dimblend$pitchTenths();
        float pitch = heardPitch(tenths);
        access.dimblend$setHornLock(now + kind.durationTicks(), kind.ordinal());
        // 触发时刻的音高随包下发，GameTest 以同一字段核对 2^(v−1)
        access.dimblend$setHornPitch(pitch);
        // 实机排障（2026-10-23 报"音高仍反"）：留下服务端权威的 音高刻度→播放音高 证据
        DimBlend.LOGGER.debug("train horn at {}: kind={}, tenths={}, pitch={}", pos, kind, tenths, pitch);
        Map<BlockPos, SignalHistory> signals = SIGNALS.get(level.dimension());
        SignalHistory signal = signals == null ? NO_SIGNAL : signals.getOrDefault(pos, NO_SIGNAL);
        broadcast(level, new TrainHornPayload(pos, (byte) kind.ordinal(), pitch, true,
                RotatingDimension.is(level), signal.riseFadeInTicks(now)));
        // B3：特殊模式汽笛（已去抖、已确认邻接引擎）宣告式激活质心 128 格内的收起感测体，
        // 一次激活 > 8 个时给同车乘客授予「保持安静II」。失败只记日志，绝不影响汽笛起播。
        try {
            WhistleSculkActivation.onSpecialWhistleHorn(level, pos);
        } catch (RuntimeException | LinkageError failure) {
            DimBlend.LOGGER.warn("whistle sculk activation failed at {}", pos, failure);
        }
    }

    /**
     * 红石下降沿入口（<b>2026-10-31 新增</b>，「电平结束」语义；调用方保证：服务端、
     * POWERED 刚翻转为 false、方块仍是蒸汽笛）。
     *
     * <p>素材还在响就立刻停：清锁（写 0）并广播停止包，客户端接到即淡出（约 4 tick）。
     * 这推翻了 2026-10-26 规则 B 的「断电不清锁、不下发停止包」。素材已经自然播完
     * 则什么都不做——此时没有声音可停。</p>
     */
    public static void onPoweredFall(ServerLevel level, BlockPos pos) {
        stopPlaying(level, pos);
    }

    private static void stopPlaying(ServerLevel level, BlockPos pos) {
        BlockEntity be = level.getBlockEntity(pos);
        if (!(be instanceof TrainHornStateAccess access)) {
            return;
        }
        long now = level.getGameTime();
        boolean clipEnded = access.dimblend$hornUntilTick() <= now;
        // 去抖锁不参与停止判定：断电必须停，锁只防重复起播
        if (HornPlaybackMath.decide(true, false, false, clipEnded) != HornPlaybackMath.Action.STOP) {
            return;
        }
        int kind = access.dimblend$hornKind();
        float pitch = access.dimblend$hornPitch();
        // 清锁（0 = 未锁定），下一条上升沿立刻可起播
        access.dimblend$setHornLock(0L, kind);
        DimBlend.LOGGER.debug("train horn at {}: stop broadcast (kind={})", pos, kind);
        broadcast(level, new TrainHornPayload(pos, (byte) kind, pitch, false, RotatingDimension.is(level), 0));
    }

    /** 方块状态变化提供实际红石电平，素材播完后也会记录下降沿。 */
    public static void recordPowerChange(ServerLevel level, BlockPos pos, boolean wasPowered, boolean powered) {
        long now = level.getGameTime();
        SIGNALS.computeIfAbsent(level.dimension(), key -> new HashMap<>())
                .compute(pos.immutable(), (key, history) -> {
                    SignalHistory before = history != null ? history : (wasPowered ? INITIAL_HIGH : NO_SIGNAL);
                    return before.withPower(powered, now);
                });
    }

    public static void onWhistleRemoved(ServerLevel level, BlockPos pos) {
        Map<BlockPos, SignalHistory> signals = SIGNALS.get(level.dimension());
        if (signals != null) {
            signals.remove(pos);
        }
        stopPlaying(level, pos);
    }

    static void clearSignals(ResourceKey<Level> dimension) {
        SIGNALS.remove(dimension);
    }

    static void clearSignals() {
        SIGNALS.clear();
    }

    /**
     * 上一次起播是否落在 {@link HornPlaybackMath#DEBOUNCE_TICKS} tick 之内（同一 tick 或
     * 相邻 tick 的重复上升沿据此被无视）。
     *
     * <p>BE 只存一个 long（{@link TrainHornStateAccess#dimblend$hornUntilTick()}，语义是
     * 「素材结束 tick」= 起播 tick + 素材时长，下降沿清成 0），起播 tick 由它减去已存档的
     * {@link TrainHornStateAccess#dimblend$hornKind()} 时长反推——不额外加 BE 字段。
     * 未触发（kind &lt; 0）或已被下降沿清零时一律视为「不在去抖窗口内」。</p>
     */
    private static boolean startedWithinDebounce(TrainHornStateAccess access, long now) {
        long until = access.dimblend$hornUntilTick();
        int ordinal = access.dimblend$hornKind();
        HornKind[] kinds = HornKind.values();
        if (until <= 0L || ordinal < 0 || ordinal >= kinds.length) {
            return false;
        }
        long startedAt = until - kinds[ordinal].durationTicks();
        long since = now - startedAt;
        return since >= 0L && since <= HornPlaybackMath.DEBOUNCE_TICKS;
    }

    private static void broadcast(ServerLevel level, TrainHornPayload payload) {
        var packet = new ClientboundCustomPayloadPacket(payload);
        var server = level.getServer();
        Vec3 world = payload.dimensionWide() ? null : SableWorldPosition.project(level, payload.pos().getCenter());
        double radiusSquared = HornPlaybackMath.BROADCAST_RADIUS * HornPlaybackMath.BROADCAST_RADIUS;
        PullRingHornTracker tracker = payload.start() && ModList.get().isLoaded("dimblend_blocks")
                ? PullRingHornTracker.forServer(server) : null;
        int hornTick = server.getTickCount();
        List<ServerPlayer> awaitingPull = new ArrayList<>();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player.level().dimension() == level.dimension()
                    && (world == null || player.position().distanceToSqr(world) < radiusSquared)) {
                player.connection.send(packet);
                if (tracker != null && !player.isSpectator()) {
                    if (tracker.wasPulledRecently(player.getUUID(), hornTick, 2L)) {
                        awardSpecialHorn(player);
                    } else {
                        awaitingPull.add(player);
                    }
                }
            }
        }
        if (tracker != null && !awaitingPull.isEmpty()) {
            // A direct redstone update can broadcast before the pull-ring event is posted.
            server.tell(new TickTask(server.getTickCount(), () -> {
                int now = server.getTickCount();
                for (ServerPlayer player : awaitingPull) {
                    if (tracker.wasPulledRecently(player.getUUID(), now, 2L)) {
                        awardSpecialHorn(player);
                    }
                }
            }));
        }
    }

    private static void awardSpecialHorn(ServerPlayer player) {
        DblAdvancements.award(player, DblAdvancements.CHOOOOOOOO, DblAdvancements.CRITERION_HEARD_SPECIAL_HORN);
    }

    /**
     * 特殊模式判定（2026-10-26 口径：邻接引擎即成立，<b>与红石供电无关</b>）。
     * 客户端原生声抑制与服务端触发共用同一判定。
     */
    public static boolean isSpecialMode(Level level, BlockPos pos, BlockState state) {
        return kindAt(level, pos, state) != null;
    }

    /** 六面邻接引擎的种类（无引擎返回 null）；护目镜在客户端按同一判定取种类。 */
    @Nullable
    public static HornKind kindAt(Level level, BlockPos pos, BlockState state) {
        if (!(state.getBlock() instanceof WhistleBlock)) {
            return null;
        }
        return detectEngine(level, pos, state);
    }

    /**
     * 邻接更新 / 读档首次 tick 的特殊模式对账：引擎邻接状态与 BE 持久标志不一致时
     * 走一次「进入/离开」转换。进入重置音高与尺寸，离开只清标志（不保留任何特殊状态）。
     * 仅服务端执行；标志一致时零副作用（邻居更新路径每拍可能多次调用）。
     */
    public static void reconcile(Level level, BlockPos pos, BlockState state) {
        if (level.isClientSide) {
            return;
        }
        BlockEntity be = level.getBlockEntity(pos);
        if (!(be instanceof TrainHornStateAccess access)) {
            return;
        }
        if (level instanceof ServerLevel serverLevel && state.getOptionalValue(WhistleBlock.POWERED).orElse(false)) {
            // 放置或载入时可能已经得电，现有的红石边沿历史优先。
            SIGNALS.computeIfAbsent(serverLevel.dimension(), key -> new HashMap<>())
                    .putIfAbsent(pos.immutable(), INITIAL_HIGH);
        }
        boolean special = kindAt(level, pos, state) != null;
        if (special == access.dimblend$specialMode()) {
            if (special) {
                // B1 旧档自愈：1.4.0 存档里特殊模式标志已为真但尺寸仍停在旧值（如刻度 0.0 却
                // 存成 SMALL）。尺寸一致时零副作用；不一致则按已存刻度把汽笛与延长管刷成正确档位，
                // 刻度本身保持不变。
                WhistleSize expected = sizeForTenths(access.dimblend$pitchTenths());
                if (state.getOptionalValue(WhistleBlock.SIZE).orElse(null) != expected) {
                    applySize(level, pos, state, expected);
                    be.setChanged();
                    if (be instanceof SyncedBlockEntity synced) {
                        synced.sendData();
                    }
                }
            }
            return;
        }
        access.dimblend$setSpecialMode(special);
        if (special) {
            access.dimblend$setPitchTenths(PITCH_TENTHS_DEFAULT);
            applySize(level, pos, state, sizeForTenths(PITCH_TENTHS_DEFAULT));
        }
        be.setChanged();
        if (be instanceof SyncedBlockEntity synced) {
            synced.sendData();
        }
    }

    /**
     * 特殊模式下的扳手右键（2026-10-26 新增，note block 式）：非潜行 + Create 扳手
     * → 音高刻度 −1（0.0 后回 2.0，2026-12-14 用户拍板把方向反过来：默认 1.0 起
     * 1.0→0.9→…→0.0→2.0→1.9→…→1.1→1.0）、尺寸随档位刷新、动作栏回显新值；
     * <b>不发声</b>（鸣笛只认红石上升沿）。潜行拆除与普通模式的扳手行为完全不接管。
     *
     * @return true = 本次右键已被接管，调用方须返回 SUCCESS 挡掉 Create 原生扳手动作
     *         （WhistleBlock 的 IWrenchable 默认 onWrenched 会循环 SIZE，必须拦下）
     */
    public static boolean onWrenchUsed(Level level, BlockPos pos, BlockState state, @Nullable Player player,
            ItemStack stack) {
        if (player == null || player.isShiftKeyDown()) {
            return false;
        }
        if (!(stack.getItem() instanceof WrenchItem)) {
            return false;
        }
        if (!(state.getBlock() instanceof WhistleBlock)) {
            return false;
        }
        BlockEntity be = level.getBlockEntity(pos);
        if (!(be instanceof TrainHornStateAccess access) || !access.dimblend$specialMode()) {
            return false;
        }
        // 标志是持久化代理值；真正判定仍以六面邻接为准（标志过期时交回 Create 原生扳手）
        if (kindAt(level, pos, state) == null) {
            return false;
        }
        if (level.isClientSide) {
            // 客户端只吞掉本地预测，不产生任何状态或声音
            return true;
        }
        int tenths = cycleTenths(access.dimblend$pitchTenths());
        access.dimblend$setPitchTenths(tenths);
        applySize(level, pos, state, sizeForTenths(tenths));
        be.setChanged();
        if (be instanceof SyncedBlockEntity synced) {
            synced.sendData();
        }
        player.displayClientMessage(Component.translatable(HUD_PITCH_SET, pitchText(tenths)), true);
        return true;
    }

    /** 刻度钳制到 [0, 20]（NBT 读入与命令式写入共用，防越界值破坏档位映射）。 */
    public static int clampTenths(int tenths) {
        return Math.max(PITCH_TENTHS_MIN, Math.min(PITCH_TENTHS_MAX, tenths));
    }

    /**
     * 扳手循环（2026-12-14 用户拍板反向）：−0.1，0.0 之后回 2.0（1 → 0 → 20）。
     *
     * <p>反向的理由是实机手感：默认 1.0 起往下拧先听到降调，一路到 0.0（低八度）再回
     * 2.0（高八度）继续降至 1.1，一个 21 格的完整周期正好回到 1.0——与用户描述的
     * 「1 减到 0 然后回到 2 减到 1」逐格一致。</p>
     */
    public static int cycleTenths(int tenths) {
        int clamped = clampTenths(tenths);
        return clamped <= PITCH_TENTHS_MIN ? PITCH_TENTHS_MAX : clamped - 1;
    }

    /** 刻度 → 音高值 v（0.0..2.0）。 */
    public static double pitchValue(int tenths) {
        return clampTenths(tenths) / 10.0D;
    }

    /** 刻度 → 一位小数文案（1.2），整数换算避免浮点/本地化差异。 */
    public static String pitchText(int tenths) {
        int clamped = clampTenths(tenths);
        return (clamped / 10) + "." + (clamped % 10);
    }

    /** 刻度 → Create 汽笛尺寸档位（低音大、高音小：0.0–0.6 大 / 0.7–1.3 中 / 1.4–2.0 小）。 */
    public static WhistleSize sizeForTenths(int tenths) {
        int clamped = clampTenths(tenths);
        if (clamped >= SMALL_FROM_TENTHS) {
            return WhistleSize.SMALL;
        }
        return clamped >= MEDIUM_FROM_TENTHS ? WhistleSize.MEDIUM : WhistleSize.LARGE;
    }

    /**
     * 播放音高 = 2^(v−1)：v=1.0 原声、v=0.0 低八度（0.5）、v=2.0 高八度（2.0）。
     * 值域恰好是引擎钳制区间 [0.5, 2.0]（{@code SoundEngine.calculatePitch}），无钳制失真。
     */
    public static float heardPitch(int tenths) {
        return (float) Math.pow(2.0D, pitchValue(tenths) - 1.0D);
    }

    /**
     * 把 Create 汽笛尺寸属性刷成档位值（{@link #sizeForTenths}），并同步上方延长管的
     * SIZE 属性——延长管模型按自身 SIZE 选形，只改汽笛会大小不一致。
     *
     * <p>改方块状态走 Create 扳手同款 {@code setBlock(..., 3)}（{@code IWrenchable.onWrenched}
     * → {@code KineticBlockEntity.switchToBlockState} 的标志位）；延长管额外逐格显式镜像
     * （同 {@code WhistleBlock.incrementSize} 放置延长管时写 {@code SIZE} 的做法），
     * 不依赖 {@code WhistleExtenderBlock.updateShape} 的形状更新是否级联。</p>
     */
    private static void applySize(Level level, BlockPos pos, BlockState state, WhistleSize size) {
        if (state.getValue(WhistleBlock.SIZE) != size) {
            level.setBlock(pos, state.setValue(WhistleBlock.SIZE, size), Block.UPDATE_NEIGHBORS | Block.UPDATE_CLIENTS);
        }
        BlockPos above = pos.above();
        for (int i = 0; i < EXTENDER_SCAN_LIMIT; i++) {
            BlockState extender = level.getBlockState(above);
            if (!AllBlocks.STEAM_WHISTLE_EXTENSION.has(extender)) {
                return;
            }
            if (extender.getValue(WhistleExtenderBlock.SIZE) != size) {
                level.setBlock(above, extender.setValue(WhistleExtenderBlock.SIZE, size),
                        Block.UPDATE_NEIGHBORS | Block.UPDATE_CLIENTS);
            }
            above = above.above();
        }
    }

    /** 方向优先级扫描：正面 → 背面 → 左 → 右 → 上 → 下，取第一个命中的引擎种类。 */
    @Nullable
    private static HornKind detectEngine(Level level, BlockPos pos, BlockState state) {
        Direction facing = state.getValue(WhistleBlock.FACING);
        Direction[] order = {
                facing, facing.getOpposite(),
                facing.getCounterClockWise(), facing.getClockWise(),
                Direction.UP, Direction.DOWN};
        for (Direction dir : order) {
            HornKind kind = classify(level.getBlockState(pos.relative(dir)));
            if (kind != null) {
                return kind;
            }
        }
        return null;
    }

    @Nullable
    private static HornKind classify(BlockState state) {
        Block block = state.getBlock();
        // 蒸汽笛存在即蕴含 Create 在场，Create 类无需 ModList 守卫；
        // CDG/CCA 类引用各自守卫生效前不触达（JVM 惰性解析 instanceof 操作数）
        if (block instanceof SteamEngineBlock) {
            return HornKind.STEAM;
        }
        if (ModList.get().isLoaded("createdieselgenerators") && isCdgEngine(block)) {
            return HornKind.DIESEL;
        }
        if (ModList.get().isLoaded("createaddition") && isCcaElectric(block)) {
            return HornKind.ELEC;
        }
        return null;
    }

    private static boolean isCdgEngine(Block block) {
        return block instanceof DieselEngineBlock
                || block instanceof HugeDieselEngineBlock
                || block instanceof ModularDieselEngineBlock;
    }

    private static boolean isCcaElectric(Block block) {
        return block instanceof ElectricMotorBlock
                || block instanceof ModularAccumulatorBlock;
    }

    private TrainHorn() {
    }
}
