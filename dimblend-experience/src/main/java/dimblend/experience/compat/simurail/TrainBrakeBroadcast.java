package dimblend.experience.compat.simurail;

import com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dimblend.experience.Config;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/**
 * 服务端刹车声广播（E3/E4 + 批次 1204 需求 6/8）。
 *
 * <p>两类声音共用本类：</p>
 * <ul>
 * <li><b>松闸短声</b>（E4）：沿检测仍在 {@code PhysicsBogeyBrakeSoundMixin}，经
 * {@link #updateMember} 的每架世界坐标注册表向同列车架补播一次
 * {@code brake_release}（半径 120m、速度窗 1.5 m/s、单沿 48、5 tick 去重）。</li>
 * <li><b>普通施闸持续声</b>（需求 6）：mixin 每 tick 只把
 * {@code (|visualSpeed|, getBrakeStrength() > 1e-6)} 采样进
 * {@link TrainDeadmanBrake}；{@link #onLevelTick} 每个 {@code ServerLevel} 每 tick
 * 聚合一次真实联挂编组，驱动纯状态机 {@link TrainBrakeSoundState}，唯一地
 * START / STOP 一次性声音实例（客户端 20 tick 线性淡出）。同速并排邻车不再误播：
 * 编组由自动车钩真实 partner 拓扑给出，与无人值守刹车同一口径。</li>
 * </ul>
 *
 * <p>只碰服务端：调用方须先确认非客户端；弱引用注册表 + 时间戳过期，被移除/卸载的
 * 车架自动脱落。</p>
 */
public final class TrainBrakeBroadcast {

    /** 同车判定半径（米）：覆盖 5 节编组整列；超长编组按就近截断（另有 {@code BROADCAST_CAP}）。 */
    public static final double BROADCAST_RADIUS = 120.0;
    private static final double BROADCAST_RADIUS_SQ = BROADCAST_RADIUS * BROADCAST_RADIUS;
    /** 同车速度一致窗（m/s）。 */
    private static final double SPEED_WINDOW = 1.5;
    /** 单次沿最多播放数：防超长编组/车场密集区包风暴。 */
    private static final int BROADCAST_CAP = 48;
    /** 成员活跃窗（tick）：超窗未登记视为已卸载，不补播。 */
    private static final long STALE_TICKS = 40L;
    /** 近邻车架的声源合并网格（米）：同一格只留一条，避免同波形在同一位置叠加过响。 */
    private static final double SOURCE_MERGE_GRID = 4.0D;
    /** PLAY 包听众半径（米）：再远本来就被 16 格原版衰减挡掉，不值得发包。 */
    private static final double LISTENER_RADIUS = 64.0D;

    private record Member(Vec3 worldPos, double speed, long tick, ResourceKey<Level> dim) {
    }

    /** One started epoch: who was told, and on which level (for unload cleanup). */
    private record Recipients(ServerLevel level, Set<UUID> players) {
    }

    private static final Map<PhysicsBogeyBlockEntity, Member> MEMBERS =
            Collections.synchronizedMap(new WeakHashMap<>());

    private static final TrainBrakeEdgeDeduplicator EDGES = new TrainBrakeEdgeDeduplicator();

    private static final Map<ServerLevel, TrainBrakeSoundState> SOUND_STATES = new IdentityHashMap<>();
    private static final Map<Long, Recipients> SOUND_RECIPIENTS = new HashMap<>();

    public static void register() {
        NeoForge.EVENT_BUS.addListener(TrainBrakeBroadcast::onLevelTick);
        NeoForge.EVENT_BUS.addListener(TrainBrakeBroadcast::onLevelUnload);
        NeoForge.EVENT_BUS.addListener(TrainBrakeBroadcast::onServerStopping);
    }

    private static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) {
            ResourceKey<Level> dimension = level.dimension();
            synchronized (MEMBERS) {
                MEMBERS.values().removeIf(member -> member.dim().equals(dimension));
            }
            EDGES.clearDimension(dimension);
            SOUND_STATES.remove(level);
            SOUND_RECIPIENTS.values().removeIf(recipients -> recipients.level() == level);
        }
    }

    private static void onServerStopping(ServerStoppingEvent event) {
        MEMBERS.clear();
        EDGES.clear();
        SOUND_STATES.clear();
        SOUND_RECIPIENTS.clear();
    }

    private TrainBrakeBroadcast() {
    }

    /** 每服务端 tick 登记一次世界坐标、|visualSpeed| 与当前游戏 tick（调用方须已确认非客户端）。 */
    public static void updateMember(PhysicsBogeyBlockEntity bogey, double speed, long nowTick) {
        if (bogey.isRemoved()) {
            MEMBERS.remove(bogey);
            return;
        }
        Vec3 world = Sable.HELPER.projectOutOfSubLevel(bogey.getLevel(), bogey.getBlockPos().getCenter());
        ResourceKey<Level> dimension = bogey.getLevel().dimension();
        MEMBERS.put(bogey, new Member(world, speed, nowTick, dimension));
        if ((nowTick & 63L) == 0L) {
            prune(dimension, nowTick);
        }
    }

    public static void forget(PhysicsBogeyBlockEntity bogey) {
        MEMBERS.remove(bogey);
    }

    /**
     * 沿触发整车广播：在注册表快照内按距离由近及远逐个播音（含触发者自身）。
     *
     * @return 实际播放数（去重跳过时为 0）。
     */
    public static int broadcast(Level level, Vec3 edgeWorldPos, double edgeSpeed,
                                SoundEvent event, float volume, float pitch, long nowTick) {
        ResourceKey<Level> dim = level.dimension();
        if (!EDGES.shouldBroadcast(dim, edgeWorldPos, event, nowTick)) {
            return 0;
        }
        List<Member> targets = new ArrayList<>();
        synchronized (MEMBERS) {
            for (Map.Entry<PhysicsBogeyBlockEntity, Member> entry : MEMBERS.entrySet()) {
                if (entry.getKey().isRemoved()) {
                    continue;
                }
                Member member = entry.getValue();
                if (nowTick - member.tick() > STALE_TICKS || !member.dim().equals(dim)) {
                    continue;
                }
                if (member.worldPos().distanceToSqr(edgeWorldPos) > BROADCAST_RADIUS_SQ) {
                    continue;
                }
                if (Math.abs(member.speed() - edgeSpeed) > SPEED_WINDOW) {
                    continue;
                }
                targets.add(member);
            }
        }
        targets.sort((a, b) -> Double.compare(
                a.worldPos().distanceToSqr(edgeWorldPos), b.worldPos().distanceToSqr(edgeWorldPos)));
        int plays = 0;
        for (Member target : targets) {
            if (plays >= BROADCAST_CAP) {
                break;
            }
            level.playSound(null, target.worldPos().x, target.worldPos().y, target.worldPos().z,
                    event, SoundSource.BLOCKS, volume, pitch);
            plays++;
        }
        return plays;
    }

    // ---------------------------------------------------------------------------------------
    // 普通刹车持续声（需求 6）
    // ---------------------------------------------------------------------------------------

    /**
     * One aggregation per {@code ServerLevel} per tick: real consists -> pure state machine ->
     * at most one START / STOP per edge. Runs after {@code TrainDeadmanBrake}'s own level tick
     * (registered first), so a latch applied this tick — the Dragon Chase ender brake or the
     * unattended 8 s deadman latch alike (batch 1207 · item 16) — already suppresses the normal
     * sound: {@code brakeSoundGroups} flags any consist sitting in the shared latch table.
     */
    private static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !Config.isLoaded()) {
            return;
        }
        List<TrainBrakeSoundState.Group> groups = TrainDeadmanBrake.brakeSoundGroups(level);
        TrainBrakeSoundState state = SOUND_STATES.computeIfAbsent(level, key -> new TrainBrakeSoundState());
        List<TrainBrakeSoundState.Command> commands =
                state.update(level.getGameTime(), groups, Config.TRAIN_SOUNDS.get());
        for (TrainBrakeSoundState.Command command : commands) {
            if (command.action() == TrainBrakeSoundState.Action.START) {
                start(level, command);
            } else {
                stop(level, command);
            }
        }
    }

    private static void start(ServerLevel level, TrainBrakeSoundState.Command command) {
        List<TrainBrakeSoundPayload.Source> sources = sourcesFor(level, command.carriages());
        if (sources.isEmpty()) {
            // No locatable source: create no sound, but remember the epoch so a later STOP is a no-op.
            SOUND_RECIPIENTS.put(command.epoch(), new Recipients(level, Set.of()));
            return;
        }
        List<ServerPlayer> listeners = listenersFor(level, sources);
        if (sources.size() > TrainBrakeSoundPayload.MAX_SOURCES) {
            Vec3 anchor = sources.get(0).worldFallback();
            sources.sort(Comparator.comparingDouble(source -> nearestDistanceSqr(source, listeners, anchor)));
            sources = new ArrayList<>(sources.subList(0, TrainBrakeSoundPayload.MAX_SOURCES));
        }
        Set<UUID> recipients = new HashSet<>();
        for (ServerPlayer player : listeners) {
            recipients.add(player.getUUID());
        }
        SOUND_RECIPIENTS.put(command.epoch(), new Recipients(level, Set.copyOf(recipients)));
        for (ServerPlayer player : listeners) {
            TrainBrakeSoundPayload.sendStart(level, player, command.epoch(), sources);
        }
    }

    private static void stop(ServerLevel level, TrainBrakeSoundState.Command command) {
        Recipients recipients = SOUND_RECIPIENTS.remove(command.epoch());
        if (recipients == null || recipients.players().isEmpty()) {
            return;
        }
        // Only the original listeners are told: players who joined later never heard the one-shot,
        // and a player who left the dimension already cleared its client instances.
        for (ServerPlayer player : level.getServer().getPlayerList().getPlayers()) {
            if (!recipients.players().contains(player.getUUID()) || player.serverLevel() != level) {
                continue;
            }
            TrainBrakeSoundPayload.sendStop(level, player, command.epoch());
        }
    }

    /** Every bogey of the started carriages as a locatable source, near-identical ones merged. */
    private static List<TrainBrakeSoundPayload.Source> sourcesFor(ServerLevel level, Collection<UUID> carriageIds) {
        var container = SubLevelContainer.getContainer(level);
        List<TrainBrakeSoundPayload.Source> sources = new ArrayList<>();
        Set<Long> cells = new HashSet<>();
        for (UUID carriageId : carriageIds) {
            SubLevel carriage = container == null ? null : container.getSubLevel(carriageId);
            if (carriage == null || carriage.isRemoved()) {
                continue;
            }
            for (var actor : carriage.getPlot().getBlockEntityActors()) {
                if (!(actor instanceof PhysicsBogeyBlockEntity bogey) || bogey.isRemoved()) {
                    continue;
                }
                BlockPos plotPos = bogey.getBlockPos();
                Vec3 world = Sable.HELPER.projectOutOfSubLevel(level, plotPos.getCenter());
                if (!Double.isFinite(world.x) || !Double.isFinite(world.y) || !Double.isFinite(world.z)) {
                    continue;
                }
                if (!cells.add(gridCell(world))) {
                    continue; // same 4 m cell: one waveform is enough
                }
                sources.add(new TrainBrakeSoundPayload.Source(carriageId, plotPos, world));
            }
        }
        return sources;
    }

    /** Alive, non-spectator players of this level within {@link #LISTENER_RADIUS} of any source. */
    private static List<ServerPlayer> listenersFor(ServerLevel level, List<TrainBrakeSoundPayload.Source> sources) {
        List<ServerPlayer> listeners = new ArrayList<>();
        double radiusSqr = LISTENER_RADIUS * LISTENER_RADIUS;
        for (ServerPlayer player : level.players()) {
            if (!player.isAlive() || player.isSpectator()) {
                continue;
            }
            Vec3 position = player.position();
            for (TrainBrakeSoundPayload.Source source : sources) {
                if (source.worldFallback().distanceToSqr(position) <= radiusSqr) {
                    listeners.add(player);
                    break;
                }
            }
        }
        return listeners;
    }

    private static double nearestDistanceSqr(TrainBrakeSoundPayload.Source source,
                                             List<ServerPlayer> listeners, Vec3 anchor) {
        if (listeners.isEmpty()) {
            return source.worldFallback().distanceToSqr(anchor);
        }
        double min = Double.MAX_VALUE;
        for (ServerPlayer player : listeners) {
            min = Math.min(min, source.worldFallback().distanceToSqr(player.position()));
        }
        return min;
    }

    private static long gridCell(Vec3 pos) {
        long x = (long) Math.floor(pos.x / SOURCE_MERGE_GRID) & 0x1FFFFFL;
        long y = (long) Math.floor(pos.y / SOURCE_MERGE_GRID) & 0x1FFFFFL;
        long z = (long) Math.floor(pos.z / SOURCE_MERGE_GRID) & 0x1FFFFFL;
        return (x << 42) | (z << 21) | y;
    }

    private static void prune(ResourceKey<Level> dimension, long nowTick) {
        synchronized (MEMBERS) {
            MEMBERS.entrySet().removeIf(entry ->
                    entry.getKey().isRemoved() || (entry.getValue().dim().equals(dimension)
                            && nowTick - entry.getValue().tick() > STALE_TICKS * 4L));
        }
    }
}
