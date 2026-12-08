package dimblend.experience.loot;

import net.minecraft.world.phys.Vec3;

/**
 * 未访问战利品容器提示的纯规则：扫描节奏、距离、粒子高斯分布、节流。
 * 与 {@link UnvisitedLootParticles} 拆开，便于无服务端/无注册表单测。
 */
public final class UnvisitedLootParticleRules {

    /** 服务端每 5 tick 扫一次已加载区块（约 4 次/秒）。 */
    public static final int SCAN_INTERVAL_TICKS = 5;
    /** 同一容器最多每 20 tick 冒一次，避免密集宝库刷屏。 */
    public static final int CONTAINER_COOLDOWN_TICKS = 20;
    /** 玩家与容器的可见半径（格）。 */
    public static final double VIEW_RADIUS = 24.0;
    /** 粒子相对容器中心的单轴 3σ 距离（格）。 */
    public static final double SPREAD_RADIUS = 1.25;
    public static final double GAUSSIAN_SPREAD = SPREAD_RADIUS / 3.0;
    /** 每个容器在单个包内发送的粒子数。 */
    public static final int PARTICLES_PER_PULSE = 10;
    /** 单次扫描最多发出的容器数（全局上限）。 */
    public static final int MAX_PARTICLES_PER_SCAN = 64;
    /** 每玩家每次扫描的容器／包上限：8 个包，每包 10 颗粒子。 */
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

    private UnvisitedLootParticleRules() {
    }
}
