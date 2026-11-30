package dimblend.dragonchase.chase;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;

/** The one-way victory transition and its durable write, before loot becomes accessible. */
final class ChaseSettlement {
    static boolean canSettle(boolean active, int settledGeneration) {
        return active && settledGeneration == 0;
    }

    static int nextGeneration(int generation) {
        return generation == Integer.MAX_VALUE ? generation : generation + 1;
    }

    @FunctionalInterface
    interface SnapshotWriter {
        void write(Path path) throws IOException;
    }

    static void writeCheckpoint(Path destination, SnapshotWriter snapshot) throws IOException {
        Files.createDirectories(destination.getParent());
        Path pending = Files.createTempFile(destination.getParent(), "dragon-chase-", ".tmp");
        try {
            snapshot.write(pending);
            try (FileChannel channel = FileChannel.open(pending, StandardOpenOption.WRITE)) {
                channel.force(true);
            }
            Files.move(pending, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(pending);
        }
    }

    private ChaseSettlement() {
    }
}
