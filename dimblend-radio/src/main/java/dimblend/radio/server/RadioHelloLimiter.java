package dimblend.radio.server;

import com.google.common.hash.HashCode;
import com.google.common.hash.Hashing;
import dimblend.radio.net.RadioHelloPayload;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/** Applies a per-connection cooldown and remembers only the last catalog digest. */
final class RadioHelloLimiter {
    static final long INTERVAL_NANOS = TimeUnit.SECONDS.toNanos(2);
    private final Map<UUID, AcceptedHello> accepted = new HashMap<>();

    boolean accept(UUID playerId, RadioHelloPayload payload, long now) {
        AcceptedHello previous = accepted.get(playerId);
        if (previous != null && now - previous.receivedAt() < INTERVAL_NANOS) {
            return false;
        }
        HashCode digest = digest(payload);
        accepted.put(playerId, new AcceptedHello(now, digest));
        return previous == null || !previous.digest().equals(digest);
    }

    private static HashCode digest(RadioHelloPayload payload) {
        var hasher = Hashing.sha256().newHasher().putInt(payload.stations().size());
        payload.stations().entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(station -> {
            hasher.putInt(station.getKey()).putInt(station.getValue().size());
            station.getValue().entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(track ->
                    hasher.putInt(track.getKey().length()).putUnencodedChars(track.getKey())
                            .putDouble(track.getValue()));
        });
        return hasher.hash();
    }

    void remove(UUID playerId) {
        accepted.remove(playerId);
    }

    void clear() {
        accepted.clear();
    }

    private record AcceptedHello(long receivedAt, HashCode digest) {
    }
}
