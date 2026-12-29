package dimblend.experience.compat.create;

import dimblend.api.WorldPositions;
import dimblend.experience.compat.sable.SableConsistGraph;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;

/**
 * 批次 1229 N6/N7/N8 共享的列车幽匿归属与近期触发登记表。
 *
 * <p>解决两点：</p>
 * <ol>
 *   <li><b>整列编组归属</b>：原先蒸汽笛只按单节子世界 UUID 查同车乘客，玩家站在联挂的另一节车厢或
 *       停站下车在车旁时归属实体变成 {@code null}，原版尖啸器 {@code tryGetPlayer(null) == null}
 *       直接拒收。本类按整列联挂编组（跨所有联挂车厢 + 车体包围盒兜底）优先归属生存/冒险乘客，
 *       其次创造乘客，车上无人时回退到发射半径内最近的存活非旁观玩家。</li>
 *   <li><b>近期触发标记</b>：汽笛/柴油机激活感测体后，短时记录 {@code (sensorWorldPos, tick, playerId)}
 *       （有效期 200 tick），供 8 格内被波及的尖啸器识别“这次尖啸来自远程列车声源”，从而把尖啸声、
 *       黑暗与回复音同步到 40~128 格外的车上乘客。</li>
 * </ol>
 */
public final class TrainSculkAttribution {

    private static final long MARKER_TTL_TICKS = 200L;
    private static final int MAX_MARKERS_PER_DIM = 256;
    private static final double SHRIEKER_LINK_RADIUS_SQR = 12.0D * 12.0D;

    private record TriggerMarker(Vec3 sensorWorldPos, long tick, @Nullable UUID playerId) {
    }

    private static final Map<ResourceKey<Level>, Deque<TriggerMarker>> RECENT_TRIGGERS = new HashMap<>();

    private TrainSculkAttribution() {
    }

    /**
     * 为列车（或地面）汽笛/柴油机选出幽匿归属玩家：
     * 优先同编组存活生存/冒险乘客 → 同编组创造乘客 → 半径内最近生存/冒险玩家 → 半径内最近创造玩家。
     */
    @Nullable
    public static ServerPlayer resolveSourcePlayer(
            ServerLevel level, @Nullable Object sourceSubObj, Vec3 worldCenter, double fallbackRadius) {
        if (level == null || worldCenter == null) {
            return null;
        }
        List<ServerPlayer> consistPlayers = collectConsistPlayers(level, sourceSubObj);
        ServerPlayer picked = pickPreferred(consistPlayers, worldCenter);
        if (picked != null) {
            return picked;
        }
        double radiusSq = fallbackRadius * fallbackRadius;
        List<ServerPlayer> nearby = new ArrayList<>();
        for (ServerPlayer player : level.players()) {
            if (!player.isAlive() || player.isSpectator()) {
                continue;
            }
            Vec3 playerWorld = projectPlayerToWorld(level, player);
            if (playerWorld.distanceToSqr(worldCenter) <= radiusSq) {
                nearby.add(player);
            }
        }
        return pickPreferred(nearby, worldCenter);
    }

    /** 收集与 {@code sourceSubObj} 处于同一联挂编组上的全部存活非旁观玩家（Sable 缺席时为空）。 */
    public static List<ServerPlayer> collectConsistPlayers(ServerLevel level, @Nullable Object sourceSubObj) {
        if (level == null || sourceSubObj == null || !ModList.get().isLoaded("sable")) {
            return List.of();
        }
        return SableBridge.collectConsistPlayers(level, sourceSubObj);
    }

    /** 记录一次由列车汽笛/柴油机触发的感测体激活，供紧随其后的尖啸器识别。 */
    public static void recordTrainTrigger(ServerLevel level, Vec3 sensorWorldPos, @Nullable ServerPlayer player) {
        if (level == null || sensorWorldPos == null) {
            return;
        }
        long now = level.getGameTime();
        Deque<TriggerMarker> queue = RECENT_TRIGGERS.computeIfAbsent(level.dimension(), ignored -> new ArrayDeque<>());
        prune(queue, now);
        while (queue.size() >= MAX_MARKERS_PER_DIM) {
            queue.pollFirst();
        }
        queue.addLast(new TriggerMarker(sensorWorldPos, now, player == null ? null : player.getUUID()));
    }

    /** 判断某尖啸器本次触发是否来自近期列车汽笛/柴油机，或触发玩家当前正位于 Sable 列车上。 */
    public static boolean isTrainRelatedShriek(ServerLevel level, BlockPos shriekerPos, @Nullable ServerPlayer player) {
        if (level == null || shriekerPos == null) {
            return false;
        }
        if (player != null && isPlayerOnTrain(level, player)) {
            return true;
        }
        Deque<TriggerMarker> queue = RECENT_TRIGGERS.get(level.dimension());
        if (queue == null || queue.isEmpty()) {
            return false;
        }
        long now = level.getGameTime();
        prune(queue, now);
        Vec3 shriekerWorld = projectPosToWorld(level, shriekerPos);
        for (TriggerMarker marker : queue) {
            if (marker.sensorWorldPos().distanceToSqr(shriekerWorld) <= SHRIEKER_LINK_RADIUS_SQR) {
                return true;
            }
        }
        return false;
    }

    /** 玩家是否正处于某个 Sable 子世界上（Sable 未安装时恒为 false）。 */
    public static boolean isPlayerOnTrain(ServerLevel level, ServerPlayer player) {
        if (level == null || player == null || !ModList.get().isLoaded("sable")) {
            return false;
        }
        return SableBridge.isPlayerOnTrain(level, player);
    }

    /** 投影玩家位置到世界坐标系（不依赖 Sable 必装）。 */
    public static Vec3 projectPlayerToWorld(ServerLevel level, ServerPlayer player) {
        if (ModList.get().isLoaded("dimblend")) {
            return WorldPositions.projectToWorld(level, player.position());
        }
        return player.position();
    }

    /** 投影方块中心到世界坐标系（不依赖 Sable 必装）。 */
    public static Vec3 projectPosToWorld(ServerLevel level, BlockPos pos) {
        Vec3 center = Vec3.atCenterOf(pos);
        if (ModList.get().isLoaded("dimblend")) {
            return WorldPositions.projectToWorld(level, center);
        }
        return center;
    }

    public static void clearDimension(ResourceKey<Level> dimension) {
        RECENT_TRIGGERS.remove(dimension);
    }

    public static void clearAll() {
        RECENT_TRIGGERS.clear();
    }

    private static void prune(Deque<TriggerMarker> queue, long now) {
        while (!queue.isEmpty()) {
            TriggerMarker head = queue.peekFirst();
            if (now - head.tick() > MARKER_TTL_TICKS || now < head.tick()) {
                queue.pollFirst();
            } else {
                break;
            }
        }
    }

    @Nullable
    private static ServerPlayer pickPreferred(List<ServerPlayer> candidates, Vec3 worldCenter) {
        ServerPlayer bestSurvival = null;
        double bestSurvivalDist = Double.POSITIVE_INFINITY;
        ServerPlayer bestCreative = null;
        double bestCreativeDist = Double.POSITIVE_INFINITY;
        for (ServerPlayer player : candidates) {
            if (!player.isAlive() || player.isSpectator()) {
                continue;
            }
            Vec3 pos = projectPlayerToWorld(player.serverLevel(), player);
            double d = pos.distanceToSqr(worldCenter);
            if (!player.isCreative()) {
                if (d < bestSurvivalDist) {
                    bestSurvivalDist = d;
                    bestSurvival = player;
                }
            } else if (d < bestCreativeDist) {
                bestCreativeDist = d;
                bestCreative = player;
            }
        }
        return bestSurvival != null ? bestSurvival : bestCreative;
    }

    private static final class SableBridge {
        private static List<ServerPlayer> collectConsistPlayers(ServerLevel level, Object sourceSubObj) {
            if (!(sourceSubObj instanceof dev.ryanhcode.sable.sublevel.ServerSubLevel start) || start.isRemoved()) {
                return List.of();
            }
            List<dev.ryanhcode.sable.sublevel.ServerSubLevel> consist =
                    SableConsistGraph.connectedSubLevels(level, start);
            if (consist.isEmpty()) {
                return List.of();
            }
            Set<UUID> consistIds = new HashSet<>();
            List<AABB> consistBoxes = new ArrayList<>();
            for (dev.ryanhcode.sable.sublevel.ServerSubLevel sub : consist) {
                UUID id = sub.getUniqueId();
                if (id != null) {
                    consistIds.add(id);
                }
                dev.ryanhcode.sable.companion.math.BoundingBox3dc bb = sub.boundingBox();
                if (bb != null) {
                    consistBoxes.add(new AABB(bb.minX(), bb.minY(), bb.minZ(), bb.maxX(), bb.maxY(), bb.maxZ())
                            .inflate(1.5D, 2.0D, 1.5D));
                }
            }
            List<ServerPlayer> out = new ArrayList<>();
            for (ServerPlayer player : level.players()) {
                if (!player.isAlive() || player.isSpectator()) {
                    continue;
                }
                dev.ryanhcode.sable.companion.SubLevelAccess attached =
                        dev.ryanhcode.sable.companion.SableCompanion.INSTANCE.getTrackingOrVehicleSubLevel(player);
                if (attached != null && attached.getUniqueId() != null && consistIds.contains(attached.getUniqueId())) {
                    out.add(player);
                    continue;
                }
                Vec3 playerWorld = dev.ryanhcode.sable.companion.SableCompanion.INSTANCE
                        .projectOutOfSubLevel(level, player.position());
                for (AABB box : consistBoxes) {
                    if (box.contains(playerWorld)) {
                        out.add(player);
                        break;
                    }
                }
            }
            return out;
        }

        private static boolean isPlayerOnTrain(ServerLevel level, ServerPlayer player) {
            try {
                if (dev.ryanhcode.sable.companion.SableCompanion.INSTANCE.getTrackingOrVehicleSubLevel(player) != null) {
                    return true;
                }
                if (dev.ryanhcode.sable.Sable.HELPER.getContaining(level, player.blockPosition()) != null) {
                    return true;
                }
                dev.ryanhcode.sable.api.sublevel.SubLevelContainer container =
                        dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(level);
                if (container == null) {
                    return false;
                }
                Vec3 worldPos = dev.ryanhcode.sable.companion.SableCompanion.INSTANCE
                        .projectOutOfSubLevel(level, player.position());
                for (dev.ryanhcode.sable.sublevel.SubLevel sub : container.getAllSubLevels()) {
                    if (sub instanceof dev.ryanhcode.sable.sublevel.ServerSubLevel serverSub && !serverSub.isRemoved()) {
                        dev.ryanhcode.sable.companion.math.BoundingBox3dc bb = serverSub.boundingBox();
                        if (bb != null && new AABB(bb.minX(), bb.minY(), bb.minZ(), bb.maxX(), bb.maxY(), bb.maxZ())
                                .inflate(1.0D, 1.5D, 1.0D).contains(worldPos)) {
                            return true;
                        }
                    }
                }
                return false;
            } catch (RuntimeException | LinkageError ignored) {
                return false;
            }
        }
    }
}
