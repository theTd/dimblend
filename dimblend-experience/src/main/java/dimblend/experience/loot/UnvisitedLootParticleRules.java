package dimblend.experience.loot;

import net.minecraft.world.phys.Vec3;

/**
 * 未访问战利品容器提示的纯规则：扫描节奏、距离、粒子球内均匀分布、节流。
 * 与 {@link UnvisitedLootParticles} 拆开，便于无服务端/无注册表单测。
 */
public final class UnvisitedLootParticleRules {

    /** 服务端每 5 tick 扫一次已加载区块（约 4 次/秒）。 */
    public static final int SCAN_INTERVAL_TICKS = 5;
    /** 同一容器最多每 20 tick 冒一次，避免密集宝库刷屏。 */
    public static final int CONTAINER_COOLDOWN_TICKS = 20;
    /** 玩家与容器的可见半径（格）。 */
    public static final double VIEW_RADIUS = 24.0;
    /** 粒子相对容器中心的随机偏移半径（格）。 */
    public static final double SPREAD_RADIUS = 1.5;
    /** 单次扫描最多发出的容器数（全局上限）。 */
    public static final int MAX_PARTICLES_PER_SCAN = 64;
    /** 单个玩家单次扫描最多收到的粒子数。 */
    public static final int MAX_PARTICLES_PER_PLAYER_PER_SCAN = 8;

    /** 从未发过（冷却表的哨兵值）。 */
    public static final long NEVER = Long.MIN_VALUE;

    /** 该 tick 是否执行扫描。 */
    public static boolean isScanTick(long gameTime, int interval) {
        return interval > 0 && gameTime >= 0 && gameTime % interval == 0;
    }

    /** 距离判定（含边界）。 */
    public static boolean isWithin(Vec3 point, Vec3 center, double radius) {
        return point.distanceToSqr(center) <= radius * radius;
    }

    /** 同一容器是否已过冷却。 */
    public static boolean isDue(long now, long lastEmit) {
        if (lastEmit == NEVER) {
            return true;
        }
        return now - lastEmit >= CONTAINER_COOLDOWN_TICKS;
    }

    /**
     * 球内均匀分布：{@code u1/u2/u3 ∈ [0,1)} 分别映射半径立方根、方位角、极角余弦，
     * 结果长度必 ≤ {@link #SPREAD_RADIUS}。
     */
    public static Vec3 randomOffset(double u1, double u2, double u3) {
        double radius = SPREAD_RADIUS * Math.cbrt(clamp01(u1));
        double theta = 2.0 * Math.PI * clamp01(u2);
        double z = 2.0 * clamp01(u3) - 1.0;
        double horizontal = Math.sqrt(Math.max(0.0, 1.0 - z * z));
        return new Vec3(radius * horizontal * Math.cos(theta),
                radius * z,
                radius * horizontal * Math.sin(theta));
    }

    private static double clamp01(double value) {
        if (value < 0.0) {
            return 0.0;
        }
        return Math.min(value, 1.0 - 1.0e-12);
    }

    private UnvisitedLootParticleRules() {
    }
}
