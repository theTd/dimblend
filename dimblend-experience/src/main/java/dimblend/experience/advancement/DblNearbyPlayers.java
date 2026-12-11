package dimblend.experience.advancement;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3dc;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;

public final class DblNearbyPlayers {
    private DblNearbyPlayers() {
    }

    public static void forEachWithin(ServerLevel level, BlockPos pos, double radius, Consumer<ServerPlayer> action) {
        Vec3 center = pos.getCenter();
        WorldLocation source = ModList.get().isLoaded("sable")
                ? SableAccess.resolve(level, center) : new WorldLocation(level, center);
        double radiusSquared = radius * radius;
        for (ServerPlayer player : source.level().players()) {
            if (!player.isSpectator() && player.position().distanceToSqr(source.position()) <= radiusSquared) {
                action.accept(player);
            }
        }
    }

    /**
     * 车厢被洗净时，把「在场」的玩家交给 {@code action}：玩家必须离这台车厢比离任意其它
     * 子关卡都近，且距离在 {@link DblCarwashCriteria#maxAwardDistance} 之内（水桶/海绵贴身、
     * 喷淋水枪按弹道射程放行）。距离闸门是必需的：只挑「最近的子关卡」会让世界另一头
     * 正好离这台车最近的玩家白拿洗车成就。
     */
    public static void forEachCleaningNearestSubLevel(ServerLevel plotLevel, BlockPos plotPos, BlockEntity be,
                                                        Predicate<ServerPlayer> playerFilter,
                                                        Consumer<ServerPlayer> action) {
        if (ModList.get().isLoaded("sable")) {
            SableAccess.forEachNearest(plotLevel, plotPos, be, playerFilter, action);
        }
    }

    private record WorldLocation(ServerLevel level, Vec3 position) {
    }

    private static final class SableAccess {
        private static WorldLocation resolve(ServerLevel level, Vec3 center) {
            if (Sable.HELPER.getContaining(level, center) instanceof ServerSubLevel subLevel) {
                return new WorldLocation(subLevel.getLevel(), Sable.HELPER.projectOutOfSubLevel(level, center));
            }
            return new WorldLocation(level, center);
        }

        private static void forEachNearest(ServerLevel level, BlockPos pos, BlockEntity be,
                                           Predicate<ServerPlayer> filter, Consumer<ServerPlayer> action) {
            var containing = be == null ? null : Sable.HELPER.getContaining(be);
            if (containing == null) {
                containing = Sable.HELPER.getContaining(level, pos);
            }
            if (!(containing instanceof ServerSubLevel cleaned) || cleaned.isRemoved()) {
                return;
            }
            ServerLevel parent = cleaned.getLevel();
            var container = SubLevelContainer.getContainer(parent);
            if (container == null) {
                return;
            }
            var loaded = container.getAllSubLevels();
            for (ServerPlayer player : parent.players()) {
                if (player.isSpectator() || !filter.test(player)) {
                    continue;
                }
                Vec3 position = player.position();
                double awardDistance = DblCarwashCriteria.maxAwardDistance(player);
                ServerSubLevel nearest = null;
                double nearestDistance = Double.POSITIVE_INFINITY;
                for (ServerSubLevel candidate : loaded) {
                    if (candidate.isRemoved()) {
                        continue;
                    }
                    double distance = distanceToBoundsSquared(position, candidate.boundingBox());
                    if (!DblCarwashCriteria.isWithinAwardDistance(distance, awardDistance)) {
                        // 够不着的玩家只是「碰巧离这台车最近」，不算在场（防止远处清洗点亮成就）。
                        continue;
                    }
                    if (distance < nearestDistance
                            || (distance == nearestDistance && nearest != null
                                && candidate.getUniqueId().compareTo(nearest.getUniqueId()) < 0)) {
                        nearestDistance = distance;
                        nearest = candidate;
                    }
                }
                if (nearest == cleaned) {
                    action.accept(player);
                }
            }
        }

        private static double distanceToBoundsSquared(Vec3 point, BoundingBox3dc bounds) {
            double dx = Math.max(0.0, Math.max(bounds.minX() - point.x, point.x - bounds.maxX()));
            double dy = Math.max(0.0, Math.max(bounds.minY() - point.y, point.y - bounds.maxY()));
            double dz = Math.max(0.0, Math.max(bounds.minZ() - point.z, point.z - bounds.maxZ()));
            return dx * dx + dy * dy + dz * dz;
        }
    }
}
