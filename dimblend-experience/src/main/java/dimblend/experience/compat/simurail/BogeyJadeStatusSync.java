package dimblend.experience.compat.simurail;

import com.crystaelix.simurail.content.automatic_coupler.AutomaticCouplerBlockEntity;
import com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity;
import com.crystaelix.simurail.content.bogey.PhysicsBogeyOptions;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.plot.LevelPlot;

import dimblend.experience.Config;
import dimblend.experience.mixin.compat.simurail.AutomaticCouplerPartnerAccessor;
import dimblend.experience.network.ClientPayloadReceiver;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * 物理转向架 Jade 状态的服务端权威快照与 S2C 同步。
 *
 * <p>生命周期照搬 {@link MinimumSpeedSync} / {@code TrainDeadmanSync}：每 {@link #SCAN_INTERVAL_TICKS}
 * tick 采一次全维度快照并和上次已广播的快照比对，<b>只在有变化时</b>向该维度广播整份
 * {@link BogeyJadeStatusPayload}（快照从当前已加载子层级重算，已移除/解散的转向架自然被剪掉）；
 * 登录、换维度、重生的玩家单独收到当前维度全量快照；维度卸载/停服清空基线。</p>
 *
 * <p>为什么在服务端算：Jade 的服务端数据请求按玩家与目标距离截断，Sable 子层级的 plot 坐标
 * 必被丢弃；而且客户端 plot 侧的红石信号、联挂编组被动刹车与 Create 选项/转速同步都不保证
 * 与服务端一致。状态判定本身在纯类 {@link BogeyJadeStatus} 里，这里只负责采集原始事实。</p>
 *
 * <p>所有 Simurail / Sable 类型引用都收在惰性内部类 {@link Simurail} 里：外层类在
 * simurail / sable 缺席时仍可被加载（{@link #register()} 无条件挂生命周期监听，
 * 登录补发空快照会清掉客户端旧缓存），只有两前置都在场时才会触达内部类。</p>
 */
public final class BogeyJadeStatusSync {

    /** 客户端收件人（安装点：客户端 setup 里 {@code RECEIVER.install(ClientBogeyJadeStatus::accept)}）。 */
    public static final ClientPayloadReceiver<BogeyJadeStatusPayload> RECEIVER = new ClientPayloadReceiver<>();

    /** 扫描周期（tick）：2 tick = 10 Hz，Jade 行跟手且只在变化时发包。 */
    public static final int SCAN_INTERVAL_TICKS = 2;

    /** 上次真正广播出去的每维度快照（服务端主线程独占访问；入境补发不推进它）。 */
    private static final Map<ResourceKey<Level>, Map<BlockPos, BogeyJadeStatus>> LAST_SENT = new HashMap<>();

    public static void register() {
        if (ModList.get().isLoaded("simurail") && ModList.get().isLoaded("sable")) {
            NeoForge.EVENT_BUS.addListener(BogeyJadeStatusSync::onLevelTick);
        }
        NeoForge.EVENT_BUS.addListener(BogeyJadeStatusSync::onLoggedIn);
        NeoForge.EVENT_BUS.addListener(BogeyJadeStatusSync::onDimensionChanged);
        NeoForge.EVENT_BUS.addListener(BogeyJadeStatusSync::onRespawn);
        NeoForge.EVENT_BUS.addListener(BogeyJadeStatusSync::onLevelUnload);
        NeoForge.EVENT_BUS.addListener(BogeyJadeStatusSync::onServerStopping);
    }

    /** 挂进现有的 {@code TrainDeadmanNetwork} registrar（同一通道，协议版本需随之 +1）。 */
    public static void registerPayloads(PayloadRegistrar registrar) {
        registrar.playToClient(BogeyJadeStatusPayload.TYPE, BogeyJadeStatusPayload.STREAM_CODEC, RECEIVER::handle);
    }

    private static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        if (level.getGameTime() % SCAN_INTERVAL_TICKS != 0L) {
            return;
        }
        ResourceKey<Level> dim = level.dimension();
        Map<BlockPos, BogeyJadeStatus> current = snapshot(level);
        Map<BlockPos, BogeyJadeStatus> previous = LAST_SENT.getOrDefault(dim, Map.of());
        if (previous.equals(current)) {
            return;
        }
        if (current.isEmpty()) {
            LAST_SENT.remove(dim);
        } else {
            LAST_SENT.put(dim, current);
        }
        PacketDistributor.sendToPlayersInDimension(level, new BogeyJadeStatusPayload(dim, current));
    }

    private static void onLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        sendCurrent(event.getEntity());
    }

    private static void onDimensionChanged(PlayerEvent.PlayerChangedDimensionEvent event) {
        sendCurrent(event.getEntity());
    }

    private static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        sendCurrent(event.getEntity());
    }

    private static void sendCurrent(Player entity) {
        if (!(entity instanceof ServerPlayer player)) {
            return;
        }
        ServerLevel level = player.serverLevel();
        ResourceKey<Level> dim = level.dimension();
        Map<BlockPos, BogeyJadeStatus> current = snapshot(level);
        // 故意不改 LAST_SENT：补发只给入境玩家，广播基线仍是「上次真正广播出去的那份」。
        // 若这里把基线悄悄推进到 current，在线玩家会漏掉上次扫描之后发生的变化。
        PacketDistributor.sendToPlayer(player, new BogeyJadeStatusPayload(dim, current));
    }

    private static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) {
            LAST_SENT.remove(level.dimension());
        }
    }

    private static void onServerStopping(ServerStoppingEvent event) {
        LAST_SENT.clear();
    }

    /**
     * 采当前维度快照。simurail / sable 缺席时返回空表（不触达 {@link Simurail} 内部类，
     * 避免 compileOnly 类型在缺席安装里被解析）。
     */
    static Map<BlockPos, BogeyJadeStatus> snapshot(ServerLevel level) {
        if (!ModList.get().isLoaded("simurail") || !ModList.get().isLoaded("sable")) {
            return Map.of();
        }
        return Simurail.compute(level);
    }

    /**
     * 惰性内部类：所有 Simurail / Sable 类型引用都在这里，只有 simurail + sable 都在场时才会加载。
     */
    private static final class Simurail {

        /** 一个转向架采到的原始事实（坐标用 plot 坐标，和客户端 Jade 的 {@code BlockPos} 同空间）。 */
        private record Facts(
                BlockPos pos,
                UUID carriageId,
                boolean enabled,
                boolean active,
                boolean overload,
                int driveDir,
                boolean minSpeed) {

            /** 本架真的在施闸（停用转向架不施力，也不算给其它转向架贡献被动刹车）。 */
            boolean ownBrake() {
                return enabled && (active || overload);
            }
        }

        private Simurail() {
        }

        static Map<BlockPos, BogeyJadeStatus> compute(ServerLevel level) {
            SubLevelContainer container = SubLevelContainer.getContainer(level);
            if (container == null) {
                return Map.of();
            }
            List<SubLevel> subLevels = new ArrayList<>();
            for (SubLevel sub : container.getAllSubLevels()) {
                if (sub != null && !sub.isRemoved() && sub.getLevel() == level) {
                    subLevels.add(sub);
                }
            }
            if (subLevels.isEmpty()) {
                return Map.of();
            }

            // 与 MinimumSpeedSync 同源：核心模组缺席时 MinimumSpeedBridge 恒返回空集。
            Set<UUID> pushing = MinimumSpeedBridge.activePushingSubLevels(level);
            Map<UUID, UUID> consistOf = BogeyJadeStatus.PASSIVE_BRAKE_WHOLE_CONSIST
                    ? consistRepresentatives(subLevels)
                    : null;

            List<Facts> facts = new ArrayList<>();
            for (SubLevel sub : subLevels) {
                LevelPlot plot = sub.getPlot();
                if (plot == null) {
                    continue;
                }
                UUID carriageId = sub.getUniqueId();
                boolean minSpeed = pushing.contains(carriageId);
                for (var actor : plot.getBlockEntityActors()) {
                    if (!(actor instanceof PhysicsBogeyBlockEntity bogey) || bogey.isRemoved()
                            || bogey.getLevel() != level) {
                        continue;
                    }
                    PhysicsBogeyOptions options = bogey.getOptions();
                    boolean enabled = options == null || options.enabled;
                    String modeName = options == null || options.controlMode == null
                            ? null : options.controlMode.name();
                    // 读原始控制强度（E9 压顶只会压小正信号，>0 / <1 的判据不变），
                    // 不读被 PhysicsBogeyDeadmanBrakeMixin 改写成 1.0 的 getBrakeStrength()。
                    BogeyJadeStatus.ControlMode mode = BogeyJadeStatus.controlModeOf(modeName);
                    double controlStrength = bogey.getControlStrength();
                    boolean active = BogeyJadeStatus.activeRedstoneBrake(mode, controlStrength);
                    // 锁存表 = 无人值守 8s 锁存 ∪ 末影龙追逐的末影刹车，与锁存粒子/强制满刹同一口径。
                    boolean overload = Config.isLoaded() && TrainDeadmanBrake.isLatched(bogey);
                    Direction facing = bogey.getFacing();
                    int facingStep = facing == null ? 0 : facing.getAxisDirection().getStep();
                    // STRENGTH / STRENGTH_INVERTED 有效强度为 0 时没有真实驱动力（转速非零也不显示驱动中）
                    int driveDir = BogeyJadeStatus.driveDirection(enabled, bogey.getSpeed(), facingStep,
                            mode, controlStrength);
                    facts.add(new Facts(bogey.getBlockPos().immutable(), carriageId, enabled, active, overload,
                            driveDir, minSpeed));
                }
            }
            if (facts.isEmpty()) {
                return Map.of();
            }

            // 每个作用域里正在刹车的转向架计数：本架之外还有别人在刹车 → 被动刹车。
            Map<UUID, Integer> brakingByScope = new HashMap<>();
            for (Facts f : facts) {
                if (f.ownBrake()) {
                    brakingByScope.merge(scopeOf(f.carriageId(), consistOf), 1, Integer::sum);
                }
            }
            Map<BlockPos, BogeyJadeStatus> statuses = new LinkedHashMap<>();
            for (Facts f : facts) {
                int othersBraking = brakingByScope.getOrDefault(scopeOf(f.carriageId(), consistOf), 0)
                        - (f.ownBrake() ? 1 : 0);
                statuses.put(f.pos(), BogeyJadeStatus.resolve(new BogeyJadeStatus.Input(
                        f.enabled(), f.overload(), f.active(), othersBraking > 0, f.driveDir(), f.minSpeed())));
            }
            return Collections.unmodifiableMap(statuses);
        }

        private static UUID scopeOf(UUID carriageId, Map<UUID, UUID> consistOf) {
            if (consistOf == null) {
                return carriageId;
            }
            return consistOf.getOrDefault(carriageId, carriageId);
        }

        /** 自动车钩连挂的真实编组：每个车厢 UUID → 该编组代表 UUID（同一编组共享计数）。 */
        private static Map<UUID, UUID> consistRepresentatives(List<SubLevel> subLevels) {
            List<TrainDeadmanMath.Carriage> carriages = new ArrayList<>(subLevels.size());
            for (SubLevel sub : subLevels) {
                carriages.add(new TrainDeadmanMath.Carriage(sub.getUniqueId(), partnersOf(sub), List.of()));
            }
            Map<UUID, UUID> representative = new HashMap<>();
            for (TrainDeadmanMath.Consist consist : TrainDeadmanMath.cluster(carriages)) {
                if (consist.carriageIds().isEmpty()) {
                    continue;
                }
                UUID key = consist.carriageIds().get(0);
                for (UUID id : consist.carriageIds()) {
                    representative.put(id, key);
                }
            }
            return representative;
        }

        /**
         * 一节车厢的自动车钩伙伴 UUID。读 Sable 依赖遍历用的同一连接 ID，不强制加载缺席的伙伴
         * （与 {@code TrainDeadmanBrake#partnersOf} 同一口径；未连挂返回空表）。
         */
        private static List<UUID> partnersOf(SubLevel carriage) {
            LevelPlot plot = carriage.getPlot();
            if (plot == null) {
                return List.of();
            }
            List<UUID> partners = new ArrayList<>();
            for (var actor : plot.getBlockEntityActors()) {
                if (actor instanceof AutomaticCouplerBlockEntity coupler && !coupler.isRemoved()) {
                    UUID partner = ((AutomaticCouplerPartnerAccessor) coupler).dimblend$getPartnerSubLevelId();
                    if (partner != null) {
                        partners.add(partner);
                    }
                }
            }
            return partners;
        }
    }

    private BogeyJadeStatusSync() {
    }
}