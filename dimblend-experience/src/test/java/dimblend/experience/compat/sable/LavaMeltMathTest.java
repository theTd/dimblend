package dimblend.experience.compat.sable;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * G6 岩浆熔毁速率（见 {@link LavaMeltMath}）：默认 4 倍徒手速度（可调）、硬度负免疫、
 * 单方块熔毁硬下限 3 秒 = 60 tick（硬度 0 的瞬破方块与低硬度方块同样至少浇满 60 tick，
 * 高倍率也突破不了这个下限）。
 */
class LavaMeltMathTest {

    @Test
    void meltIsFourTimesHandSpeed() {
        // 用户拍板例：徒手 16 秒（320 tick）的方块，岩浆浇 4 秒（80 tick）熔毁
        // 需正确工具的方块徒手术 divisor=100：h=3.2 → 徒手 320 tick → 熔毁 80 tick
        // （容差按 float 硬度值的精度量级放宽）
        assertEquals(80.0D, LavaMeltMath.ticksToMelt(3.2F, true), 1.0E-3D);
        // 同一硬度同一口径（需正确工具 divisor=100）：耗时恰为徒手 1/4（下限之上）
        assertEquals(3.2F * 100.0D / 4.0D, LavaMeltMath.ticksToMelt(3.2F, true), 1.0E-9D);
        // 无需工具 divisor=30 的石头级（h=1.5 → 徒手 45 tick → 4 倍 11.25 tick）被 3 秒下限钳到 60
        assertEquals(60.0D, LavaMeltMath.ticksToMelt(1.5F, false), 1.0E-9D);
        // 倍数关系只在 3 秒下限之上成立：h=5 需工具 4 倍 125 tick（= 徒手 500/4）
        assertEquals(5.0F * 100.0D / 4.0D, LavaMeltMath.ticksToMelt(5.0F, true), 1.0E-3D);
    }

    @Test
    void speedMultiplierScalesMeltTimeAboveTheFloor() {
        // 倍率参数化（2026-10-14 /dbx 可调）：下限之上的高硬度耗时与倍率成反比、速率与倍率成正比
        assertEquals(160.0D, LavaMeltMath.ticksToMelt(3.2F, true, 2.0D), 1.0E-3D);
        // h=5 需工具：徒手 500 tick，8 倍 → 62.5 tick（仍高于 60 tick 下限，不受钳制）
        assertEquals(62.5D, LavaMeltMath.ticksToMelt(5.0F, true, 8.0D), 1.0E-3D);
        assertEquals(2.0D * LavaMeltMath.perTickProgress(5.0F, true, 4.0D),
                LavaMeltMath.perTickProgress(5.0F, true, 8.0D), 1.0E-12D);
    }

    @Test
    void twoArgOverloadsUseTheDefaultMultiplier() {
        // 两参重载 = 默认倍率的便捷口径（GameTest/文档用），与显式传默认倍率恒等
        assertEquals(LavaMeltMath.perTickProgress(5.0F, true, LavaMeltMath.DEFAULT_SPEED_MULTIPLIER),
                LavaMeltMath.perTickProgress(5.0F, true), 0.0D);
        assertEquals(LavaMeltMath.ticksToMelt(50.0F, true, LavaMeltMath.DEFAULT_SPEED_MULTIPLIER),
                LavaMeltMath.ticksToMelt(50.0F, true), 0.0D);
        // 硬度 0/负的特例在任意倍率下一致（3 秒下限 / 免疫与倍率无关）
        assertEquals(LavaMeltMath.MAX_PER_TICK_PROGRESS, LavaMeltMath.perTickProgress(0.0F, false, 64.0D));
        assertEquals(0.0D, LavaMeltMath.perTickProgress(-1.0F, false, 64.0D));
    }

    @Test
    void hardnessScalesMeltTime() {
        // 高硬度不受 3 秒下限影响：铁块级（5.0，需工具）125 tick；黑曜石级（50）1250 tick ≈ 62.5 秒等效抗岩浆
        assertEquals(125.0D, LavaMeltMath.ticksToMelt(5.0F, true), 1.0E-3D);
        assertEquals(1250.0D, LavaMeltMath.ticksToMelt(50.0F, true), 1.0E-3D);
        // 速率与耗时互为倒数
        assertEquals(1.0D, LavaMeltMath.perTickProgress(5.0F, true)
                * LavaMeltMath.ticksToMelt(5.0F, true), 1.0E-9D);
    }

    @Test
    void negativeHardnessIsImmune() {
        assertFalse(LavaMeltMath.meltable(-1.0F));
        assertEquals(0.0D, LavaMeltMath.perTickProgress(-1.0F, false));
        assertEquals(Double.POSITIVE_INFINITY, LavaMeltMath.ticksToMelt(-1.0F, false));
    }

    @Test
    void zeroHardnessMeltsInThreeSecondsNotInstantly() {
        // 红石线/红石火把/中继器等硬度 0 的瞬破方块：不再 `1.0 / 0` 瞬熔，而是至少浇满 60 tick
        assertTrue(LavaMeltMath.meltable(0.0F));
        assertEquals(60, LavaMeltMath.MIN_MELT_TICKS);
        assertEquals(1.0D / 60.0D, LavaMeltMath.MAX_PER_TICK_PROGRESS, 0.0D);
        assertEquals(LavaMeltMath.MAX_PER_TICK_PROGRESS, LavaMeltMath.perTickProgress(0.0F, false), 0.0D);
        assertEquals(LavaMeltMath.MAX_PER_TICK_PROGRESS, LavaMeltMath.perTickProgress(0.0F, true, 64.0D), 0.0D);
        assertEquals(60.0D, LavaMeltMath.ticksToMelt(0.0F, false), 0.0D);
        assertEquals(60.0D, LavaMeltMath.ticksToMelt(0.0F, false, 64.0D), 0.0D);
    }

    @Test
    void lowHardnessIsClampedToThreeSeconds() {
        // create:redstone_link：h=2.0、不需正确工具，默认 4 倍原始 15 tick → 钳到 60
        assertEquals(60.0D, LavaMeltMath.ticksToMelt(2.0F, false, 4.0D), 1.0E-9D);
        assertEquals(LavaMeltMath.MAX_PER_TICK_PROGRESS, LavaMeltMath.perTickProgress(2.0F, false, 4.0D), 0.0D);
        // 石头：h=1.5、需正确工具，默认 4 倍原始 37.5 tick → 钳到 60
        assertEquals(60.0D, LavaMeltMath.ticksToMelt(1.5F, true, 4.0D), 1.0E-9D);
        assertEquals(LavaMeltMath.MAX_PER_TICK_PROGRESS, LavaMeltMath.perTickProgress(1.5F, true, 4.0D), 0.0D);
    }

    @Test
    void speedMultiplierCannotBreakTheThreeSecondFloor() {
        // 倍率上限 64.0 也不行：铁块原始 7.8125 tick、硬度 0、低硬度一律钳到 60；
        // 黑曜石 50 需工具 @64 倍原始 78.125 tick 本就高于 60，不受下限影响、仍按倍率缩放
        assertEquals(60.0D, LavaMeltMath.ticksToMelt(5.0F, true, 64.0D), 1.0E-9D);
        assertEquals(78.125D, LavaMeltMath.ticksToMelt(50.0F, true, 64.0D), 1.0E-9D);
        assertEquals(60.0D, LavaMeltMath.ticksToMelt(2.0F, false, 64.0D), 1.0E-9D);
        assertEquals(60.0D, LavaMeltMath.ticksToMelt(1.5F, true, 64.0D), 1.0E-9D);
        assertEquals(60.0D, LavaMeltMath.ticksToMelt(0.0F, false, 64.0D), 1.0E-9D);
        // 下限之上仍受倍率缩放：黑曜石 50 需工具，32 倍 → 5000/32 = 156.25 tick
        assertEquals(156.25D, LavaMeltMath.ticksToMelt(50.0F, true, 32.0D), 1.0E-9D);
        // 倍率 <= 0 或 NaN 不累计进度（停手语义）
        assertEquals(0.0D, LavaMeltMath.perTickProgress(5.0F, true, 0.0D), 0.0D);
        assertEquals(0.0D, LavaMeltMath.perTickProgress(0.0F, false, 0.0D), 0.0D);
        assertEquals(0.0D, LavaMeltMath.perTickProgress(5.0F, true, Double.NaN), 0.0D);
        assertEquals(0.0D, LavaMeltMath.perTickProgress(0.0F, false, Double.NaN), 0.0D);
        assertEquals(Double.POSITIVE_INFINITY, LavaMeltMath.ticksToMelt(5.0F, true, 0.0D));
        assertEquals(Double.POSITIVE_INFINITY, LavaMeltMath.ticksToMelt(5.0F, true, Double.NaN));
    }

    @Test
    void twelveRoundsOfFiveTicksReachOneButElevenRoundsDoNot() {
        // SableLavaMelt 每 5 tick 扫一轮、按真实 tick 差累计：满 60 tick = 12 轮 × 5 tick。
        // double 累计 11 轮（55 tick）必须 < 1.0（不得提前熔毁），第 12 轮（60 tick）必须 >= 1.0（不多等一轮）。
        double rate = LavaMeltMath.perTickProgress(0.0F, false, 4.0D);
        double progress = 0.0D;
        for (int round = 1; round <= 11; round++) {
            progress += 5.0D * rate;
            assertTrue(progress < 1.0D, "round " + round + " (55 tick floor) must stay below 1.0 but was " + progress);
        }
        progress += 5.0D * rate;
        assertTrue(progress >= 1.0D, "round 12 (60 tick floor) must reach 1.0 but was " + progress);
        // 同样口径对石头（也被钳到 1/60）：60 tick 是硬下限，55 tick 不够
        double stoneRate = LavaMeltMath.perTickProgress(1.5F, true, 4.0D);
        assertEquals(rate, stoneRate, 0.0D);
    }
}