package dimblend.experience.tuning.perf;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class PerfCheckServiceTest {
    @AfterEach
    void reset() {
        PerfCheckService.clear();
    }

    @Test
    void cooldownIsPerPlayerAndRejectedRequestsDoNotExtendIt() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        long twoSeconds = TimeUnit.SECONDS.toNanos(2);
        assertTrue(PerfCheckService.tryAcquire(first, 0));
        assertFalse(PerfCheckService.tryAcquire(first, twoSeconds - 1));
        assertTrue(PerfCheckService.tryAcquire(second, twoSeconds - 1));
        assertTrue(PerfCheckService.tryAcquire(first, twoSeconds));
    }

    @Test
    void logoutAndServerStopClearTheCooldown() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        assertTrue(PerfCheckService.tryAcquire(first, 0));
        assertTrue(PerfCheckService.tryAcquire(second, 0));
        PerfCheckService.forget(first);
        assertTrue(PerfCheckService.tryAcquire(first, 1));
        assertFalse(PerfCheckService.tryAcquire(second, 1));
        PerfCheckService.clear();
        assertTrue(PerfCheckService.tryAcquire(first, 2));
        assertTrue(PerfCheckService.tryAcquire(second, 2));
    }
}
