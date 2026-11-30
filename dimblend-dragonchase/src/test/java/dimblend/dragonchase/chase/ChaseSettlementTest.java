package dimblend.dragonchase.chase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ChaseSettlementTest {
    @TempDir
    Path storage;

    @Test
    void victoryRequiresActiveUnsettledState() {
        assertTrue(ChaseSettlement.canSettle(true, 0));
        assertEquals(6, ChaseSettlement.nextGeneration(5));
        assertFalse(ChaseSettlement.canSettle(false, 5));
        assertFalse(ChaseSettlement.canSettle(true, 5));
        assertFalse(ChaseSettlement.canSettle(false, 0));
    }

    @Test
    void checkpointReplacesThePreviousSaveOnlyAfterTheNewSnapshotIsWritten() throws IOException {
        Path data = storage.resolve("chase.dat");
        ChaseSettlement.writeCheckpoint(data, file -> Files.writeString(file, "ACTIVE:5"));
        assertThrows(IOException.class, () -> ChaseSettlement.writeCheckpoint(data, file -> {
            Files.writeString(file, "partial");
            throw new IOException("interrupted write");
        }));
        assertEquals("ACTIVE:5", Files.readString(data));
        ChaseSettlement.writeCheckpoint(data, file -> Files.writeString(file, "WON:6"));
        assertEquals("WON:6", Files.readString(data));
        try (var files = Files.list(storage)) {
            assertEquals(1, files.count());
        }
    }
}
