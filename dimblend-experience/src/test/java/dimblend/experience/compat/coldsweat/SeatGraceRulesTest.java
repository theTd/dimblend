package dimblend.experience.compat.coldsweat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * 坐 Create 坐垫拿 Cold Sweat「恩典」的纯规则。
 *
 * <p>{@link SeatGraceRules} 只比 {@code boolean} / {@code int} / 一个注册名字符串，
 * 所以这里不需要 bootstrap，也不需要 Cold Sweat / Create 在 classpath 上。</p>
 */
class SeatGraceRulesTest {

    @Test
    void graceEffectIdIsColdSweatsRegistryName() {
        // 效果是按注册名在运行期查的（零硬依赖 Cold Sweat Java 类），名字写错就是整条静默空转。
        assertEquals("cold_sweat:grace", SeatGraceRules.GRACE_EFFECT_ID);
    }

    @Test
    void windowIsFourSecondsOnATwoThirdsRefreshCadence() {
        assertEquals(80, SeatGraceRules.GRACE_TICKS, "80 tick = 4 秒（用户已拍板）");
        assertEquals(60, SeatGraceRules.REFRESH_THRESHOLD_TICKS, "剩 3 秒时补一次，界面不会中途闪断");
        assertTrue(SeatGraceRules.REFRESH_THRESHOLD_TICKS < SeatGraceRules.GRACE_TICKS,
                "刷新阈值必须小于窗长，否则永远补不上");
    }

    @Test
    void missingGraceIsAlwaysWorthApplying() {
        assertTrue(SeatGraceRules.shouldRefresh(null), "身上没有恩典 → 立刻给");
    }

    @Test
    void nearlyExpiredGraceIsRefreshed() {
        for (int remaining : new int[] {0, 1, 20, 59, 60}) {
            assertTrue(SeatGraceRules.shouldRefresh(remaining), "剩 " + remaining + " tick 应该补");
        }
    }

    @Test
    void healthyGraceIsLeftAlone() {
        // 这一条守的是"绝不缩短玩家的登录恩典"：Cold Sweat 首次进服/复活给 5 分钟（6000 tick），
        // 只要现值超过阈值就一次都不写。
        for (int remaining : new int[] {61, 600, 1200, 5999, 6000, 12000}) {
            assertFalse(SeatGraceRules.shouldRefresh(remaining), "剩 " + remaining + " tick 不该覆盖");
        }
        assertFalse(SeatGraceRules.shouldRefresh(-1), "原版无限时长(-1)绝不可触发续期");
    }

    @Test
    void onlyLivingNonSpectatorsGetGrace() {
        assertTrue(SeatGraceRules.isEligible(true, false));
        assertFalse(SeatGraceRules.isEligible(false, false), "死亡玩家的尸体位置仍可能解析到座位上");
        assertFalse(SeatGraceRules.isEligible(true, true), "旁观者没有体温");
        assertFalse(SeatGraceRules.isEligible(false, true));
    }
}
