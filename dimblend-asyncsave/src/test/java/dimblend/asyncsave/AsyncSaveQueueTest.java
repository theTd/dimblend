package dimblend.asyncsave;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AsyncSaveQueueTest {
    @Test
    void runsSubmittedWrites() {
        AtomicInteger runs = new AtomicInteger();
        AsyncSaveQueue.submit(Path.of("a.dat"), runs::incrementAndGet);
        AsyncSaveQueue.drain();
        assertEquals(1, runs.get());
    }

    @Test
    void coalescesToLatestWritePerTarget() {
        List<String> writes = new ArrayList<>();
        // 用门闩挡住写线程，保证两份快照投递时第一份还排在队列里
        CountDownLatch gate = new CountDownLatch(1);
        AsyncSaveQueue.submit(Path.of("gate"), () -> gate.await());
        AsyncSaveQueue.submit(Path.of("b.dat"), () -> writes.add("old"));
        AsyncSaveQueue.submit(Path.of("b.dat"), () -> writes.add("new"));
        gate.countDown();
        AsyncSaveQueue.drain();
        assertEquals(List.of("new"), writes);
    }

    @Test
    void doesNotCoalesceAcrossTargets() {
        AtomicInteger runs = new AtomicInteger();
        CountDownLatch gate = new CountDownLatch(1);
        AsyncSaveQueue.submit(Path.of("gate2"), () -> gate.await());
        AsyncSaveQueue.submit(Path.of("c1.dat"), runs::incrementAndGet);
        AsyncSaveQueue.submit(Path.of("c2.dat"), runs::incrementAndGet);
        gate.countDown();
        AsyncSaveQueue.drain();
        assertEquals(2, runs.get());
    }

    @Test
    void keepsWritingAfterAFailure() {
        long before = AsyncSaveQueue.failureCount();
        long completedBefore = AsyncSaveQueue.completedCount();
        AtomicInteger runs = new AtomicInteger();
        AsyncSaveQueue.submit(Path.of("d.dat"), () -> {
            throw new IllegalStateException("boom");
        });
        AsyncSaveQueue.submit(Path.of("e.dat"), runs::incrementAndGet);
        var result = AsyncSaveQueue.drain();
        assertEquals(1, runs.get());
        assertTrue(result.reachedBarrier());
        assertEquals(before + 1, result.failureCount());
        assertEquals(completedBefore + 1, result.completedCount());
        assertEquals(result.failureCount(), AsyncSaveQueue.failureCount());
        assertEquals(result.lastFailureMessage(), AsyncSaveQueue.lastFailureMessage());
        assertNotNull(result.lastFailureMessage());
        assertTrue(result.lastFailureMessage().contains("d.dat"));
        assertTrue(result.lastFailureMessage().contains("boom"));
        assertEquals(0, AsyncSaveQueue.pendingCount());
    }

    @Test
    void countsFailureBeforeACompressedSnapshotCanBeWritten(@TempDir Path directory) throws Exception {
        Path nonDirectory = Files.createFile(directory.resolve("file"));
        long before = AsyncSaveQueue.failedWriteCount();
        AsyncSaveQueue.submitNbt(nonDirectory.resolve("level.dat"), nonDirectory.resolve("level.dat_old"),
                "level", new CompoundTag());
        AsyncSaveQueue.drain();
        assertEquals(before + 1, AsyncSaveQueue.failedWriteCount());
    }

    @Test
    void drainWaitsForInFlightWrites() throws InterruptedException {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch finish = new CountDownLatch(1);
        AtomicInteger done = new AtomicInteger();
        AsyncSaveQueue.submit(Path.of("f.dat"), () -> {
            started.countDown();
            finish.await();
            done.incrementAndGet();
        });
        assertTrue(started.await(10, TimeUnit.SECONDS));
        Thread drainer = new Thread(() -> {
            AsyncSaveQueue.drain();
            done.incrementAndGet();
        });
        drainer.start();
        Thread.sleep(100);
        assertEquals(0, done.get());
        finish.countDown();
        drainer.join(10000);
        assertEquals(2, done.get());
    }

    @Test
    void aRunningSnapshotFinishesBeforeTheNewestPendingSnapshot(@TempDir Path directory) throws Exception {
        Path target = directory.resolve("player.dat");
        List<String> writes = new ArrayList<>();
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AsyncSaveQueue.submit(target, () -> {
            started.countDown();
            if (!release.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("test writer was never released");
            }
            writes.add("running");
            Files.writeString(target, "running");
        });
        try {
            assertTrue(started.await(10, TimeUnit.SECONDS));
            AsyncSaveQueue.submit(target, () -> writes.add("superseded"));
            AsyncSaveQueue.submit(directory.resolve("unused").resolve("..").resolve("player.dat"), () -> {
                writes.add("latest");
                Files.writeString(target, "latest");
            });
            assertEquals(2, AsyncSaveQueue.pendingCount());
        } finally {
            release.countDown();
        }
        AsyncSaveQueue.drain();
        assertEquals("latest", Files.readString(target));
        assertEquals(List.of("running", "latest"), writes);
    }

    @Test
    void concurrentSubmissionCannotSupersedeTheSnapshotCoveredByAnEarlierDrain() throws Exception {
        Path target = Path.of("barrier.dat");
        long before = AsyncSaveQueue.completedCount();
        CountDownLatch releaseFirst = new CountDownLatch(1);
        CountDownLatch releaseLater = new CountDownLatch(1);
        List<String> writes = new ArrayList<>();
        AsyncSaveQueue.submit(Path.of("barrier-gate"), () -> releaseFirst.await(10, TimeUnit.SECONDS));
        AsyncSaveQueue.submit(target, () -> writes.add("before drain"));
        FutureTask<AsyncSaveQueue.DrainResult> firstDrain = new FutureTask<>(AsyncSaveQueue::drain);
        Thread drainer = new Thread(firstDrain);
        drainer.start();
        try {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (drainer.getState() != Thread.State.WAITING && System.nanoTime() < deadline) {
                Thread.sleep(1);
            }
            assertEquals(Thread.State.WAITING, drainer.getState());
            AsyncSaveQueue.submit(target, () -> {
                if (!releaseLater.await(10, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("second snapshot was never released");
                }
                writes.add("after drain");
            });
            releaseFirst.countDown();

            var result = firstDrain.get(5, TimeUnit.SECONDS);
            assertEquals(before + 2, result.completedCount());
            assertEquals(List.of("before drain"), writes);
        } finally {
            releaseFirst.countDown();
            releaseLater.countDown();
            AsyncSaveQueue.drain();
        }
        assertEquals(List.of("before drain", "after drain"), writes);
    }
}
