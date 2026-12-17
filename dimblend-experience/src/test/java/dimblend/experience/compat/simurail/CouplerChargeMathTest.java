package dimblend.experience.compat.simurail;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * E10/E11 扳手充能口径（用户两条口径的纯函数面）。
 *
 * <p>口径原文：
 * <ul>
 *   <li>「扳手右键改为使车勾 充能/取消充能」——切换语义在 {@code CouplerCharge#toggleCharge}，
 *       需要 BE，不在单测范围。</li>
 *   <li>「扳手充能的车勾在断钩 且 附近2格内没有其他sable的车钩后 会自动取消充能」——
 *       判定本体是 {@link CouplerChargeMath#shouldDecharge}，本类钉死它。</li>
 * </ul>
 *
 * <p>2026-11-25 追加：<b>取消「只在地面区域充能」</b>，改为「编组速度 &lt; 1 m/s 才能临时断钩」。
 */
class CouplerChargeMathTest {

    /** 半径就是用户说的「2格」，改动即违约。 */
    @Test
    void neighbourRadiusIsTheTwoBlocksTheUserAskedFor() {
        assertTrue(CouplerChargeMath.NEIGHBOUR_RADIUS == 2.0D,
                "口径是「附近2格」，半径改成别的值必须有用户新口径");
    }

    /** 三个条件同时成立才取消：已充能 + 已断钩 + 附近没有别的车钩。 */
    @Test
    void dechargesOnlyWhenChargedDetachedAndAlone() {
        assertTrue(CouplerChargeMath.shouldDecharge(true, false, false));
    }

    /** 未充能谈不上取消（幂等，不产生额外状态写入）。 */
    @Test
    void neverDechargesWhatIsNotCharged() {
        assertFalse(CouplerChargeMath.shouldDecharge(false, false, false));
        assertFalse(CouplerChargeMath.shouldDecharge(false, true, false));
        assertFalse(CouplerChargeMath.shouldDecharge(false, false, true));
        assertFalse(CouplerChargeMath.shouldDecharge(false, true, true));
    }

    /** 还挂着伙伴 = 未断钩，口径的第一个条件就不成立。 */
    @Test
    void keepsChargeWhileStillCoupled() {
        assertFalse(CouplerChargeMath.shouldDecharge(true, true, false));
        assertFalse(CouplerChargeMath.shouldDecharge(true, true, true));
    }

    /** 断钩了但附近还有别的车钩：充能保留（准备再挂），口径的第二个条件不成立。 */
    @Test
    void keepsChargeWhileAnotherCouplerIsNearby() {
        assertFalse(CouplerChargeMath.shouldDecharge(true, false, true));
    }

    /** 半径是闭区间：正好 2 格算「在内」，所以 2.0² 通过、再大一点不通过。 */
    @Test
    void radiusComparisonIsInclusiveAtTheBoundary() {
        assertTrue(CouplerChargeMath.isWithin(0.0D, 2.0D));
        assertTrue(CouplerChargeMath.isWithin(4.0D, 2.0D));
        assertTrue(CouplerChargeMath.isWithin(3.999999D, 2.0D));
        assertFalse(CouplerChargeMath.isWithin(4.000001D, 2.0D));
        assertFalse(CouplerChargeMath.isWithin(9.0D, 2.0D));
    }

    // ---- 2026-11-25：取消地面区域限制，改为 1 m/s 速度门槛 ----

    /** 口径是「< 1 m/s」：0.999 通过、1.0 与更快一律静默失败。 */
    @Test
    void uncouplingNeedsStrictlyLessThanOneMetrePerSecond() {
        assertTrue(CouplerChargeMath.allowsWrenchToggle(false, 0.0D), "未组装/静止的车钩速度按 0");
        assertTrue(CouplerChargeMath.allowsWrenchToggle(false, 0.5D));
        assertTrue(CouplerChargeMath.allowsWrenchToggle(false, 0.999999D));
        assertFalse(CouplerChargeMath.allowsWrenchToggle(false, 1.0D), "等于 1 m/s 已经不达阈值");
        assertFalse(CouplerChargeMath.allowsWrenchToggle(false, 3.2D));
    }

    /** 取消充能（回到已解锁的常态）不受速度限制：跑起来的编组也必须能解除充能。 */
    @Test
    void dechargingIgnoresSpeed() {
        assertTrue(CouplerChargeMath.allowsWrenchToggle(true, 0.0D));
        assertTrue(CouplerChargeMath.allowsWrenchToggle(true, 12.5D));
    }

    /** 阈值改动必须有用户新口径。 */
    @Test
    void speedGateIsTheOneMetrePerSecondTheUserAskedFor() {
        assertTrue(CouplerChargeMath.UNCOUPLE_MAX_SPEED == 1.0D);
    }

    // ---- 2026-12-17：奖励车厢 / 龙巢车厢所在连挂对免限速 ----

    /** 未充能 + 高速，但所在连挂对是奖励/龙巢车厢：免限速，允许断钩。 */
    @Test
    void exemptPairMayUncoupleAtAnySpeed() {
        assertTrue(CouplerChargeMath.allowsWrenchToggle(false, 0.999999D, true));
        assertTrue(CouplerChargeMath.allowsWrenchToggle(false, 1.0D, true));
        assertTrue(CouplerChargeMath.allowsWrenchToggle(false, 12.5D, true));
        assertTrue(CouplerChargeMath.allowsWrenchToggle(false, 300.0D, true));
    }

    /** 非豁免时仍按 1 m/s 开区间门槛；已充能取消照样忽略速度。 */
    @Test
    void nonExemptPairKeepsTheSpeedGate() {
        assertTrue(CouplerChargeMath.allowsWrenchToggle(false, 0.5D, false));
        assertFalse(CouplerChargeMath.allowsWrenchToggle(false, 1.0D, false));
        assertFalse(CouplerChargeMath.allowsWrenchToggle(false, 3.2D, false));
        assertTrue(CouplerChargeMath.allowsWrenchToggle(true, 12.5D, false));
    }

    /** 默认两参重载 = 不免限速（普通车钩口径不变）。 */
    @Test
    void twoArgOverloadDelegatesToNonExempt() {
        for (boolean charged : new boolean[] {true, false}) {
            for (double speed : new double[] {0.0D, 0.999D, 1.0D, 10.0D}) {
                assertEquals(CouplerChargeMath.allowsWrenchToggle(charged, speed, false),
                        CouplerChargeMath.allowsWrenchToggle(charged, speed));
            }
        }
    }

    /** 免限速口径：仅奖励/龙巢车厢本体车钩豁免，伙伴一侧是特殊车厢不豁免本车钩。 */
    @Test
    void onlyTheSpecialCarOwnCouplerIsExempt() {
        assertFalse(CouplerChargeMath.isSpeedLimitExempt(false, false));
        assertTrue(CouplerChargeMath.isSpeedLimitExempt(true, false));
        assertFalse(CouplerChargeMath.isSpeedLimitExempt(false, true));
        assertTrue(CouplerChargeMath.isSpeedLimitExempt(true, true));
    }

    /** NBT 键是同步/落盘契约，改名必须有新口径。 */
    @Test
    void exemptionTagKeyIsPinned() {
        assertEquals("DimBlendCouplerSpeedExempt", CouplerChargeMath.TAG_SPEED_LIMIT_EXEMPT);
        assertEquals("DimBlendWrenchCharged", CouplerChargeMath.TAG_WRENCH_CHARGED);
    }
}
