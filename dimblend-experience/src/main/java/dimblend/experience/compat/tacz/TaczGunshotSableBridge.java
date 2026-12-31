package dimblend.experience.compat.tacz;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Sable 子层级判定与跨空间实体扫描的惰性桥（批次 1219 · TaCZ 枪声引怪；批次 1231b · 2 格物理球全空间扫）。
 *
 * <p>对 {@code dev.ryanhcode.sable.*} 的引用全部放在惰性内部类 {@link Access} 里（与
 * {@code dimblend.experience.compat.sable.SableCropPlacementRules.SubLevelAccess} 同一范式）：
 * Sable 缺席时类初始化阶段不会去解析 Sable 类型，只有调用方先过 {@code ModList.get().isLoaded("sable")}
 * 守卫才会触达这里的静态方法。</p>
 */
final class TaczGunshotSableBridge {

    /** 该实体是否位于某个 Sable 子层级（载具 plot）里——其坐标是 plot 坐标而非 world 坐标。 */
    static boolean isInSubLevel(Entity entity) {
        return Access.isInSubLevel(entity);
    }

    /** 两个实体是否在同一个 Sable 子层级里（两者都不在子层级时返回 false）。 */
    static boolean isInSameSubLevel(Entity a, Entity b) {
        return Access.isInSameSubLevel(a, b);
    }

    /**
     * 对称收集与 {@code shooter} 真实物理距离 {@code <= radius} 的全部存活 {@link Mob}：
     * 同时扫描世界空间与所有相交 Sable 子层级（含射击者所在子层级，覆盖 world↔world、world↔plot、
     * plot↔world、同 plot 与相邻双 plot），去重后统一用
     * {@code Sable.HELPER.distanceSquaredWithSubLevels} 校验物理平方距离。
     */
    static List<Mob> collectMobsWithinPhysicalRadius(ServerLevel level, LivingEntity shooter, Vec3 soundWorld,
            double radius, double broadPhasePadding) {
        return Access.collectMobsWithinPhysicalRadius(level, shooter, soundWorld, radius, broadPhasePadding);
    }

    /** 只在 Sable 守卫通过后被触达，Sable 缺席时不会加载其类型。 */
    private static final class Access {
        private static boolean isInSubLevel(Entity entity) {
            return dev.ryanhcode.sable.Sable.HELPER.getContaining(entity) != null;
        }

        private static boolean isInSameSubLevel(Entity a, Entity b) {
            Object subLevel = dev.ryanhcode.sable.Sable.HELPER.getContaining(a);
            return subLevel != null && subLevel == dev.ryanhcode.sable.Sable.HELPER.getContaining(b);
        }

        private static List<Mob> collectMobsWithinPhysicalRadius(ServerLevel level, LivingEntity shooter,
                Vec3 soundWorld, double radius, double broadPhasePadding) {
            double halfExtent = radius + broadPhasePadding;
            double boxSize = halfExtent * 2.0D;
            Set<Mob> candidates = new LinkedHashSet<>();

            AABB worldBox = AABB.ofSize(soundWorld, boxSize, boxSize, boxSize);
            candidates.addAll(level.getEntitiesOfClass(Mob.class, worldBox,
                    mob -> mob != shooter && mob.isAlive() && !mob.isRemoved()));

            Set<dev.ryanhcode.sable.sublevel.SubLevel> subLevels =
                    Collections.newSetFromMap(new IdentityHashMap<>());
            dev.ryanhcode.sable.sublevel.SubLevel shooterSub =
                    dev.ryanhcode.sable.Sable.HELPER.getContaining(shooter);
            if (shooterSub != null) {
                subLevels.add(shooterSub);
            }
            Iterable<dev.ryanhcode.sable.sublevel.SubLevel> intersecting =
                    dev.ryanhcode.sable.Sable.HELPER.getAllIntersecting(
                            level, new dev.ryanhcode.sable.companion.math.BoundingBox3d(worldBox));
            for (dev.ryanhcode.sable.sublevel.SubLevel sub : intersecting) {
                if (sub != null) {
                    subLevels.add(sub);
                }
            }

            org.joml.Vector3d globalOrigin = new org.joml.Vector3d(soundWorld.x, soundWorld.y, soundWorld.z);
            org.joml.Vector3d localOrigin = new org.joml.Vector3d();
            for (dev.ryanhcode.sable.sublevel.SubLevel sub : subLevels) {
                dev.ryanhcode.sable.companion.math.Pose3dc pose = sub.logicalPose();
                if (pose == null) {
                    continue;
                }
                pose.transformPositionInverse(globalOrigin, localOrigin);
                AABB plotBox = AABB.ofSize(new Vec3(localOrigin.x, localOrigin.y, localOrigin.z),
                        boxSize, boxSize, boxSize);
                candidates.addAll(level.getEntitiesOfClass(Mob.class, plotBox,
                        mob -> mob != shooter && mob.isAlive() && !mob.isRemoved()));
            }

            if (candidates.isEmpty()) {
                return List.of();
            }
            Vec3 shooterPos = shooter.position();
            double radiusSq = radius * radius;
            List<Mob> within = new ArrayList<>(candidates.size());
            for (Mob mob : candidates) {
                Vec3 mobPos = mob.position();
                double distSq = dev.ryanhcode.sable.Sable.HELPER.distanceSquaredWithSubLevels(
                        level, shooterPos.x, shooterPos.y, shooterPos.z, mobPos.x, mobPos.y, mobPos.z);
                if (distSq >= 0.0D && distSq <= radiusSq) {
                    within.add(mob);
                }
            }
            return within;
        }
    }

    private TaczGunshotSableBridge() {
    }
}