package dimblend.spyglass.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** Three-step spyglass scroll zoom: level stepping, FOV modifiers, sensitivity math and mixin wiring. */
class SpyglassZoomStateTest {

    @AfterEach
    void resetZoom() {
        SpyglassZoomState.reset();
    }

    @Test
    void threeLevelsHaveTheDesignedModifiersAndSensitivityFactors() {
        assertEquals(2, SpyglassZoomState.MAX_LEVEL);
        assertEquals(3, SpyglassZoomState.LEVEL_MODIFIER.length);
        assertEquals(0.55F, SpyglassZoomState.modifierForLevel(0), 0.0F, "L0 is 50% zoom strength");
        assertEquals(0.325F, SpyglassZoomState.modifierForLevel(1), 0.0F, "L1 is 75% zoom strength");
        assertEquals(0.1F, SpyglassZoomState.modifierForLevel(2), 0.0F, "L2 is 100% (vanilla native zoom)");
        assertEquals(0.5D, SpyglassZoomState.sensitivityFactorForLevel(0), 0.0D);
        assertEquals(0.25D, SpyglassZoomState.sensitivityFactorForLevel(1), 0.0D);
        assertEquals(0.125D, SpyglassZoomState.sensitivityFactorForLevel(2), 0.0D);
    }

    @Test
    void levelAccessorsClampAndResetReturnsToTheDefaultFiftyPercentLevel() {
        assertEquals(0, SpyglassZoomState.level(), "starts at L0 (50% zoom)");
        SpyglassZoomState.setLevel(2);
        assertEquals(2, SpyglassZoomState.level());
        SpyglassZoomState.setLevel(99);
        assertEquals(SpyglassZoomState.MAX_LEVEL, SpyglassZoomState.level());
        SpyglassZoomState.setLevel(-5);
        assertEquals(0, SpyglassZoomState.level());
        SpyglassZoomState.setLevel(1);
        SpyglassZoomState.reset();
        assertEquals(0, SpyglassZoomState.level());

        assertEquals(0.55F, SpyglassZoomState.modifierForLevel(-1), 0.0F, "low levels clamp to L0");
        assertEquals(0.1F, SpyglassZoomState.modifierForLevel(7), 0.0F, "high levels clamp to L2");
        assertEquals(0.5D, SpyglassZoomState.sensitivityFactorForLevel(-1), 0.0D);
        assertEquals(0.125D, SpyglassZoomState.sensitivityFactorForLevel(7), 0.0D);
    }

    @Test
    void scrollingForwardStepsZeroToTwoAndClampsAtTheTop() {
        int level = 0;
        assertEquals(1, level = SpyglassZoomState.stepped(level, 1.0), "first forward scroll -> L1");
        assertEquals(2, level = SpyglassZoomState.stepped(level, 1.0), "second forward scroll -> L2");
        assertEquals(2, SpyglassZoomState.stepped(level, 1.0), "at L2 forward stays at L2");
        assertEquals(2, SpyglassZoomState.stepped(level, 5.0), "any positive delta clamps at L2");
    }

    @Test
    void scrollingBackwardStepsTwoToZeroAndClampsAtTheBottom() {
        int level = 2;
        assertEquals(1, level = SpyglassZoomState.stepped(level, -1.0), "first backward scroll -> L1");
        assertEquals(0, level = SpyglassZoomState.stepped(level, -1.0), "second backward scroll -> L0");
        assertEquals(0, SpyglassZoomState.stepped(level, -1.0), "at L0 backward stays at L0");
        assertEquals(0, SpyglassZoomState.stepped(level, -5.0), "any negative delta clamps at L0");
    }

    @Test
    void aZeroScrollOrInvalidLevelNeverSteps() {
        for (int level = 0; level <= SpyglassZoomState.MAX_LEVEL; level++) {
            assertEquals(level, SpyglassZoomState.stepped(level, 0.0));
        }
        assertEquals(1, SpyglassZoomState.stepped(-3, 1.0), "out-of-range input clamps before stepping");
        assertEquals(1, SpyglassZoomState.stepped(9, -1.0), "out-of-range input clamps before stepping");
        assertEquals(2, SpyglassZoomState.stepped(9, 0.0));
    }

    @Test
    void compensationMakesTheScopingTurnSpeedExactlyTheFactorTimesNormalSpeed() {
        for (double raw : new double[] {0.0, 0.25, 0.5, 0.75, 1.0, 2.0}) {
            double d4 = 8.0 * Math.pow(raw * 0.6 + 0.2, 3); // normal (unscoped) turn speed
            for (int level = 0; level < SpyglassZoomState.MAX_LEVEL; level++) {
                double compensated = SpyglassZoomState.compensatedMouseSensitivity(raw, level);
                double d3Target = Math.pow(compensated * 0.6 + 0.2, 3); // vanilla scoping turn speed
                double factor = SpyglassZoomState.LEVEL_SENSITIVITY_FACTOR[level];
                assertEquals(factor * d4, d3Target, 1e-9 * Math.max(1.0, d4),
                        "L" + level + " raw=" + raw + " d3' must equal F * d4");
            }
            assertEquals(raw, SpyglassZoomState.compensatedMouseSensitivity(raw, 2), 0.0,
                    "L2 keeps the raw sensitivity (vanilla 1/8 speed)");
            assertEquals(d4 / 8.0,
                    Math.pow(SpyglassZoomState.compensatedMouseSensitivity(raw, 2) * 0.6 + 0.2, 3),
                    1e-12, "L2 d3 equals d4 * 0.125");
        }
    }

    @Test
    void levelZeroCompensationMatchesTheKnownClosedForm() {
        // L0: F = 0.5 -> cbrt(4) * d2.
        for (double raw : new double[] {0.0, 0.1, 0.5, 1.0}) {
            double expectedL0 = ((raw * 0.6 + 0.2) * Math.cbrt(4.0) - 0.2) / 0.6;
            assertEquals(expectedL0, SpyglassZoomState.compensatedMouseSensitivity(raw, 0), 1e-12);
            // L1: F = 0.25 -> cbrt(2) * d2.
            double expectedL1 = ((raw * 0.6 + 0.2) * Math.cbrt(2.0) - 0.2) / 0.6;
            assertEquals(expectedL1, SpyglassZoomState.compensatedMouseSensitivity(raw, 1), 1e-12);
        }
        // Out-of-range levels clamp: -1 behaves as L0, 99 as L2 (raw).
        double raw = 0.5;
        assertEquals(SpyglassZoomState.compensatedMouseSensitivity(raw, 0),
                SpyglassZoomState.compensatedMouseSensitivity(raw, -1), 0.0);
        assertEquals(raw, SpyglassZoomState.compensatedMouseSensitivity(raw, 99), 0.0);
    }

    @Test
    void theMixinIsRegisteredClientOnlyAndDeclaredInTheModMetadata() throws IOException {
        JsonObject config;
        try (InputStream stream = SpyglassZoomStateTest.class.getResourceAsStream(
                "/dimblend_spyglass.mixins.json")) {
            assertNotNull(stream, "dimblend_spyglass.mixins.json must be on the mod classpath");
            config = JsonParser.parseReader(
                    new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
        }
        assertEquals("dimblend.spyglass.mixin", config.get("package").getAsString());
        assertTrue(config.get("required").getAsBoolean(), "the mixin config must be required");
        JsonArray client = config.getAsJsonArray("client");
        assertNotNull(client, "mixin must be in the client list");
        assertTrue(client.asList().stream()
                .map(element -> element.getAsString())
                .anyMatch("AbstractClientPlayerFovMixin"::equals));
        assertTrue(config.getAsJsonArray("mixins") == null
                        || config.getAsJsonArray("mixins").asList().stream()
                                .map(element -> element.getAsString())
                                .noneMatch("AbstractClientPlayerFovMixin"::equals),
                "the FOV mixin must not load on the dedicated server");

        String metadata;
        try (InputStream stream = SpyglassZoomStateTest.class.getResourceAsStream(
                "/META-INF/neoforge.mods.toml")) {
            assertNotNull(stream, "generated neoforge.mods.toml must be on the mod classpath");
            metadata = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
        assertTrue(metadata.contains("[[mixins]]"), "neoforge.mods.toml must declare [[mixins]]");
        assertTrue(metadata.contains("config=\"dimblend_spyglass.mixins.json\""),
                "neoforge.mods.toml must point at dimblend_spyglass.mixins.json");
    }

    @Test
    void theMixinTargetsTheVanillaFovConstantAndExposesOnlyPrivateMembers() throws Exception {
        String source = readMixinSource("AbstractClientPlayerFovMixin.java");
        assertTrue(source.contains("@Mixin(AbstractClientPlayer.class)"));
        assertTrue(source.contains("method = \"getFieldOfViewModifier()F\""),
                "must target the vanilla spyglass FOV modifier method");
        assertTrue(source.contains("@Constant(floatValue = 0.1F)"),
                "must swap the single 0.1F spyglass return");
        assertTrue(source.contains("require = 1") && source.contains("allow = 1"),
                "match counts must be pinned to exactly one constant");
        assertTrue(source.contains("SpyglassZoomState.modifierForLevel(SpyglassZoomState.level())"),
                "the handler must return the current zoom level's modifier");
        assertFalse(source.contains("static float dimblend"), "handler must be an instance method");

        Class<?> mixin = Class.forName("dimblend.spyglass.mixin.AbstractClientPlayerFovMixin");
        Method[] methods = mixin.getDeclaredMethods();
        assertEquals(1, methods.length, "mixin must declare exactly one handler");
        Method handler = methods[0];
        assertEquals(float.class, handler.getReturnType());
        assertEquals(1, handler.getParameterCount());
        assertEquals(float.class, handler.getParameterTypes()[0]);
        assertTrue(Modifier.isPrivate(handler.getModifiers()), "handler must be private");
        assertFalse(Modifier.isStatic(handler.getModifiers()), "handler must be an instance method");
        for (Field field : mixin.getDeclaredFields()) {
            assertTrue(Modifier.isPrivate(field.getModifiers()),
                    "mixin fields must be private: " + field.getName());
        }
    }

    private static String readMixinSource(String fileName) throws IOException {
        Path relative = Path.of("src/main/java/dimblend/spyglass/mixin", fileName);
        if (!Files.exists(relative)) {
            relative = Path.of("..").resolve(relative);
        }
        assertTrue(Files.exists(relative), "missing mixin source " + relative);
        return Files.readString(relative, StandardCharsets.UTF_8);
    }
}