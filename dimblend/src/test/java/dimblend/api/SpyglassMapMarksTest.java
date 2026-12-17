package dimblend.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class SpyglassMapMarksTest {

    @AfterEach
    void dropProvider() {
        SpyglassMapMarks.reset();
    }

    @Test
    void noProviderMeansNoMarkers() {
        assertTrue(SpyglassMapMarks.query(null, -100, 100, -100, 100).isEmpty());
        assertTrue(SpyglassMapMarks.query(null, 10, 0, -100, 100).isEmpty());
        assertTrue(SpyglassMapMarks.query(null, -100, 100, 10, 0).isEmpty());
    }

    @Test
    void providerAnswersAndResetDropsIt() {
        SpyglassMapMarks.Marker marker = new SpyglassMapMarks.Marker("minecraft:village@1,2", 40, -40, true);
        SpyglassMapMarks.install((level, minX, maxX, minZ, maxZ) -> List.of(marker));
        assertEquals(List.of(marker), SpyglassMapMarks.query(null, 0, 100, -100, 0));

        SpyglassMapMarks.install(null);
        assertTrue(SpyglassMapMarks.query(null, 0, 100, -100, 0).isEmpty(), "install(null) removes the provider");
    }

    @Test
    void providerWithoutAnAnswerMeansNoMarkers() {
        SpyglassMapMarks.install((level, minX, maxX, minZ, maxZ) -> null);
        assertTrue(SpyglassMapMarks.query(null, 0, 100, -100, 0).isEmpty());
    }

    @Test
    void invertedBoundsNeverReachTheProvider() {
        SpyglassMapMarks.install((level, minX, maxX, minZ, maxZ) -> {
            throw new AssertionError("provider must not be queried for an inverted box");
        });
        assertTrue(SpyglassMapMarks.query(null, 5, 4, 0, 10).isEmpty());
        assertTrue(SpyglassMapMarks.query(null, 0, 10, 5, 4).isEmpty());
    }
}