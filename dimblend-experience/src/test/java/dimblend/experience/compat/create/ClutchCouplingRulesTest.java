package dimblend.experience.compat.create;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.experience.compat.create.ClutchCouplingRules.MatchMode;
import org.junit.jupiter.api.Test;

/** 离合器转速匹配耦合规则（2026-12-28）。 */
class ClutchCouplingRulesTest {

    @Test
    void strictModeAllowsBothStoppedOrSameDirection() {
        var mode = MatchMode.STRICT_ZERO_OR_SAME_DIR;
        assertTrue(ClutchCouplingRules.canCouple(0F, 0F, mode));
        assertTrue(ClutchCouplingRules.canCouple(32F, 16F, mode));
        assertTrue(ClutchCouplingRules.canCouple(-32F, -16F, mode));
        // 一端静止、另一端转动：不允许
        assertFalse(ClutchCouplingRules.canCouple(0F, 32F, mode));
        assertFalse(ClutchCouplingRules.canCouple(32F, 0F, mode));
        // 反向：不允许
        assertFalse(ClutchCouplingRules.canCouple(32F, -32F, mode));
        // 零漂移以内视为静止
        assertTrue(ClutchCouplingRules.canCouple(5e-5F, -5e-5F, mode));
        assertFalse(ClutchCouplingRules.canCouple(5e-5F, 32F, mode));
    }

    @Test
    void activeModeIsLockedToExactSignedSpeedMatch() {
        assertEquals(MatchMode.EXACT_SPEED_MATCH, ClutchCouplingRules.ACTIVE_MATCH_MODE);
        assertTrue(ClutchCouplingRules.canCouple(0F, 0F));
        assertTrue(ClutchCouplingRules.canCouple(32F, 32F));
        assertTrue(ClutchCouplingRules.canCouple(-64F, -64F));
        assertFalse(ClutchCouplingRules.canCouple(0F, 32F));
        assertFalse(ClutchCouplingRules.canCouple(32F, -32F));
        assertFalse(ClutchCouplingRules.canCouple(32F, 64F));
    }

    @Test
    void exactModeRequiresIdenticalSignedSpeedAndDirection() {
        var mode = MatchMode.EXACT_SPEED_MATCH;
        assertTrue(ClutchCouplingRules.canCouple(0F, 0F, mode));
        assertTrue(ClutchCouplingRules.canCouple(32F, 32F, mode));
        assertTrue(ClutchCouplingRules.canCouple(-64F, -64F, mode));
        assertFalse(ClutchCouplingRules.canCouple(0F, 32F, mode));
        assertFalse(ClutchCouplingRules.canCouple(32F, 0F, mode));
        assertFalse(ClutchCouplingRules.canCouple(32F, -32F, mode));
        assertFalse(ClutchCouplingRules.canCouple(32F, 64F, mode));
        assertFalse(ClutchCouplingRules.canCouple(32F, 16F, mode));
        assertTrue(ClutchCouplingRules.canCouple(32F, 32.00005F, mode), "within 1e-4 tolerance");
        assertFalse(ClutchCouplingRules.canCouple(32F, 32.0002F, mode), "beyond 1e-4 tolerance");
    }

    @Test
    void allowOneIdleModeAcceptsAnyIdleSideOrSameSpeed() {
        var mode = MatchMode.ALLOW_ONE_IDLE;
        assertTrue(ClutchCouplingRules.canCouple(0F, 32F, mode));
        assertTrue(ClutchCouplingRules.canCouple(-16F, 0F, mode));
        assertTrue(ClutchCouplingRules.canCouple(32F, 32F, mode));
        assertFalse(ClutchCouplingRules.canCouple(32F, 16F, mode));
        assertFalse(ClutchCouplingRules.canCouple(32F, -32F, mode));
    }

    @Test
    void sideSpeedAndIdleTreatDisconnectedNeighborAsZero() {
        assertTrue(ClutchCouplingRules.isIdle(ClutchCouplingRules.sideSpeed(null)));
        assertTrue(ClutchCouplingRules.isIdle(0F));
        assertFalse(ClutchCouplingRules.isIdle(16F));
        assertTrue(ClutchCouplingRules.canCouple(0F, ClutchCouplingRules.sideSpeed(null)));
    }

    @Test
    void couplingAttemptPolarityMatchesClutchType() {
        // 普通离合器：未充能 = 尝试耦合
        assertTrue(ClutchCouplingRules.isCouplingAttempt(false, false));
        assertFalse(ClutchCouplingRules.isCouplingAttempt(true, false));
        // 反向离合器：充能 = 尝试耦合
        assertTrue(ClutchCouplingRules.isCouplingAttempt(true, true));
        assertFalse(ClutchCouplingRules.isCouplingAttempt(false, true));
    }

    @Test
    void attemptStartAndEndTransitionsForBothClutchTypes() {
        // 普通：充能 → 撤信号 是开始；撤信号 → 充能 是结束
        assertTrue(ClutchCouplingRules.isCouplingAttemptStart(true, false, false));
        assertFalse(ClutchCouplingRules.isCouplingAttemptStart(false, false, false));
        assertTrue(ClutchCouplingRules.isCouplingAttemptEnd(false, true, false));
        assertFalse(ClutchCouplingRules.isCouplingAttemptEnd(true, true, false));
        // 反向：撤信号 → 充能 是开始；充能 → 撤信号 是结束
        assertTrue(ClutchCouplingRules.isCouplingAttemptStart(false, true, true));
        assertTrue(ClutchCouplingRules.isCouplingAttemptEnd(true, false, true));
        assertFalse(ClutchCouplingRules.isCouplingAttemptStart(true, true, true));
    }

    @Test
    void effectiveFaceSpeedAppliesAxisModifierForGearboxAndSplitShaft() {
        // B5 回归：直连轴 +1、齿轮箱反向输出端 -1、断开的相邻离合器/分轴 0
        assertEquals(32.0F, ClutchCouplingRules.effectiveFaceSpeed(32.0F, 1.0F), 1.0E-6F);
        assertEquals(-32.0F, ClutchCouplingRules.effectiveFaceSpeed(32.0F, -1.0F), 1.0E-6F);
        assertEquals(0.0F, ClutchCouplingRules.effectiveFaceSpeed(32.0F, 0.0F), 1.0E-6F);
        assertEquals(0.0F, ClutchCouplingRules.effectiveFaceSpeed(Float.NaN, 1.0F), 1.0E-6F);
        // 反向齿轮箱输出端 (-32) 与 +32 不可耦合，与 -32 可耦合
        float reversedGearboxFace = ClutchCouplingRules.effectiveFaceSpeed(32.0F, -1.0F);
        assertFalse(ClutchCouplingRules.canCouple(reversedGearboxFace, 32.0F));
        assertTrue(ClutchCouplingRules.canCouple(reversedGearboxFace, -32.0F));
        // 断开的分轴端面 (0) 与另一端静止 (0) 可耦合，与 32 不可耦合
        float disengagedSplitFace = ClutchCouplingRules.effectiveFaceSpeed(32.0F, 0.0F);
        assertTrue(ClutchCouplingRules.canCouple(disengagedSplitFace, 0.0F));
        assertFalse(ClutchCouplingRules.canCouple(disengagedSplitFace, 32.0F));
    }

    @Test
    void aetherRewardWagonExemptionAllowsCouplingAtAnySpeedMismatch() {
        // 批次 1230：仅天域奖励车厢（exempt = true）豁免转速匹配，256 RPM 创造马达 ↔ 0 RPM 转向架可随时耦合
        assertTrue(ClutchCouplingRules.canCouple(256.0F, 0.0F, true));
        assertTrue(ClutchCouplingRules.canCouple(0.0F, 256.0F, true));
        assertTrue(ClutchCouplingRules.canCouple(-256.0F, 64.0F, MatchMode.EXACT_SPEED_MATCH, true));
        assertTrue(ClutchCouplingRules.canCouple(-256.0F, 64.0F, MatchMode.STRICT_ZERO_OR_SAME_DIR, true));
        // 非豁免车厢仍严格按转速匹配判定
        assertFalse(ClutchCouplingRules.canCouple(256.0F, 0.0F, false));
        assertFalse(ClutchCouplingRules.canCouple(-256.0F, 64.0F, MatchMode.EXACT_SPEED_MATCH, false));
    }
}