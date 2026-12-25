package dimblend.experience.compat.create;

import javax.annotation.Nullable;

/**
 * 特殊模式蒸汽笛（邻接引擎、红石上升沿起播）「激活幽匿感测体」的纯判定规则。
 * 零 Minecraft / Sable 依赖，单测直接锁定数值与开关。
 *
 * <p>规则：笛声以一个球心激活半径 128 格内所有<b>收起的</b>幽匿感测体/校准幽匿感测体：
 * 落在 Sable 子世界（列车）上时取该子世界质心（缺失时退到姿态原点，都拿不到则 fail-closed
 * 不激活）；放在普通地面（不在 Sable 子世界上，或 Sable 未加载）时退回蒸汽笛方块中心
 * {@code Vec3.atCenterOf(whistlePos)}（B3 决策 {@link #SABLE_ONLY} = {@code false}）。
 * 命中后按感测体宣告式激活：功率 15、频率 15、属性给同车乘客；一次激活的感测体数量严格
 * 大于 8 时给「保持安静II」。</p>
 */
public final class WhistleSculkRules {

    /** 作用半径（格）。 */
    public static final double RADIUS = 128.0D;
    public static final double RADIUS_SQ = RADIUS * RADIUS;
    public static final int CHUNK_SIZE = 16;

    /**
     * 决策开关（默认 {@code false}，批次 1225 B3 锁定）：不再限定只在 Sable 子世界（列车）上生效。
     * <ul>
     *   <li>蒸汽笛在 Sable 子世界上：球心取该子世界质心（缺质心退姿态原点），扫描主世界与
     *       半径内各 Sable 子世界两侧的感测体；</li>
     *   <li>放在普通地面（非 Sable 子世界）上：退回以蒸汽笛自身方块中心
     *       {@code Vec3.atCenterOf(whistlePos)} 为球心激活，蒸汽笛与附近 Sable 子世界的感测体
     *       都在扫描范围内。</li>
     * </ul>
     * 翻回 {@code true} 只作用于 Sable 子世界：普通地面不激活，且 Sable 未加载时直接放行。
     */
    public static final boolean SABLE_ONLY = false;
    /** 决策开关（默认 {@code true}）：只激活当前收起的感测体（{@code SculkSensorBlock.canActivate}）。 */
    public static final boolean INACTIVE_ONLY = true;

    /** 激活时 {@code sensor.activate(...)} 的振动频率与功率（与 /execute 类感测体激活的满值口径一致）。 */
    public static final int ACTIVATE_POWER = 15;
    public static final int ACTIVATE_FREQUENCY = 15;
    /** 激活一次 {@code setLastVibrationFrequency(15)} 后，感测体自身冷却 60 tick（原版 SCULK_SENSOR_COOLDOWN）。 */

    /** 激活调用的 {@code sourceEntity} 取自谁。 */
    public enum RecipientMode {
        /** 同车（同一 Sable 子世界 UUID）的全部存活非旁观玩家。 */
        ABOARD_PLAYERS,
        /** 球心半径内的全部存活非旁观玩家。 */
        WITHIN_RADIUS,
        /** 球心半径内最近的存活非旁观玩家（并列取先遍历到的）。 */
        NEAREST_WITHIN_RADIUS
    }

    /** {@code sourceEntity} 归属：默认取同车乘客；同车无存活玩家时为 null（仍激活感测体）。 */
    public static final RecipientMode ATTRIBUTE_TO_ABOARD_PLAYER = RecipientMode.ABOARD_PLAYERS;
    /** 「保持安静II」的授予对象：默认同车乘客。 */
    public static final RecipientMode KEEP_QUIET_II_RECIPIENTS = RecipientMode.ABOARD_PLAYERS;
    /** 一次笛声激活的感测体数量<b>严格大于</b>该值时授予「保持安静II」。 */
    public static final int KEEP_QUIET_II_MIN_EXCLUSIVE = 8;

    /** 区块是否已加载的纯查询（{@code (chunkX, chunkZ) -> boolean}，零 Minecraft 依赖便于单测）。 */
    @FunctionalInterface
    public interface ChunkPresence {
        boolean isLoaded(int chunkX, int chunkZ);
    }

    /**
     * 3×3 区块邻域是否全部已加载：以 {@code (chunkX, chunkZ)} 为中心的 9 个区块
     * （{@code dx, dz ∈ {-1, 0, 1}}）必须全部命中 {@code chunkLoaded}。
     *
     * <p>原因：原版 {@code SculkSensorBlock#activate(...)} 会做 {@code setBlock(..., 3)}
     * （{@code CollectingNeighborUpdater} 会同步通知到 2 格外）、{@code tryResonateVibration}
     * （1 格外）与 {@code gameEvent(SCULK_SENSOR_TENDRILS_CLICKING)}（半径 16 格，最多跨 1 个区块）。
     * 只判中心区块已加载时，靠近区块边界的感测体激活会同步强制加载相邻未加载区块；
     * 因此扫描与激活前都必须确认 3×3 邻域全部已加载。{@code chunkLoaded == null} 按未加载处理。</p>
     */
    public static boolean neighborhoodLoaded(int chunkX, int chunkZ, @Nullable ChunkPresence chunkLoaded) {
        if (chunkLoaded == null) {
            return false;
        }
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (!chunkLoaded.isLoaded(chunkX + dx, chunkZ + dz)) {
                    return false;
                }
            }
        }
        return true;
    }

    /** 三个分量都有限（NaN / ∞ 不可用于坐标变换）。 */
    public static boolean isFinite3(double x, double y, double z) {
        return Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z);
    }

    /** 距离平方是否在半径内（NaN / ∞ / 负值一律不算）。 */
    public static boolean withinRadius(double distanceSq) {
        return Double.isFinite(distanceSq) && distanceSq >= 0.0D && distanceSq <= RADIUS_SQ;
    }

    /** 覆盖 {@code [center − RADIUS, center + RADIUS]} 的最小坐标轴对齐区块范围（向下取整，含负坐标）。 */
    public static int minChunk(double centerCoord) {
        return (int) Math.floor((centerCoord - RADIUS) / CHUNK_SIZE);
    }

    /** 覆盖 {@code [center − RADIUS, center + RADIUS]} 的最大区块坐标（向下取整，含负坐标）。 */
    public static int maxChunk(double centerCoord) {
        return (int) Math.floor((centerCoord + RADIUS) / CHUNK_SIZE);
    }

    /** 子世界 AABB 与半径球体的粗筛：AABB 上离球心最近的点距离是否 ≤ 半径。 */
    public static boolean boundsNearSphere(double minX, double minY, double minZ,
                                           double maxX, double maxY, double maxZ,
                                           double cx, double cy, double cz) {
        if (!isFinite3(cx, cy, cz)) {
            return false;
        }
        double dx = axisDistance(cx, minX, maxX);
        double dy = axisDistance(cy, minY, maxY);
        double dz = axisDistance(cz, minZ, maxZ);
        return withinRadius(dx * dx + dy * dy + dz * dz);
    }

    /** 一次笛声激活了 {@code activatedCount} 个感测体时是否授予「保持安静II」（严格大于 8）。 */
    public static boolean grantsKeepQuietIi(int activatedCount) {
        return activatedCount > KEEP_QUIET_II_MIN_EXCLUSIVE;
    }

    /**
     * 按 {@link RecipientMode} 从给定候选里挑人：候选距离平方向量里只取半径内的；
     * {@code NEAREST_WITHIN_RADIUS} 返回最近的单个下标，其余模式返回全部半径内下标（保持原顺序）。
     * 没有合格候选返回空数组。
     */
    public static int[] selectRecipients(RecipientMode mode, double[] distancesSq) {
        if (mode == null || distancesSq == null || distancesSq.length == 0) {
            return new int[0];
        }
        if (mode == RecipientMode.NEAREST_WITHIN_RADIUS) {
            int nearest = -1;
            double best = Double.MAX_VALUE;
            for (int i = 0; i < distancesSq.length; i++) {
                double d = distancesSq[i];
                if (withinRadius(d) && d < best) {
                    best = d;
                    nearest = i;
                }
            }
            return nearest < 0 ? new int[0] : new int[]{nearest};
        }
        int count = 0;
        int[] out = new int[distancesSq.length];
        for (int i = 0; i < distancesSq.length; i++) {
            if (withinRadius(distancesSq[i])) {
                out[count++] = i;
            }
        }
        int[] trimmed = new int[count];
        System.arraycopy(out, 0, trimmed, 0, count);
        return trimmed;
    }

    /** 未附着任何子世界的玩家（{@code attachedSubLevelId == null}）永远不算「同车」。 */
    public static boolean isAboard(@Nullable Object playerSubLevelId, @Nullable Object whistleSubLevelId) {
        return playerSubLevelId != null && playerSubLevelId.equals(whistleSubLevelId);
    }

    private static double axisDistance(double center, double min, double max) {
        if (center < min) {
            return min - center;
        }
        return center > max ? center - max : 0.0D;
    }

    private WhistleSculkRules() {
    }
}