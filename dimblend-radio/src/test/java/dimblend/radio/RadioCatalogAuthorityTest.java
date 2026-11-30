package dimblend.radio;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RadioCatalogAuthorityTest {
    @TempDir
    Path root;

    @BeforeEach
    @AfterEach
    void reset() {
        RadioCatalog.reset();
    }

    @Test
    void dedicatedLocalFilesOwnTrackSelectionAndDurationEvenWhenAnOperatorReports() throws Exception {
        byte[] bytes;
        try (var fixture = getClass().getResourceAsStream("/dimblend/radio/client/tone_2s_32k.mp3")) {
            bytes = fixture.readAllBytes();
        }
        String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        Path station = Files.createDirectory(root.resolve("1"));
        Files.write(station.resolve("track.mp3"), bytes);
        RadioCatalog.scanServerNow(root);
        long duration = RadioCatalog.lengthTicks(1, hash);
        assertTrue(duration >= 39 && duration <= 42);
        var hello = Map.of(1, Map.of(hash, 900.0, "injected", 12.0), 2, Map.of("injected", 12.0));
        for (boolean operator : new boolean[] {false, true}) {
            RadioCatalog.acceptHello(hello, true, false, operator);
            assertEquals(duration, RadioCatalog.lengthTicks(1, hash));
            assertFalse(RadioCatalog.isKnown(1, "injected"));
            assertFalse(RadioCatalog.hasTracks(2));
        }
    }

    @Test
    void emptyDedicatedCatalogAcceptsOnlyAnOperatorAfterScanCompletes() {
        var hello = Map.of(1, Map.of("track", 12.0));
        RadioCatalog.acceptHello(hello, true, false, true);
        assertFalse(RadioCatalog.hasTracks(1));
        RadioCatalog.scanServerNow(root);
        assertFalse(RadioCatalog.needsTrackRefresh(1, "empty"));
        RadioCatalog.acceptHello(hello, true, false, false);
        assertFalse(RadioCatalog.hasTracks(1));
        RadioCatalog.acceptHello(hello, true, false, true);
        assertTrue(RadioCatalog.needsTrackRefresh(1, "empty"));
        assertFalse(RadioCatalog.needsTrackRefresh(1, "track"));
        assertEquals(240, RadioCatalog.lengthTicks(1, "track"));
        RadioCatalog.acceptHello(Map.of(1, Map.of("track", 99.0)), true, false, false);
        assertEquals(240, RadioCatalog.lengthTicks(1, "track"));
    }

    @Test
    void integratedHostCanSupplyAndRefreshTheCatalog() {
        var hello = Map.of(1, Map.of("track", 10.0));
        RadioCatalog.acceptHello(hello, false, false, true);
        assertFalse(RadioCatalog.hasTracks(1));
        RadioCatalog.acceptHello(hello, false, true, false);
        assertTrue(RadioCatalog.isKnown(1, "track"));
        assertEquals(200, RadioCatalog.lengthTicks(1, "track"));
        RadioCatalog.acceptHello(Map.of(1, Map.of("next", 1.0)), false, true, true);
        assertFalse(RadioCatalog.isKnown(1, "track"));
        assertTrue(RadioCatalog.isKnown(1, "next"));
    }
}
