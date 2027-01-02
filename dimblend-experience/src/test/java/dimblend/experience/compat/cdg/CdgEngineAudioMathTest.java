package dimblend.experience.compat.cdg;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dimblend.experience.audit.MixinSourceContractSupport;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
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

    @Test
    void silencedHugeDieselEngineHalvesVolumeWhileOthersKeepUpstream() {
        // 大型柴油机 + 消音器：未消音 0.5F * throttle 的一半（0.25F * throttle），不再是上游 0.02F
        assertEquals(0.25F, CdgEngineAudioMath.volume(true, true, 0.5F, 0.02F), 0.0001F);
        assertEquals(0.15F, CdgEngineAudioMath.volume(true, true, 0.3F, 0.012F), 0.0001F);
        assertEquals(0.0F, CdgEngineAudioMath.volume(true, true, 0.0F, 0.0F), 0.0001F);
        assertEquals(0.0F, CdgEngineAudioMath.volume(true, true, -0.5F, 0.02F), 0.0001F);
        assertEquals(0.0F, CdgEngineAudioMath.volume(true, true, Float.NaN, 0.02F), 0.0001F);

        // 大型柴油机未装消音器：透传上游音量
        assertEquals(0.5F, CdgEngineAudioMath.volume(true, false, 0.5F, 0.5F), 0.0001F);
        assertEquals(0.35F, CdgEngineAudioMath.volume(true, false, 0.35F, 0.35F), 0.0001F);

        // 小型 / 模块化柴油机 + 消音器：保持上游 0.02F 静音口径不变
        assertEquals(0.02F, CdgEngineAudioMath.volume(false, true, 0.5F, 0.02F), 0.0001F);
        assertEquals(0.5F, CdgEngineAudioMath.volume(false, false, 0.5F, 0.5F), 0.0001F);
    }

    @Test
    void rpmAudioMixinHooksSetVolumeAndEnginePistonTooltipIsRegistered() throws IOException {
        String mixin = MixinSourceContractSupport.stripComments(
                MixinSourceContractSupport.readSource(
                        "src/main/java/dimblend/experience/mixin/compat/cdg/CdgEngineRpmAudioMixin.java"));
        assertTrue(mixin.contains("EngineSoundInstance;setVolume(F)V"),
                "CdgEngineRpmAudioMixin must hook EngineSoundInstance#setVolume(F)V");
        assertTrue(mixin.contains("CdgEngineAudioMath.volume("),
                "CdgEngineRpmAudioMixin must delegate silenced huge engine volume to CdgEngineAudioMath.volume");

        String tooltips = MixinSourceContractSupport.stripComments(
                MixinSourceContractSupport.readSource(
                        "src/main/java/dimblend/experience/client/SupplementTooltips.java"));
        assertTrue(tooltips.contains("\"createdieselgenerators\", \"engine_piston\""),
                "SupplementTooltips must register createdieselgenerators:engine_piston");
        assertTrue(tooltips.contains("suffix = \"engine_piston\""),
                "SupplementTooltips must map engine_piston to supplement.engine_piston");

        for (String lang : List.of("zh_cn.json", "zh_tw.json", "en_us.json")) {
            Path p = Path.of("src/main/resources/assets/dimblend_experience/lang", lang);
            JsonObject obj = JsonParser.parseString(Files.readString(p, StandardCharsets.UTF_8)).getAsJsonObject();
            assertTrue(obj.has("item.dimblend_experience.supplement.engine_piston"), lang);
        }
        JsonObject zhCn = JsonParser.parseString(Files.readString(
                Path.of("src/main/resources/assets/dimblend_experience/lang/zh_cn.json"), StandardCharsets.UTF_8))
                .getAsJsonObject();
        assertEquals("用于制作或维修柴油引擎",
                zhCn.get("item.dimblend_experience.supplement.engine_piston").getAsString());
    }
}
