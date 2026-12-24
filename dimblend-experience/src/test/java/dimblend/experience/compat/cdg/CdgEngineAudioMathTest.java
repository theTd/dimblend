package dimblend.experience.compat.cdg;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class CdgEngineAudioMathTest {

    private static final float HUGE_RATED = 224.0F;
    private static final float NORMAL_RATED = 96.0F;
    private static final float PLANT_OIL = 0.7F;
    private static final float DIESEL = 0.9F;
    private static final float GASOLINE = 1.0F;
    private static final float NO_UPGRADE = 1.0F;
    private static final float TURBO = 1.5F;
    /** 一个半音 ≈ 5.9%；低于它的变化不好分辨。 */
    private static final float SEMITONE = (float) Math.pow(2.0, 1.0 / 12.0);

    @Test
    void stoppedShaftIsSilent() {
        assertFalse(CdgEngineAudioMath.isTurning(0.0F));
        assertFalse(CdgEngineAudioMath.isTurning(-0.0F));
        assertFalse(CdgEngineAudioMath.isTurning(0.01F));
        assertFalse(CdgEngineAudioMath.isTurning(Float.NaN));
        assertTrue(CdgEngineAudioMath.isTurning(16.0F));
        assertTrue(CdgEngineAudioMath.isTurning(-16.0F));
    }

    @Test
    void pitchRisesStrictlyThroughTheWholeRamp() {
        for (float rated : new float[] {NORMAL_RATED, HUGE_RATED}) {
            float previous = 0.0F;
            for (float rpm = 16.0F; rpm <= rated; rpm += 2.0F) {
                float pitch = CdgEngineAudioMath.pitch(rpm, rated, DIESEL, NO_UPGRADE);
                assertTrue(pitch > previous, "rated " + rated + " rpm " + rpm);
                previous = pitch;
            }
        }
    }

    @Test
    void startupIsDeepAndClearlyBelowRatedSpeed() {
        float hugeStart = CdgEngineAudioMath.pitch(16.0F, HUGE_RATED, DIESEL, NO_UPGRADE);
        float normalStart = CdgEngineAudioMath.pitch(16.0F, NORMAL_RATED, DIESEL, NO_UPGRADE);
        assertEquals(0.583F, hugeStart, 0.001F);
        assertEquals(0.628F, normalStart, 0.001F);
        float rated = CdgEngineAudioMath.pitch(NORMAL_RATED, NORMAL_RATED, DIESEL, NO_UPGRADE);
        assertEquals(1.015F, rated, 0.001F);
        assertTrue(rated / normalStart > 1.5F, "startup must sound much deeper than rated speed");
    }

    @Test
    void ratedFluctuationIsAudible() {
        for (float fuel : new float[] {PLANT_OIL, DIESEL, GASOLINE}) {
            float low = CdgEngineAudioMath.pitch(0.8F * HUGE_RATED, HUGE_RATED, fuel, NO_UPGRADE);
            float high = CdgEngineAudioMath.pitch(HUGE_RATED, HUGE_RATED, fuel, NO_UPGRADE);
            assertTrue(high / low > SEMITONE, "80%..100% must span more than a semitone, fuel " + fuel);
        }
    }

    @Test
    void hugeEngineStaysAboveTheVanillaFloorAndBelowTheCap() {
        for (float rpm = 16.0F; rpm <= HUGE_RATED; rpm += 1.0F) {
            float pitch = CdgEngineAudioMath.pitch(rpm, HUGE_RATED, DIESEL, NO_UPGRADE);
            assertTrue(pitch > 0.55F && pitch < 1.15F, "rpm " + rpm + " pitch " + pitch);
        }
    }

    @Test
    void fuelAndTurbochargerShiftTheToneWithinTheCap() {
        float plantOil = CdgEngineAudioMath.pitch(NORMAL_RATED, NORMAL_RATED, PLANT_OIL, NO_UPGRADE);
        float diesel = CdgEngineAudioMath.pitch(NORMAL_RATED, NORMAL_RATED, DIESEL, NO_UPGRADE);
        float gasoline = CdgEngineAudioMath.pitch(NORMAL_RATED, NORMAL_RATED, GASOLINE, NO_UPGRADE);
        float turboDiesel = CdgEngineAudioMath.pitch(NORMAL_RATED, NORMAL_RATED, DIESEL, TURBO);
        float turboGasoline = CdgEngineAudioMath.pitch(NORMAL_RATED, NORMAL_RATED, GASOLINE, TURBO);
        assertTrue(plantOil < diesel && diesel < gasoline && gasoline < turboDiesel && turboDiesel < turboGasoline);
        assertEquals(0.97F, plantOil, 0.001F);
        assertEquals(1.15F, turboGasoline, 0.0001F);
        assertEquals(1.15F, CdgEngineAudioMath.pitch(NORMAL_RATED, NORMAL_RATED, 9.0F, TURBO), 0.0001F);
    }

    @Test
    void rotationDirectionDoesNotMatter() {
        assertEquals(CdgEngineAudioMath.pitch(64.0F, 96.0F, DIESEL, NO_UPGRADE),
                CdgEngineAudioMath.pitch(-64.0F, -96.0F, DIESEL, NO_UPGRADE));
    }

    @Test
    void overdrivenShaftIsClampedToRated() {
        assertEquals(CdgEngineAudioMath.pitch(96.0F, 96.0F, DIESEL, NO_UPGRADE),
                CdgEngineAudioMath.pitch(256.0F, 96.0F, DIESEL, NO_UPGRADE));
    }

    @Test
    void invalidInputsStayInRange() {
        float[] values = {0.0F, -1.0F, Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, 64.0F};
        for (float actual : values) {
            for (float rated : values) {
                for (float fuel : values) {
                    for (float upgrade : values) {
                        float pitch = CdgEngineAudioMath.pitch(actual, rated, fuel, upgrade);
                        assertTrue(pitch >= CdgEngineAudioMath.MIN_PITCH && pitch <= CdgEngineAudioMath.MAX_PITCH,
                                actual + "/" + rated + "/" + fuel + "/" + upgrade + " -> " + pitch);
                    }
                }
            }
        }
        assertEquals(1.0F, CdgEngineAudioMath.speedRatio(64.0F, 0.0F));
        assertEquals(0.0F, CdgEngineAudioMath.speedRatio(Float.NaN, 96.0F));
    }
}
