package dimblend.experience.client.sable;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;
import dimblend.experience.audit.MixinSourceContractSupport;
import dimblend.experience.client.sable.SablePlayerDynamicLightController.Bounds;
import dimblend.experience.client.sable.SablePlayerDynamicLightController.Section;
import dimblend.experience.compat.connected.LinkedTransmitterDebugSettings;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class SablePlayerDynamicLightControllerTest {
    private static final int ORIGIN = 20_480_000;
    private static final int CHUNK = ORIGIN >> 4;
    private static final Bounds CAR = new Bounds(ORIGIN, 64, ORIGIN, ORIGIN + 63, 71, ORIGIN + 7);
    private final Object first = new Object();
    private final SablePlayerDynamicLightController<Object> mirror = new SablePlayerDynamicLightController<>();

    private void tick(double x, int light) {
        mirror.update(first, CAR, ORIGIN + x, 66, ORIGIN + 3, light);
    }

    private List<Section> drain() {
        var list = new ArrayList<Section>();
        assertEquals(mirror.dirty(), mirror.flush(list::add));
        assertFalse(mirror.dirty());
        return list;
    }

    @Test
    void noRebuildsWhileRidingEvenWithRoundingNoise() {
        tick(2, 14);
        assertEquals(List.of(new Section(CHUNK, 4, CHUNK)), drain());
        var original = mirror.sample();
        for (int i = 1; i <= 1200; i++) {
            double worldX = i * 1.75 + 2;
            tick(worldX - i * 1.75 + Math.sin(i) * 0.1, 14);
            assertSame(original, mirror.sample());
            assertFalse(mirror.dirty());
        }
    }

    @Test
    void movementRequiresBothThreeTicksAndAccumulatedDeadzone() {
        tick(2, 14);
        drain();
        tick(3, 14);
        tick(3, 14);
        assertFalse(mirror.dirty());
        tick(2.34, 14);
        assertFalse(mirror.dirty());
        tick(2.36, 14);
        assertEquals(ORIGIN + 2.36, mirror.sample().x());
        assertEquals(1, drain().size());
        tick(20, 14);
        tick(21, 14);
        assertFalse(mirror.dirty());
        tick(22, 14);
        assertTrue(mirror.dirty());
    }

    @Test
    void switchingAndBrightnessIgnoreThrottleAndPreviousSectionsAreRebuiltOnce() {
        tick(2, 14);
        drain();
        tick(2.01, 15);
        assertEquals(15, mirror.sample().light());
        assertEquals(1, drain().size());
        var next = new Bounds(ORIGIN + 4096, -16, ORIGIN, ORIGIN + 4100, -1, ORIGIN + 4);
        mirror.update(new Object(), next, ORIGIN + 4097, -0.25, ORIGIN + 1, 15);
        var changed = drain();
        assertEquals(2, changed.size());
        assertTrue(changed.contains(new Section(CHUNK, 4, CHUNK)));
        var other = new Section(CHUNK + 256, -1, CHUNK);
        assertTrue(changed.contains(other));
        mirror.clear();
        assertEquals(List.of(other), drain());
        assertNull(mirror.carriage());
        assertEquals(0, mirror.sample().light());
        mirror.clear();
        assertTrue(drain().isEmpty());
    }

    @Test
    void shortJumpMayBridgeMissingTrackingButNotDepartureOrRemoval() {
        tick(3, 12);
        for (int i = 0; i < 4; i++) {
            assertSame(first, mirror.resolve(null, true));
        }
        assertNull(mirror.resolve(null, true));
        assertSame(first, mirror.resolve(first, false));
        assertSame(first, mirror.resolve(null, true));
        assertNull(mirror.resolve(null, false));
        mirror.clear();
        assertNull(mirror.resolve(null, true));
    }

    @Test
    void extinguishDisembarkAndDisconnectClearBothPendingAndPreviouslyLitSections() {
        for (int action = 0; action < 3; action++) {
            tick(1, 14);
            drain();
            tick(62, 15);
            switch (action) {
                case 0 -> tick(62, 0);
                case 1 -> mirror.update(null, null, 0, 0, 0, 15);
                case 2 -> mirror.clear();
            }
            var dirty = drain();
            assertEquals(2, dirty.size());
            assertTrue(dirty.contains(new Section(CHUNK, 4, CHUNK)));
            assertTrue(dirty.contains(new Section(CHUNK + 3, 4, CHUNK)));
            assertEquals(0, mirror.sample().light());
            assertNull(mirror.carriage());
        }
    }

    @Test
    void clientToggleIsOnByDefaultAndLocalizedInTomlScreen() throws IOException {
        assertTrue(LinkedTransmitterDebugSettings.sablePlayerDynamicLight());
        for (String locale : List.of("en_us", "zh_cn")) {
            String language = MixinSourceContractSupport.readSource(
                    "src/main/resources/assets/dimblend_experience/lang/" + locale + ".json");
            var json = JsonParser.parseString(language).getAsJsonObject();
            String key = "dimblend_experience.configuration.sablePlayerDynamicLight";
            assertFalse(json.get(key).getAsString().isBlank());
            assertFalse(json.get(key + ".tooltip").getAsString().isBlank());
        }
    }
}
