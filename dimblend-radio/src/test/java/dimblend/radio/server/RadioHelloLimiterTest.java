package dimblend.radio.server;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.radio.net.RadioHelloPayload;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class RadioHelloLimiterTest {
    @Test
    void throttlesChangedReportsAndDeduplicatesIdenticalCatalogsPerConnection() {
        var limiter = new RadioHelloLimiter();
        var player = UUID.randomUUID();
        var other = UUID.randomUUID();
        var first = new RadioHelloPayload(Map.of(1, Map.of("a", 10.0)));
        var second = new RadioHelloPayload(Map.of(1, Map.of("a", 11.0)));
        long interval = RadioHelloLimiter.INTERVAL_NANOS;

        assertTrue(limiter.accept(player, first, 0));
        assertFalse(limiter.accept(player, second, interval - 1));
        assertTrue(limiter.accept(other, second, interval - 1));
        assertFalse(limiter.accept(player, new RadioHelloPayload(Map.of(1, Map.of("a", 10.0))), interval));
        assertFalse(limiter.accept(player, second, interval + 1));
        assertTrue(limiter.accept(player, second, 2 * interval));
        limiter.remove(player);
        assertTrue(limiter.accept(player, second, 2 * interval));
        limiter.clear();
        assertTrue(limiter.accept(other, second, 2 * interval));
    }
}
