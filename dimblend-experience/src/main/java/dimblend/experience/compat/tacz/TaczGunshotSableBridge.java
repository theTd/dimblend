package dimblend.experience.compat.tacz;

import net.minecraft.world.entity.Entity;

/**
 * Sable 子层级判定的惰性桥（批次 1219 · TaCZ 枪声引怪）。
 *
 * <p>对 {@code Sable.HELPER} 的引用放在惰性内部类里（与
 * {@code dimblend.experience.compat.sable.SableCropPlacementRules.SubLevelAccess} 同一范式）：
 * Sable 缺席时类初始化阶段不会去解析 {@code dev.ryanhcode.sable.Sable}，只有调用方先过
 * {@code ModList.get().isLoaded("sable")} 守卫才会触达这里的静态方法。</p>
 *
 * <p>只用实体重载 {@code getContaining(Entity)}（按 {@code entity.chunkPosition()} 查
 * {@code LevelPlot}），避免 {@code getContaining(Level, Vec3)} 在 {@code Position} /
 * {@code Vector3dc} 两个重载之间的歧义。</p>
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

    /** 只在 Sable 守卫通过后被触达，Sable 缺席时不会加载其类型。 */
    private static final class Access {
        private static boolean isInSubLevel(Entity entity) {
            return dev.ryanhcode.sable.Sable.HELPER.getContaining(entity) != null;
        }

        private static boolean isInSameSubLevel(Entity a, Entity b) {
            Object subLevel = dev.ryanhcode.sable.Sable.HELPER.getContaining(a);
            return subLevel != null && subLevel == dev.ryanhcode.sable.Sable.HELPER.getContaining(b);
        }
    }

    private TaczGunshotSableBridge() {
    }
}