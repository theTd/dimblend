package dimblend.spyglass.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class SpyglassSourceServiceTest {
    @BeforeEach
    @AfterEach
    void stop() {
        SpyglassServerService.onServerStopped(new ServerStoppedEvent(null));
    }

    @Test
    void revisionAdvancesForEveryAcceptedEditAndRestartsAfterShutdown() {
        assertEquals(0, SpyglassSourceService.revision());
        assertEquals(1, SpyglassSourceService.recordEdit());
        assertEquals(2, SpyglassSourceService.recordEdit());
        assertEquals(2, SpyglassSourceService.revision());
        stop();
        assertEquals(0, SpyglassSourceService.revision());
        assertEquals(1, SpyglassSourceService.recordEdit());
    }

    @Test
    void refreshRecipientsMustHaveOpenedTheCatalogAndStillBeOperators() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        assertFalse(SpyglassSourceService.isViewer(first, true));
        SpyglassSourceService.addViewer(first);
        SpyglassSourceService.addViewer(second);
        assertTrue(SpyglassSourceService.isViewer(first, true));
        assertTrue(SpyglassSourceService.isViewer(second, true));
        assertFalse(SpyglassSourceService.isViewer(second, false));
        SpyglassSourceService.removeViewer(first);
        assertFalse(SpyglassSourceService.isViewer(first, true));
        stop();
        assertFalse(SpyglassSourceService.isViewer(second, true));
    }
}
