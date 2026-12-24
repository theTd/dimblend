package dimblend.experience.compat.cdg;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * B13（Item 29）护目镜「最大 / 实际」应力量数值口径（见 {@link CdgStressMath}）：
 * 三款柴油机在点火 16 rpm、爬梯中途、额定满速、80% 波动、涡轮 2×、过载停转
 * （speed=0）、负向转速下的 maxStress / actualStress。
 *
 * <p>容量按 CDG 1.3.15 {@code calculateAddedStressCapacity} 同式折算：
 * {@code getCapacity(strength × segments × capMultiplier) / max(0.01, getSpeed(speed) × speedMultiplier × throttle)}；
 * 燃料数取自 {@code data/createdieselgenerators/createdieselgenerators/fuel_type/diesel.json}：
 * 普通 96 rpm / 6144、组合式 96 rpm / 8192、巨型 224 rpm / 16384（throttle 由 B11 恒锁 1）。</p>
 *
 * <p>普通机数字是 CDG 原始数据，这里只作公式输入；游戏内的折半值由
 * {@link CdgSmallEngineBalanceTest} 覆盖。</p>
 */
class CdgStressMathTest {

    /** 容量/出力比对容差：float 量级 4096~24576 下 0.05 足够（8192/96 之类的除不尽值）。 */
    private static final float EPS = 0.05F;

    private static final float NORMAL_SPEED = 96.0F;
    private static final float NORMAL_STRENGTH = 6144.0F;
    private static final float MODULAR_SPEED = 96.0F;
    private static final float MODULAR_STRENGTH = 8192.0F;
    private static final float HUGE_SPEED = 224.0F;
    private static final float HUGE_STRENGTH = 16384.0F;

    /** 涡轮增压倍率（CDGConfig TURBOCHARGED_ENGINE_MULTIPLIER 默认 2.0）。 */
    private static final float TURBO = 2.0F;

    /** CDG calculateAddedStressCapacity 同式：容量 = |getCapacity(strength × 段数 × cap倍率) / max(0.01, speed × speed倍率 × throttle)|。 */
    private static float capacity(float fuelStrength, float fuelSpeed, int segments, float turbo, float throttle) {
        float numerator = fuelStrength * segments * turbo;
        float denominator = Math.max(0.01F, fuelSpeed * turbo * throttle);
        return numerator / denominator;
    }

    @Test
    void normalEngineMaxIsRatedOutputAndActualFollowsTheSyncedSpeed() {
        // 柴油 96 rpm / 6144 → 容量 64 SU/RPM；最大 = 64 × 96 = 6144（与当前转速无关）
        float capacity = capacity(NORMAL_STRENGTH, NORMAL_SPEED, 1, 1.0F, 1.0F);
        assertEquals(64.0F, capacity, EPS);
        assertEquals(6144.0F, CdgStressMath.maxStress(capacity, NORMAL_SPEED), EPS);

        // 实际：点火 16 → 1024；爬梯中途 40 → 2560；额定 96 → 6144
        assertEquals(1024.0F, CdgStressMath.actualStress(capacity, 16.0F), EPS);
        assertEquals(2560.0F, CdgStressMath.actualStress(capacity, 40.0F), EPS);
        assertEquals(6144.0F, CdgStressMath.actualStress(capacity, NORMAL_SPEED), EPS);

        // 额定后 80% 波动：96 × 0.8 = 76.8 → 取整 77 rpm → 4928 su
        assertEquals(77.0F, CdgFluctuationMath.fluctuatedSpeed(NORMAL_SPEED, 0.8F), EPS);
        assertEquals(4928.0F, CdgStressMath.actualStress(capacity, 77.0F), EPS);
    }

    @Test
    void maxStressDoesNotDependOnTheCurrentSpeed() {
        float capacity = capacity(NORMAL_STRENGTH, NORMAL_SPEED, 1, 1.0F, 1.0F);
        float expectedMax = CdgStressMath.maxStress(capacity, NORMAL_SPEED);
        // 爬梯/波动全过程：max 恒定，actual 随转速变化
        for (float speed : new float[]{0.0F, 16.0F, 32.0F, 40.0F, 77.0F, 96.0F}) {
            assertEquals(expectedMax, CdgStressMath.maxStress(capacity, NORMAL_SPEED), EPS,
                    "max must stay flat at speed=" + speed);
            float actual = CdgStressMath.actualStress(capacity, speed);
            assertTrue(actual <= expectedMax, "actual must not exceed max at speed=" + speed);
        }
    }

    @Test
    void modularEngineScalesWithSegmentCount() {
        for (int segments = 1; segments <= 4; segments++) {
            // 组合式柴油 96 rpm / 8192：calculateAddedStressCapacity 已乘 getHeight()，本处不再二次乘
            float capacity = capacity(MODULAR_STRENGTH, MODULAR_SPEED, segments, 1.0F, 1.0F);
            float expectedMax = MODULAR_STRENGTH * segments;
            assertEquals(expectedMax, CdgStressMath.maxStress(capacity, MODULAR_SPEED), EPS,
                    "segments=" + segments);
            // 点火 16 rpm：实际 = 容量 × 16 = 8192÷96×16 × 段数（≈1365.33 × 段数）
            assertEquals(MODULAR_STRENGTH * 16.0F / MODULAR_SPEED * segments,
                    CdgStressMath.actualStress(capacity, 16.0F), EPS, "segments=" + segments);
            // 额定：等于最大值
            assertEquals(expectedMax, CdgStressMath.actualStress(capacity, MODULAR_SPEED), EPS,
                    "segments=" + segments);
        }
    }

    @Test
    void turbochargerLiftsRatedSpeedAndThusTheMax() {
        // 涡轮同时乘 speed 与 capacity 倍率 → SU/RPM 容量不变（64），额定 96 → 192，最大 12288
        float capacity = capacity(NORMAL_STRENGTH, NORMAL_SPEED, 1, TURBO, 1.0F);
        assertEquals(64.0F, capacity, EPS);
        float rated = NORMAL_SPEED * TURBO;
        assertEquals(12288.0F, CdgStressMath.maxStress(capacity, rated), EPS);
        // 点火 16 rpm 的实际仍是 1024（涡轮加的是额定，不是点火转速）
        assertEquals(1024.0F, CdgStressMath.actualStress(capacity, 16.0F), EPS);
        // 到涡轮额定 192 → 12288
        assertEquals(12288.0F, CdgStressMath.actualStress(capacity, rated), EPS);

        // 组合式涡轮：容量不变（8192×段数 ÷ 96），额定 192 → 16384 × 段数
        float modularCapacity = capacity(MODULAR_STRENGTH, MODULAR_SPEED, 3, TURBO, 1.0F);
        assertEquals(16384.0F * 3, CdgStressMath.maxStress(modularCapacity, MODULAR_SPEED * TURBO), EPS);
    }

    @Test
    void hugeEngineUsesItsOwnFuelRatioAndTheShaftSpeed() {
        // 巨型柴油 224 rpm / 16384 → 容量 73.142857 SU/RPM；最大 = 16384
        float capacity = capacity(HUGE_STRENGTH, HUGE_SPEED, 1, 1.0F, 1.0F);
        assertEquals(HUGE_STRENGTH / HUGE_SPEED, capacity, EPS);
        assertEquals(16384.0F, CdgStressMath.maxStress(capacity, HUGE_SPEED), EPS);

        // 点火 16 rpm → 1170.2857；额定 224 → 16384；80% 波动 224 × 0.8 = 179.2 → 179 rpm -> 13092.572
        assertEquals(1170.2857F, CdgStressMath.actualStress(capacity, 16.0F), EPS);
        assertEquals(16384.0F, CdgStressMath.actualStress(capacity, HUGE_SPEED), EPS);
        assertEquals(179.0F, CdgFluctuationMath.fluctuatedSpeed(HUGE_SPEED, 0.8F), EPS);
        assertEquals(13092.572F, CdgStressMath.actualStress(capacity, 179.0F), EPS);
    }

    @Test
    void overstressOrLatchAtZeroSpeedGivesZeroActualNotZeroMax() {
        float normalCapacity = capacity(NORMAL_STRENGTH, NORMAL_SPEED, 1, 1.0F, 1.0F);
        float modularCapacity = capacity(MODULAR_STRENGTH, MODULAR_SPEED, 2, 1.0F, 1.0F);
        float hugeCapacity = capacity(HUGE_STRENGTH, HUGE_SPEED, 1, 1.0F, 1.0F);
        // 过载（getSpeed()==0）/ 闩锁引信期：实际归 0，最大保持
        for (float capacity : new float[]{normalCapacity, modularCapacity, hugeCapacity}) {
            assertEquals(0.0F, CdgStressMath.actualStress(capacity, 0.0F), 0.0F);
        }
        assertEquals(6144.0F, CdgStressMath.maxStress(normalCapacity, NORMAL_SPEED), EPS);
        assertEquals(16384.0F, CdgStressMath.maxStress(modularCapacity, MODULAR_SPEED), EPS);
        assertEquals(16384.0F, CdgStressMath.maxStress(hugeCapacity, HUGE_SPEED), EPS);
    }

    @Test
    void negativeRotationKeepsTheSameMagnitude() {
        float normalCapacity = capacity(NORMAL_STRENGTH, NORMAL_SPEED, 1, 1.0F, 1.0F);
        // 输出取反（负向转速）：实际/最大取绝对值，与正向一致
        assertEquals(6144.0F, CdgStressMath.actualStress(normalCapacity, -NORMAL_SPEED), EPS);
        assertEquals(1024.0F, CdgStressMath.actualStress(normalCapacity, -16.0F), EPS);
        assertEquals(6144.0F, CdgStressMath.maxStress(normalCapacity, -NORMAL_SPEED), EPS);
    }
}
