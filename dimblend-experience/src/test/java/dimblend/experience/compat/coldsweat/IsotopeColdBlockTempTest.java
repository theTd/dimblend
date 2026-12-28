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
}