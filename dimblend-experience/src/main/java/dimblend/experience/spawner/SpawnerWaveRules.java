package dimblend.experience.spawner;

/**
 * 刷怪笼「生成 N 波后自毁」口径（2026-11-29，纯规则、可单测）。
 *
 * <p>用户口径是"生成 8 次"。这里的"一次"取 {@code BaseSpawner#serverTick} 的<b>一个产出波次</b>：
 * 同一 tick 里最多 {@code spawnCount}（默认 4）次尝试，只要有<b>至少 1 只</b>实体真的通过
 * {@code ServerLevel#tryAddFreshEntityWithPassengers} 加进了世界，就算这一波成立、计数 +1。
 * 一只都没加进去的 tick 不计（原版这种 tick 不 {@code delay()}，下一 tick 立刻重试，
 * 按"尝试次数"计数没有意义）。</p>
 *
 * <p>到达 {@link #WAVE_LIMIT} 的那一波<b>照常生成</b>，自毁在下一 tick 的 {@code serverTick} 开头执行
 * （先播图腾特效再销毁）——这样不会在生成循环中途把方块实体从世界摘掉。</p>
 */
public final class SpawnerWaveRules {

    /** 持久化 NBT 键：已完成的产出波次数（旧存档缺省 0）。 */
    public static final String NBT_KEY = "DimblendSpawnWaves";

    /** 触发自毁的波次数。 */
    public static final int WAVE_LIMIT = 8;

    /**
     * 下一个波次计数。
     *
     * @param current     当前已计数
     * @param anySpawned  本 tick 是否至少加进了一只实体
     * @return 有产出则 {@code current + 1}，否则原值
     */
    public static int nextWaveCount(int current, boolean anySpawned) {
        return anySpawned ? current + 1 : current;
    }

    /** 是否已到自毁阈值（{@code >= 8}）。 */
    public static boolean shouldSelfDestruct(int waves) {
        return waves >= WAVE_LIMIT;
    }

    public static int remainingWaves(int spawnWaves) {
        return Math.max(0, WAVE_LIMIT - Math.max(0, spawnWaves));
    }

    public static boolean shouldShowRemainingWaves(boolean nearPlayer, int spawnWaves) {
        return nearPlayer && remainingWaves(spawnWaves) > 0;
    }

    private SpawnerWaveRules() {
    }
}
