package dimblend.compat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.compat.starlight.StarlightWeatherRules;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The meteor-shower timing rule: progress along +X inside the current band, the entry stretch
 * where natural showers are suppressed, and the 38-60% window (nominal 40%) where the band's one
 * guaranteed shower fires. Negative band indices are normal keys, not an edge case: the train
 * travels through band -2, -1, 0, 1, ... in the same +X direction.
 */
class StarlightWeatherRulesTest {
    private static final int BAND = 2048;

    @Test
    void progressStartsAtZeroOnTheLowXEdge() {
        assertEquals(0.0D, StarlightWeatherRules.progress(0.0D, BAND));
        assertEquals(0.0D, StarlightWeatherRules.progress(BAND, BAND), "next band's start is 0%, not 100%");
        assertEquals(0.5D, StarlightWeatherRules.progress(1024.0D, BAND));
        assertEquals(2047.0D / BAND, StarlightWeatherRules.progress(2047.0D, BAND), 1.0E-12);
    }

    @Test
    void negativeBandsUseTheSameForwardDirection() {
        assertEquals(-1, StarlightWeatherRules.bandIndex(-1.0D, BAND));
        assertEquals(-2048, StarlightWeatherRules.bandStartX(-1.0D, BAND));
        assertEquals(2047.0D / BAND, StarlightWeatherRules.progress(-1.0D, BAND), 1.0E-12);
        assertEquals(0.0D, StarlightWeatherRules.progress(-2048.0D, BAND), "band -1 starts at -2048");

        assertEquals(-2, StarlightWeatherRules.bandIndex(-2100.0D, BAND));
        assertEquals(-4096, StarlightWeatherRules.bandStartX(-2100.0D, BAND));
        assertEquals(1996.0D / BAND, StarlightWeatherRules.progress(-2100.0D, BAND), 1.0E-12);
        assertEquals(0.0D, StarlightWeatherRules.progress(-4096.0D, BAND), "band -2 starts at -4096");
    }

    @Test
    void earlyEntryIsTheAmbushStretch() {
        assertTrue(StarlightWeatherRules.isEarlyEntry(0.0D));
        assertTrue(StarlightWeatherRules.isEarlyEntry(0.299D));
        assertFalse(StarlightWeatherRules.isEarlyEntry(0.30D), "30% is already outside the entry stretch");
        assertFalse(StarlightWeatherRules.isEarlyEntry(0.9D));
    }

    @Test
    void guaranteeWindowIsTheFortyPercentStretch() {
        assertFalse(StarlightWeatherRules.isGuaranteeWindow(0.379D));
        assertTrue(StarlightWeatherRules.isGuaranteeWindow(0.38D));
        assertTrue(StarlightWeatherRules.isGuaranteeWindow(StarlightWeatherRules.GUARANTEE_TARGET_PROGRESS));
        assertTrue(StarlightWeatherRules.isGuaranteeWindow(0.60D));
        assertFalse(StarlightWeatherRules.isGuaranteeWindow(0.601D));
    }

    @Test
    void guaranteedShowerNeedsTheWindowAndAnIdleBand() {
        assertTrue(StarlightWeatherRules.shouldStartGuaranteed(false, false, 0.40D));
        assertFalse(StarlightWeatherRules.shouldStartGuaranteed(true, false, 0.40D),
                "a band only ever gets one guaranteed shower");
        assertFalse(StarlightWeatherRules.shouldStartGuaranteed(false, true, 0.40D),
                "do not stack a second shower on a running one");
        assertFalse(StarlightWeatherRules.shouldStartGuaranteed(false, false, 0.20D));
        assertFalse(StarlightWeatherRules.shouldStartGuaranteed(false, false, 0.70D));
    }

    @Test
    void naturalStartIsSuppressedWhileAnyoneIsStillEntering() {
        assertFalse(StarlightWeatherRules.naturalStartAllowed(List.of()),
                "an empty band must not start a shower that is still running when the train arrives");
        assertFalse(StarlightWeatherRules.naturalStartAllowed(List.of(0.1D)));
        assertFalse(StarlightWeatherRules.naturalStartAllowed(List.of(0.29D, 0.8D)),
                "one player still in the entry stretch is enough to suppress");
        assertTrue(StarlightWeatherRules.naturalStartAllowed(List.of(0.30D)));
        assertTrue(StarlightWeatherRules.naturalStartAllowed(List.of(0.5D, 0.9D)));
        assertFalse(StarlightWeatherRules.naturalStartAllowed(null));
    }

    @Test
    void zeroBandSizeDoesNotExplode() {
        assertEquals(0, StarlightWeatherRules.bandIndex(1234.0D, 0));
        assertEquals(0.0D, StarlightWeatherRules.progress(1234.0D, 0));
    }
}
