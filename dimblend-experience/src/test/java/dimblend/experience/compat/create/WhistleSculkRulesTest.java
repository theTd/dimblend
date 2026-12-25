package dimblend.experience.compat.create;

import dimblend.experience.compat.create.WhistleSculkRules.RecipientMode;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** B3：特殊模式汽笛激活幽匿感测体的纯规则。 */
class WhistleSculkRulesTest {

    @Test
    void policyConstantsStayAtTheDesignedValues() {
        assertEquals(128.0D, WhistleSculkRules.RADIUS);
        assertEquals(128.0D * 128.0D, WhistleSculkRules.RADIUS_SQ);
        // B3 决策（批次 1225）：普通地面（非 Sable）也激活，退回以蒸汽笛自身方块中心为球心
        assertFalse(WhistleSculkRules.SABLE_ONLY, "不限定只在 Sable 子世界（列车）上生效");
        assertTrue(WhistleSculkRules.INACTIVE_ONLY, "默认只激活收起的感测体");
        assertEquals(15, WhistleSculkRules.ACTIVATE_POWER);
        assertEquals(15, WhistleSculkRules.ACTIVATE_FREQUENCY);
        assertEquals(8, WhistleSculkRules.KEEP_QUIET_II_MIN_EXCLUSIVE);
        assertEquals(RecipientMode.ABOARD_PLAYERS, WhistleSculkRules.ATTRIBUTE_TO_ABOARD_PLAYER);
        assertEquals(RecipientMode.ABOARD_PLAYERS, WhistleSculkRules.KEEP_QUIET_II_RECIPIENTS);
    }

    @Test
    void radiusIsInclusiveAt128BlocksAndRejectsBadNumbers() {
        assertTrue(WhistleSculkRules.withinRadius(0.0D));
        assertTrue(WhistleSculkRules.withinRadius(128.0D * 128.0D), "边界 128 格算在范围内");
        assertFalse(WhistleSculkRules.withinRadius(128.0D * 128.0D + 0.001D));
        assertFalse(WhistleSculkRules.withinRadius(Double.NaN));
        assertFalse(WhistleSculkRules.withinRadius(Double.POSITIVE_INFINITY));
        assertFalse(WhistleSculkRules.withinRadius(-1.0D));
    }

    @Test
    void chunkRangeCoversTheWholePlusMinus128BoxIncludingNegativeCoordinates() {
        assertEquals(-8, WhistleSculkRules.minChunk(0.0D));
        assertEquals(8, WhistleSculkRules.maxChunk(0.0D));
        // 负坐标：区间 [-128.1, 127.9] 至少覆盖区块 -8..7，向下取整不丢块
        assertEquals(-9, WhistleSculkRules.minChunk(-0.1D));
        assertEquals(7, WhistleSculkRules.maxChunk(-0.1D));
        // 任意符号的远端坐标都必须覆盖真正落在 128 格内的方块所在区块
        for (double center : new double[]{-20000.0D, -1.0D, 0.0D, 0.4D, 0.5D, 15.6D, 512.0D, 19999.7D}) {
            int minBlock = (int) Math.ceil(center - WhistleSculkRules.RADIUS - 0.5D);
            int maxBlock = (int) Math.floor(center + WhistleSculkRules.RADIUS - 0.5D);
            assertTrue(WhistleSculkRules.minChunk(center) <= Math.floorDiv(minBlock, 16),
                    "min chunk must cover block " + minBlock + " for center " + center);
            assertTrue(WhistleSculkRules.maxChunk(center) >= Math.floorDiv(maxBlock, 16),
                    "max chunk must cover block " + maxBlock + " for center " + center);
        }
    }

    @Test
    void negativeChunkMathUsesFloorRatherThanTruncation() {
        // Java 的 (int) 截断会把 -127/16 变成 -7；minChunk 必须得 -8 才覆盖得到负坐标区块
        assertEquals(-8, WhistleSculkRules.minChunk(0.0D));
        assertEquals(-2, WhistleSculkRules.minChunk(96.0D));
        assertEquals(14, WhistleSculkRules.maxChunk(96.0D));
    }

    @Test
    void boundsNearSphereUsesClosestPointDistance() {
        // 球心在盒子里：最近点距离 0
        assertTrue(WhistleSculkRules.boundsNearSphere(-1, -1, -1, 1, 1, 1, 0, 0, 0));
        // 盒子最近点在 (128,0,0)：恰好 128 格
        assertTrue(WhistleSculkRules.boundsNearSphere(128, -1, -1, 130, 1, 1, 0, 0, 0));
        // 盒子最近点在 (129,0,0)：超出
        assertFalse(WhistleSculkRules.boundsNearSphere(129, -1, -1, 130, 1, 1, 0, 0, 0));
        // 斜角 90² + 90² + 0 = 16200 > 16384? 不，16200 <= 16384 → 在范围内；再加 y 就超
        assertTrue(WhistleSculkRules.boundsNearSphere(90, 90, -1, 100, 100, 1, 0, 0, 0));
        assertFalse(WhistleSculkRules.boundsNearSphere(90, 90, 90, 100, 100, 100, 0, 0, 0));
        // 非有限球心一律不通过
        assertFalse(WhistleSculkRules.boundsNearSphere(-1, -1, -1, 1, 1, 1, Double.NaN, 0, 0));
        assertFalse(WhistleSculkRules.isFinite3(Double.POSITIVE_INFINITY, 0, 0));
        assertTrue(WhistleSculkRules.isFinite3(0.5D, -0.5D, 0.0D));
    }

    @Test
    void neighborhoodLoadedIsTrueOnlyWhenAllNineChunksOfThe3x3AreLoaded() {
        // 整片 3×3 全部已加载 -> true
        assertTrue(WhistleSculkRules.neighborhoodLoaded(12, -7, (cx, cz) -> true));
        // 只加载了中心 3×3 以外全是未加载：查询必须恰好覆盖 9 个块且全部命中
        assertTrue(WhistleSculkRules.neighborhoodLoaded(12, -7,
                (cx, cz) -> cx >= 11 && cx <= 13 && cz >= -8 && cz <= -6));

        // 中心或任意一个邻居（4 个边邻 + 4 个角邻）缺失 -> false
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                int missingX = 12 + dx;
                int missingZ = -7 + dz;
                String label = "missing offset (" + dx + "," + dz + ")";
                assertFalse(WhistleSculkRules.neighborhoodLoaded(12, -7,
                        (cx, cz) -> !(cx == missingX && cz == missingZ)), label);
                // 反过来：只有这一块加载也不够
                assertFalse(WhistleSculkRules.neighborhoodLoaded(12, -7,
                        (cx, cz) -> cx == missingX && cz == missingZ), label + " only loaded");
            }
        }
        // 空回调按未加载处理
        assertFalse(WhistleSculkRules.neighborhoodLoaded(0, 0, null));
    }

    @Test
    void keepQuietIiNeedsStrictlyMoreThanEightActivatedSensors() {
        assertFalse(WhistleSculkRules.grantsKeepQuietIi(0));
        assertFalse(WhistleSculkRules.grantsKeepQuietIi(8), "正好 8 个不授予");
        assertTrue(WhistleSculkRules.grantsKeepQuietIi(9), "严格大于 8 才授予");
        assertTrue(WhistleSculkRules.grantsKeepQuietIi(40));
        assertFalse(WhistleSculkRules.grantsKeepQuietIi(-1));
    }

    @Test
    void selectRecipientsFiltersByRadiusAndNearestModePicksOne() {
        double[] distances = {30000.0D, 100.0D, 16384.0D, 50.0D, -1.0D, Double.NaN};
        assertArrayEquals(new int[]{1, 2, 3},
                WhistleSculkRules.selectRecipients(RecipientMode.WITHIN_RADIUS, distances));
        assertArrayEquals(new int[]{3},
                WhistleSculkRules.selectRecipients(RecipientMode.NEAREST_WITHIN_RADIUS, distances));
        assertArrayEquals(new int[0],
                WhistleSculkRules.selectRecipients(RecipientMode.WITHIN_RADIUS, new double[]{20000.0D, Double.NaN}));
        assertArrayEquals(new int[0],
                WhistleSculkRules.selectRecipients(RecipientMode.NEAREST_WITHIN_RADIUS, new double[0]));
        assertArrayEquals(new int[0], WhistleSculkRules.selectRecipients(null, distances));
        assertArrayEquals(new int[0], WhistleSculkRules.selectRecipients(RecipientMode.WITHIN_RADIUS, null));
    }

    @Test
    void aboardRequiresMatchingNonNullSubLevelIds() {
        UUID train = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        assertTrue(WhistleSculkRules.isAboard(train, train));
        assertFalse(WhistleSculkRules.isAboard(other, train));
        assertFalse(WhistleSculkRules.isAboard(null, train), "没上车（跟踪子世界为 null）不算同车");
        assertFalse(WhistleSculkRules.isAboard(train, null));
        assertFalse(WhistleSculkRules.isAboard(null, null));
    }
}