package dimblend.experience.compat.cca;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** 交流发电机物理转向架再生制动规则（2026-12-28，Item 8）。 */
class AlternatorRegenRulesTest {

    @AfterEach
    void restoreDefaults() {
        AlternatorRegenRules.drainMode = AlternatorRegenRules.DrainMode.HOLD_ABOVE_2MS_DRAIN_BELOW;
        AlternatorRegenRules.powerMode = AlternatorRegenRules.PowerMode.NATIVE_RPM_256_MAX;
    }

    @Test
    void defaultsFollowDecisionQ4AndQ5() {
        assertEquals(AlternatorRegenRules.DrainMode.HOLD_ABOVE_2MS_DRAIN_BELOW, AlternatorRegenRules.drainMode);
        assertEquals(AlternatorRegenRules.PowerMode.NATIVE_RPM_256_MAX, AlternatorRegenRules.powerMode);
        assertEquals(256.0F, AlternatorRegenRules.MAX_RPM);
        assertEquals(128.0F, AlternatorRegenRules.GENTLE_MAX_RPM);
        assertEquals(1500.0D, AlternatorRegenRules.BURST_FE_PER_TICK_CAP, 1.0E-9);
    }

    @Test
    void regenRpmFollowsFormulaAndCapsAt256() {
        // 10 * 4.0 * (0.5 + 1.5 * 0.5) = 50
        assertEquals(50.0F, AlternatorRegenRules.regenRpm(10.0D, 0.5D, 0.0D), 1.0E-4F);
        // 满制动 100 m/s 远超上限，钳到 256
        assertEquals(256.0F, AlternatorRegenRules.regenRpm(100.0D, 1.0D, 0.0D), 1.0E-4F);
        // GENTLE_AUX_128_MAX 钳到 128
        assertEquals(128.0F, AlternatorRegenRules.regenRpm(100.0D, 1.0D, 0.0D,
                AlternatorRegenRules.PowerMode.GENTLE_AUX_128_MAX), 1.0E-4F);
        // HIGH_BURST 视觉转速仍 <= 256
        assertEquals(256.0F, AlternatorRegenRules.regenRpm(50.0D, 1.0D, 0.0D,
                AlternatorRegenRules.PowerMode.HIGH_BURST_MASS_SCALED), 1.0E-3F);
    }

    @Test
    void regenRpmSmoothlyDecaysBelowTwoMetersPerSecond() {
        // 1.0 m/s: raw = 1 * 4 * (0.5 + 1.5) = 8，低于 2 m/s 再乘 1/2 = 4
        assertEquals(4.0F, AlternatorRegenRules.regenRpm(1.0D, 1.0D, 0.0D), 1.0E-4F);
        // 0.05 m/s 恰好等于下限：按严格大于判定归零
        assertEquals(0.0F, AlternatorRegenRules.regenRpm(0.05D, 1.0D, 0.0D), 1.0E-6F);
        // 略高于下限：raw = 0.06*4*2 = 0.48，再乘 0.06/2 = 0.0144
        assertEquals(0.0144F, AlternatorRegenRules.regenRpm(0.06D, 1.0D, 0.0D), 1.0E-4F);
        // 低于 0.05 m/s 直接归零
        assertEquals(0.0F, AlternatorRegenRules.regenRpm(0.04D, 1.0D, 0.0D), 1.0E-6F);
        assertEquals(0.0F, AlternatorRegenRules.regenRpm(0.0D, 1.0D, 0.0D), 0.0F);
    }

    @Test
    void brakingRequiresBrakeStrengthAndActualDeceleration() {
        // B8 回归：满制动但匀速或加速不得产电，必须真实减速
        assertFalse(AlternatorRegenRules.isBraking(10.0D, 10.0D, 0.0D, false));
        assertFalse(AlternatorRegenRules.isBraking(10.0D, 0.04D, 1.0D, true));
        assertFalse(AlternatorRegenRules.isBraking(10.0D, 10.0D, 1.0D, true), "满制动匀速不得产电");
        assertFalse(AlternatorRegenRules.isBraking(10.0D, 10.5D, 1.0D, true), "满制动加速不得产电");
        assertTrue(AlternatorRegenRules.isBraking(20.0D, 19.0D, 1.0D, true), "20->19 m/s 制动产电");
        assertTrue(AlternatorRegenRules.isBraking(10.0D, 9.5D, 0.5D, false));
        assertTrue(AlternatorRegenRules.isBraking(1.5D, 1.4D, 1.0D, true), "1.5->1.4 m/s 低速制动");
        assertTrue(AlternatorRegenRules.isBraking(10.0D, 9.998D, 0.5D, false), "微幅减速 (>=0.001 m/s/tick) 计入制动");
        assertFalse(AlternatorRegenRules.isBraking(10.0D, 9.9995D, 0.5D, false), "低于 0.001 浮点抖动不计入制动");
        assertFalse(AlternatorRegenRules.isBraking(10.0D, 10.2D, 0.5D, false));
    }

    @Test
    void burstOutputIsCappedAt1500FePerTick() {
        assertEquals(0, AlternatorRegenRules.burstFePerTick(5.0D, 0.0D, 0.2D));
        assertEquals(0, AlternatorRegenRules.burstFePerTick(0.01D, 1000.0D, 0.2D));
        // 200 kg * 0.4 m/s2 * 0.25 = 20 FE/t
        assertEquals(20, AlternatorRegenRules.burstFePerTick(5.0D, 200.0D, 0.4D));
        // 极端质量×减速度钳到 1500 FE/t (30,000 FE/s)
        assertEquals(1500, AlternatorRegenRules.burstFePerTick(5.0D, 100000.0D, 5.0D));
    }

    @Test
    void idleDrainModeFollowsBogeySpeedAndMountState() {
        // 未贴装：任何模式都不豁免
        for (AlternatorRegenRules.DrainMode mode : AlternatorRegenRules.DrainMode.values()) {
            assertFalse(AlternatorRegenRules.shouldSkipIdleDrain(mode, false, 10.0D, true));
        }
        // HOLD_ABOVE_2MS_DRAIN_BELOW：>= 2 m/s 豁免，< 2 m/s 照旧漏电
        assertTrue(AlternatorRegenRules.shouldSkipIdleDrain(
                AlternatorRegenRules.DrainMode.HOLD_ABOVE_2MS_DRAIN_BELOW, true, 2.0D, false));
        assertFalse(AlternatorRegenRules.shouldSkipIdleDrain(
                AlternatorRegenRules.DrainMode.HOLD_ABOVE_2MS_DRAIN_BELOW, true, 1.99D, false));
        // NO_DRAIN_ONLY_GEN_DECAY：贴装即豁免
        assertTrue(AlternatorRegenRules.shouldSkipIdleDrain(
                AlternatorRegenRules.DrainMode.NO_DRAIN_ONLY_GEN_DECAY, true, 0.0D, false));
        // ALWAYS_IDLE_DRAIN_ON_COAST：未再生时漏电、再生时跳过
        assertFalse(AlternatorRegenRules.shouldSkipIdleDrain(
                AlternatorRegenRules.DrainMode.ALWAYS_IDLE_DRAIN_ON_COAST, true, 20.0D, false));
        assertTrue(AlternatorRegenRules.shouldSkipIdleDrain(
                AlternatorRegenRules.DrainMode.ALWAYS_IDLE_DRAIN_ON_COAST, true, 20.0D, true));
        // B8 回归：HOLD_ABOVE_2MS_DRAIN_BELOW 在 < 2 m/s 即使仍在低速制动（regenActive=true）也必须执行 250 FE/t 衰减
        assertFalse(AlternatorRegenRules.shouldDrainWhenBogeyMounted(
                AlternatorRegenRules.DrainMode.HOLD_ABOVE_2MS_DRAIN_BELOW, 3.0D, false), "3 m/s 滑行不漏电");
        assertFalse(AlternatorRegenRules.shouldDrainWhenBogeyMounted(
                AlternatorRegenRules.DrainMode.HOLD_ABOVE_2MS_DRAIN_BELOW, 2.0D, false), "2 m/s 边界不漏电");
        assertTrue(AlternatorRegenRules.shouldDrainWhenBogeyMounted(
                AlternatorRegenRules.DrainMode.HOLD_ABOVE_2MS_DRAIN_BELOW, 1.4D, true), "1.5->1.4 m/s 低速制动仍须衰减");
        assertTrue(AlternatorRegenRules.shouldDrainWhenBogeyMounted(
                AlternatorRegenRules.DrainMode.HOLD_ABOVE_2MS_DRAIN_BELOW, 0.0D, false), "停车衰减");
        assertFalse(AlternatorRegenRules.shouldDrainWhenBogeyMounted(
                AlternatorRegenRules.DrainMode.NO_DRAIN_ONLY_GEN_DECAY, 0.0D, false));
        assertTrue(AlternatorRegenRules.shouldDrainWhenBogeyMounted(
                AlternatorRegenRules.DrainMode.ALWAYS_IDLE_DRAIN_ON_COAST, 10.0D, false));
        assertFalse(AlternatorRegenRules.shouldDrainWhenBogeyMounted(
                AlternatorRegenRules.DrainMode.ALWAYS_IDLE_DRAIN_ON_COAST, 10.0D, true));
        // 缺省 mode 按默认策略
        assertTrue(AlternatorRegenRules.shouldSkipIdleDrain(null, true, 5.0D, true));
        assertFalse(AlternatorRegenRules.shouldSkipIdleDrain(null, true, 0.5D, false));
    }

    @Test
    void residualSpeedClearedOnlyWhenLeavingBogeyWithoutExternalSource() {
        // R2-2 回归：高转速再生中移除转向架（wasControlled=true, nowMounted=false, hasSource=false）必须清零残留转速
        assertTrue(AlternatorRegenRules.shouldClearResidualSpeed(true, false, false));
        // 若已接入真实外部动力轴（hasSource=true）则不得覆盖真实动力
        assertFalse(AlternatorRegenRules.shouldClearResidualSpeed(true, false, true));
        // 仍在转向架上或原本并非再生接管时均不触发清理
        assertFalse(AlternatorRegenRules.shouldClearResidualSpeed(true, true, false));
        assertFalse(AlternatorRegenRules.shouldClearResidualSpeed(false, false, false));
        assertFalse(AlternatorRegenRules.shouldClearResidualSpeed(false, false, true));
    }
}