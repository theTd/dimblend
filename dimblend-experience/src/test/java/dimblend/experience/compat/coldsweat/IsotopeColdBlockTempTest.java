package dimblend.experience.compat.coldsweat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.experience.compat.coldsweat.ColdSweatHeatSources.HeatProfile;
import dimblend.experience.compat.coldsweat.IsotopeGeneratorHeat.IsotopeColdCapMode;
import org.junit.jupiter.api.Test;

/** 同位素发电机 Cold Sweat 冷源数值（2026-12-28，Item 9）。 */
class IsotopeColdBlockTempTest {

    @Test
    void defaultProfileIsLockedToHigh200FLog() {
        assertSame(IsotopeColdCapMode.HIGH_200F_LOG, IsotopeGeneratorHeat.mode);
        HeatProfile p = IsotopeGeneratorHeat.profile();
        assertSame(IsotopeGeneratorHeat.HIGH_200F_LOG, p);
        // -25F (non-absolute) -> -25/45 MC
        assertEquals(-25.0 / 45.0, p.temperatureMc(), 1.0e-9, "temperature = -25 F");
        assertEquals(7.0, p.range(), 1.0e-9, "range = 7");
        assertEquals(-200.0 / 45.0, p.minEffectMc(), 1.0e-9, "minEffect = -200 F");
        assertEquals(200.0 / 45.0, p.maxEffectMc(), 1.0e-9, "maxEffect = +200 F");
        assertTrue(Double.isInfinite(p.minTemperatureMc()) && p.minTemperatureMc() < 0,
                "minTemp = -Infinity");
        assertEquals((400.0 - 32.0) / 45.0, p.maxTemperatureMc(), 1.0e-9, "maxTemp = (400-32)/45");
        assertTrue(p.fade(), "fade = true");
        assertTrue(p.logarithmic(), "logarithmic = true");
    }

    @Test
    void alternateModesAreSwitchableAndKeepTheirDocumentedCaps() {
        HeatProfile native50 = IsotopeGeneratorHeat.profileFor(IsotopeColdCapMode.NATIVE_50F);
        assertEquals(-25.0 / 45.0, native50.temperatureMc(), 1.0e-9);
        assertEquals(-50.0 / 45.0, native50.minEffectMc(), 1.0e-9);
        assertEquals(50.0 / 45.0, native50.maxEffectMc(), 1.0e-9);
        assertEquals((400.0 - 32.0) / 45.0, native50.maxTemperatureMc(), 1.0e-9);
        assertFalse(native50.logarithmic());

        HeatProfile uncapped = IsotopeGeneratorHeat.profileFor(IsotopeColdCapMode.UNCAPPED_27X);
        assertEquals(-25.0 / 45.0 * 27.0, uncapped.temperatureMc(), 1.0e-9);
        assertEquals(-50.0 / 45.0 * 27.0, uncapped.minEffectMc(), 1.0e-9);
        assertEquals(50.0 / 45.0 * 27.0, uncapped.maxEffectMc(), 1.0e-9);
        assertEquals((400.0 - 32.0) / 45.0, uncapped.maxTemperatureMc(), 1.0e-9);
        assertFalse(uncapped.logarithmic());

        assertEquals(3, IsotopeColdCapMode.values().length);
    }

    @Test
    void idsAndNullStateAreSafeWithoutMinecraftBootstrap() {
        assertEquals("dimblend_blocks:isotope_generator", IsotopeGeneratorHeat.ISOTOPE_GENERATOR_ID);
        assertEquals("dimblend_blocks:isotope_generator_structural",
                IsotopeGeneratorHeat.ISOTOPE_GENERATOR_STRUCTURAL_ID);
        assertFalse(IsotopeGeneratorHeat.isCooling(null));
    }

    @Test
    void signedLogPowPreservesPositiveExactnessAndFixesNegativeNan() {
        double invExp = 1.0D / ColdSweatHeatSources.COLD_SWEAT_LOGARITHMIC_EXPONENT;
        double exp = ColdSweatHeatSources.COLD_SWEAT_LOGARITHMIC_EXPONENT;

        // 正数与零：与原版 Math.pow 逐位一致
        assertEquals(0.0D, ColdSweatLogMath.signedPow(0.0D, invExp), 0.0D);
        assertEquals(0.0D, ColdSweatLogMath.signedPow(0.0D, exp), 0.0D);
        assertEquals(Math.pow(1.75D, invExp), ColdSweatLogMath.signedPow(1.75D, invExp), 0.0D);
        assertEquals(Math.pow(2.5D, exp), ColdSweatLogMath.signedPow(2.5D, exp), 0.0D);

        // 负数：奇对称保号，不再返回 NaN
        assertEquals(-Math.pow(0.5555555555555556D, exp),
                ColdSweatLogMath.signedPow(-0.5555555555555556D, exp), 1.0e-12);
        assertEquals(-Math.pow(1.5D, invExp), ColdSweatLogMath.signedPow(-1.5D, invExp), 1.0e-12);
        assertTrue(Double.isNaN(ColdSweatLogMath.signedPow(Double.NaN, exp)));

        // 模拟 27 格同位素发电机（HIGH_200F_LOG）逐格叠加：单调降温、无 NaN、被 -200°F 封顶
        HeatProfile p = IsotopeGeneratorHeat.HIGH_200F_LOG;
        double total = 0.0D;
        for (int i = 0; i < 27; i++) {
            double tempToAdd = p.temperatureMc() * 0.8D; // 约 1.8 格距离的线性衰减样本
            double next = ColdSweatLogMath.signedPow(
                    ColdSweatLogMath.signedPow(total, invExp) + tempToAdd, exp);
            assertFalse(Double.isNaN(next), "cell " + i + " must not produce NaN");
            assertTrue(next < total, "cell " + i + " must deepen cooling");
            total = Math.max(p.minEffectMc(), Math.min(p.maxEffectMc(), next));
        }
        assertTrue(total < -ColdSweatHeatSources.fahrenheitToMc(100.0D, false),
                "27 cells should deliver severe cold (>100°F drop), got MC=" + total);
        assertTrue(total >= p.minEffectMc() - 1.0e-9, "clamped by minEffect -200°F");
    }
}