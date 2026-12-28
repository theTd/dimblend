package dimblend.experience.compat.propulsion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.experience.compat.propulsion.FuelCellRules.BurnStep;
import dimblend.experience.compat.propulsion.FuelCellRules.EnergyStep;
import dimblend.experience.compat.propulsion.FuelCellRules.FaceMode;
import dimblend.experience.compat.propulsion.FuelCellRules.FormulaMode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** 燃料电池公式（2026-12-28，Item 7）。 */
class FuelCellRulesTest {

    @AfterEach
    void restoreDefaults() {
        FuelCellRules.formulaMode = FormulaMode.FULL_STRESS_X10;
        FuelCellRules.faceMode = FaceMode.KEEP_BASE_FACES;
    }

    @Test
    void defaultModeIsFullStressX10AndKeepBaseFaces() {
        assertEquals(FormulaMode.FULL_STRESS_X10, FuelCellRules.formulaMode);
        assertEquals(FaceMode.KEEP_BASE_FACES, FuelCellRules.faceMode);
        assertEquals(0.5D, FuelCellRules.BALANCE_MULTIPLIER, 1.0e-9);
        assertEquals(64.0D, FuelCellRules.stressPerRpm(16384.0D), 1.0e-9);
        assertEquals(1000, FuelCellRules.TANK_CAPACITY_MB);
        assertEquals(1_000_000, FuelCellRules.ENERGY_CAPACITY_FE);
        assertEquals(0.5D, FuelCellRules.CONSUMPTION_MB_PER_TICK, 1.0e-9);
        assertEquals(10.0D, FuelCellRules.CONSUMPTION_MB_PER_SECOND, 1.0e-9);
    }

    @Test
    void defaultConfigMatchesTheApprovedFuelTable() {
        // CDG 组合式 strength / speed（diesel 8192/128, biodiesel 6144/96, ethanol 3072/48, plantoil 2560/40）
        assertEquals(14400.0D, fePerSec(8192.0F, 128.0F), 1.0e-9, "diesel 14,400 FE/s (x0.50)");
        assertEquals(10800.0D, fePerSec(6144.0F, 96.0F), 1.0e-9, "biodiesel/gasoline 10,800 FE/s (x0.50)");
        assertEquals(5400.0D, fePerSec(3072.0F, 48.0F), 1.0e-9, "ethanol 5,400 FE/s (x0.50)");
        assertEquals(4500.0D, fePerSec(2560.0F, 40.0F), 1.0e-9, "plantoil 4,500 FE/s (x0.50)");
        assertEquals(720.0D, FuelCellRules.fePerTick(14400.0D), 1.0e-9);
        assertEquals(540.0D, FuelCellRules.fePerTick(10800.0D), 1.0e-9);
        assertEquals(270.0D, FuelCellRules.fePerTick(5400.0D), 1.0e-9);
        assertEquals(225.0D, FuelCellRules.fePerTick(4500.0D), 1.0e-9);
    }

    @Test
    void formulaModeChangesFollowTheDocumentedVariants() {
        double full = FuelCellRules.fePerSec(480.0D, 16384.0D, 0.75D, 0.8D, 8192.0F, 128.0F,
                FormulaMode.FULL_STRESS_X10);
        double turbo = FuelCellRules.fePerSec(480.0D, 16384.0D, 0.75D, 0.8D, 8192.0F, 128.0F,
                FormulaMode.WITH_TURBO_X10);
        assertEquals(full * 1.5D, turbo, 1.0e-6, "turbo scales strength by 1.5");
        double direct = FuelCellRules.fePerSec(480.0D, 16384.0D, 0.75D, 0.8D, 8192.0F, 64.0F,
                FormulaMode.DIRECT_RPM_CAP_X10);
        assertEquals(7200.0D, direct, 1.0e-9,
                "DIRECT_RPM_CAP caps effective rpm at modularSpeed (64), then x0.50");
        double noX10 = FuelCellRules.fePerSec(480.0D, 16384.0D, 0.75D, 0.8D, 8192.0F, 128.0F,
                FormulaMode.NO_X10_POWER);
        assertEquals(full / 10.0D, noX10, 1.0e-9, "NO_X10_POWER drops the x10 burn multiplier");
        assertEquals(1.0D, FuelCellRules.burnMultiplier(FormulaMode.NO_X10_POWER), 1.0e-9);
    }

    @Test
    void liveInputsAndExtraLossAreRespected() {
        double base = fePerSec(8192.0F, 128.0F);
        double doubledFe = FuelCellRules.fePerSec(960.0D, 16384.0D, 0.75D, 0.8D, 8192.0F, 128.0F,
                FormulaMode.FULL_STRESS_X10);
        assertEquals(base * 2.0D, doubledFe, 1.0e-9, "feAtMaxRpm comes from live CCA config");
        double maxStress64k = FuelCellRules.fePerSec(480.0D, 65536.0D, 0.75D, 0.8D, 8192.0F, 128.0F,
                FormulaMode.FULL_STRESS_X10);
        assertEquals(base / 4.0D, maxStress64k, 1.0e-9, "maxStress comes from live CCA config (4x stress -> 1/4 rpm)");
        double lowerLoss = FuelCellRules.fePerSec(480.0D, 16384.0D, 0.75D, 0.2D, 8192.0F, 128.0F,
                FormulaMode.FULL_STRESS_X10);
        assertEquals(base / 4.0D, lowerLoss, 1.0e-9, "extraLoss multiplies the result");
        assertEquals(0.0D, fePerSec(0.0F, 128.0F), 1.0e-9, "no strength -> no output");
        assertEquals(0.0D, fePerSec(8192.0F, 0.0F), 1.0e-9, "no speed -> no output");
    }

    @Test
    void energyStepClampsAtOneMillionAndKeepsFractionalRemainder() {
        EnergyStep step = FuelCellRules.stepEnergy(999_500, 0.0D, 720.0D);
        assertEquals(1_000_000, step.stored(), "clamped to 1,000,000 FE");
        assertEquals(0.0D, step.remainder(), 1.0e-9, "overflow is discarded");
        EnergyStep fractional = FuelCellRules.stepEnergy(0, 0.4D, 0.8D);
        assertEquals(1, fractional.stored(), "0.4 + 0.8 = 1.2 -> 1 FE");
        assertEquals(0.2D, fractional.remainder(), 1.0e-9, "0.2 FE carried over");
        EnergyStep full = FuelCellRules.stepEnergy(1_000_000, 0.0D, 720.0D);
        assertEquals(1_000_000, full.stored(), "full buffer still burns (overflow discarded)");
    }

    @Test
    void tankHelpersAndBurnGate() {
        assertTrue(FuelCellRules.isBurning(1, true));
        assertFalse(FuelCellRules.isBurning(0, true));
        assertFalse(FuelCellRules.isBurning(500, false));
        assertEquals(1000, FuelCellRules.clampTankAmount(8000), "legacy 8000 mB clamped to 1000");
        assertEquals(250, FuelCellRules.clampTankAmount(250));
        assertEquals(0, FuelCellRules.clampTankAmount(-5));
        assertEquals("createpropulsion:coral", FuelCellRules.REJECTED_CORAL_FLUID_ID);
    }

    @Test
    void payUpFrontBurnPreventsDrainExploitAndMatchesExact20TickYield() {
        // R2-1 回归 1：100 轮「泵入 1 mB → 跑 1 tick → 尝试抽回剩余油 → 空罐跑 1 tick」，
        // 预扣制在 tick 1 立即实扣 1 mB，泵回量为 0，不存在“净耗油 0 却产电”漏洞；
        // 且每次净耗 1 mB 精准换取 2 tick × 720 FE = 1440 FE（绝不免费多发）。
        double dieselFePerSec = fePerSec(8192.0F, 128.0F);
        int creditTicks = 0;
        double creditRate = 0.0D;
        int stored = 0;
        double rem = 0.0D;
        int totalNetMbDrained = 0;
        for (int round = 0; round < 100; round++) {
            int tank = 1; // 泵入 1 mB
            BurnStep t1 = FuelCellRules.stepBurn(creditTicks, creditRate, stored, rem, tank, true, dieselFePerSec);
            tank -= t1.mbDrained();
            totalNetMbDrained += t1.mbDrained();
            assertEquals(0, tank, "第 1 tick 必须先实扣 1 mB，外部抽不回原柴油");
            assertEquals(1, t1.creditTicks(), "1 mB 换 2 tick 额度，首 tick 消费 1 剩 1");
            // 尝试抽回全部剩余油（为 0）后再跑第 2 tick 消费剩余 1 tick 额度
            BurnStep t2 = FuelCellRules.stepBurn(t1.creditTicks(), t1.creditFePerTick(),
                    t1.energyStored(), t1.energyRemainder(), 0, false, 0.0D);
            assertEquals(0, t2.mbDrained());
            assertEquals(0, t2.creditTicks());
            assertTrue(t2.burned());
            // 再空罐跑第 3 tick：无额度无油，零产电
            BurnStep t3 = FuelCellRules.stepBurn(t2.creditTicks(), t2.creditFePerTick(),
                    t2.energyStored(), t2.energyRemainder(), 0, false, 0.0D);
            assertFalse(t3.burned());
            assertEquals(t2.energyStored(), t3.energyStored());
            creditTicks = t3.creditTicks();
            creditRate = t3.creditFePerTick();
            stored = t3.energyStored();
            rem = t3.energyRemainder();
        }
        assertEquals(100, totalNetMbDrained, "100 轮实耗 100 mB");
        assertEquals(144_000, stored, "100 mB 精确产出 144,000 FE（每 mB = 1440 FE）");

        // R2-1 回归 2：空罐无额度时 100 次 tick 净耗油 0 → 净产电恒为 0
        BurnStep dry = FuelCellRules.stepBurn(0, 0.0D, 0, 0.0D, 0, false, dieselFePerSec);
        assertFalse(dry.burned());
        assertEquals(0, dry.energyStored());
        assertEquals(0, dry.mbDrained());

        // R2-1 回归 3：正常连续运行 20 tick 精确消耗 10 mB 柴油产出 14,400 FE
        int contTank = 1000;
        int contCredit = 0;
        double contRate = 0.0D;
        int contEnergy = 0;
        double contRem = 0.0D;
        for (int tick = 0; tick < 20; tick++) {
            BurnStep step = FuelCellRules.stepBurn(contCredit, contRate, contEnergy, contRem,
                    contTank, contTank > 0, dieselFePerSec);
            contTank -= step.mbDrained();
            contCredit = step.creditTicks();
            contRate = step.creditFePerTick();
            contEnergy = step.energyStored();
            contRem = step.energyRemainder();
            assertTrue(step.burned());
        }
        assertEquals(990, contTank, "20 tick 精准消耗 10 mB");
        assertEquals(14_400, contEnergy, "20 tick 精准产出 14,400 FE");
        assertEquals(0, contCredit, "20 tick 末恰好用完第 10 mB 的 2 tick 额度");
    }

    private static double fePerSec(float strength, float speed) {
        return FuelCellRules.fePerSec(FuelCellRules.DEFAULT_FE_AT_MAX_RPM, FuelCellRules.DEFAULT_MAX_STRESS,
                FuelCellRules.DEFAULT_EFFICIENCY, FuelCellRules.DEFAULT_EXTRA_LOSS, strength, speed,
                FormulaMode.FULL_STRESS_X10);
    }
}