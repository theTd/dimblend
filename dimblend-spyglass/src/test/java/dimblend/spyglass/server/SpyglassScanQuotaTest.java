package dimblend.spyglass.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.server.MinecraftServer;
import org.junit.jupiter.api.Test;

class SpyglassScanQuotaTest {
    @Test
    void tenPlayersShareOneBackgroundScanSlot() throws Exception {
        var executor = sessionExecutor();
        var firstStarted = new CountDownLatch(1);
        var releaseFirst = new CountDownLatch(1);
        var complete = new CountDownLatch(10);
        var active = new AtomicInteger();
        var peak = new AtomicInteger();
        try {
            executor.execute(() -> {
                peak.accumulateAndGet(active.incrementAndGet(), Math::max);
                firstStarted.countDown();
                try {
                    releaseFirst.await();
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                } finally {
                    active.decrementAndGet();
                    complete.countDown();
                }
            });
            assertTrue(firstStarted.await(5, TimeUnit.SECONDS));
            for (int player = 1; player < 10; player++) {
                executor.execute(() -> {
                    peak.accumulateAndGet(active.incrementAndGet(), Math::max);
                    active.decrementAndGet();
                    complete.countDown();
                });
            }
            assertEquals(9, executor.getQueue().size());
            assertEquals(1, executor.getActiveCount());
            assertEquals(SpyglassServerService.MAX_CONCURRENT_SCANS, executor.getMaximumPoolSize());
            releaseFirst.countDown();
            assertTrue(complete.await(5, TimeUnit.SECONDS));
            assertEquals(1, peak.get());
        } finally {
            releaseFirst.countDown();
            executor.shutdownNow();
        }
    }

    private static ThreadPoolExecutor sessionExecutor() throws ReflectiveOperationException {
        var sessionType = SpyglassServerService.class.getDeclaredField("current").getType();
        var constructor = sessionType.getDeclaredConstructor(MinecraftServer.class);
        constructor.setAccessible(true);
        var field = sessionType.getDeclaredField("executor");
        field.setAccessible(true);
        return (ThreadPoolExecutor) field.get(constructor.newInstance((MinecraftServer) null));
    }
}
