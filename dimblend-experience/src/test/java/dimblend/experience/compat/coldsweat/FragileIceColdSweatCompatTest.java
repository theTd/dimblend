package dimblend.experience.compat.coldsweat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class FragileIceColdSweatCompatTest {

    @Test
    void coolingProfileMirrorsTheNaturalIceTomlEntry() {
        ColdSweatHeatSources.HeatProfile profile = FragileIceColdSweatCompat.COOLING;
        assertEquals(-10.0 / 45.0, profile.temperatureMc(), 1.0e-9, "temperature = -10 F");
        assertEquals(4.0, profile.range(), 1.0e-9, "range = 4");
        assertEquals(-24.0 / 45.0, profile.minEffectMc(), 1.0e-9, "minEffect = -24 F");
        assertEquals(24.0 / 45.0, profile.maxEffectMc(), 1.0e-9, "maxEffect = +24 F");
        assertEquals(1.0 / 45.0, profile.minTemperatureMc(), 1.0e-9, "minTemperature = 33 F absolute");
        assertTrue(Double.isInfinite(profile.maxTemperatureMc()) && profile.maxTemperatureMc() > 0,
                "maxTemperature must be +infinity");
        assertTrue(profile.fade(), "fade = true");
        assertTrue(!profile.logarithmic(), "logarithmic = false");
    }

    @Test
    void fuelTicksMatchTheTomlEntry() {
        assertEquals(250, FragileIceColdSweatCompat.ICEBOX_FUEL_TICKS);
        assertEquals(-250, FragileIceColdSweatCompat.HEARTH_FUEL_TICKS);
        assertEquals("dimblend_blocks:fragile_ice", FragileIceColdSweatCompat.FRAGILE_ICE_ID);
    }
}
