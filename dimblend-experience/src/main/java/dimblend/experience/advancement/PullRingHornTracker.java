package dimblend.experience.advancement;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.server.MinecraftServer;

/** Accessed on the server thread. Server instances keep independent tick counts. */
public final class PullRingHornTracker {
    static final int MAX_PLAYERS = 1024;
    private static final Map<MinecraftServer, PullRingHornTracker> SERVERS = new WeakHashMap<>();

    private final LinkedHashMap<UUID, Long> lastPullTick = new LinkedHashMap<>();

    public static PullRingHornTracker forServer(MinecraftServer server) {
        synchronized (SERVERS) {
            return SERVERS.computeIfAbsent(server, unused -> new PullRingHornTracker());
        }
    }

    public void recordPull(UUID playerId, long gameTime) {
        // Keep insertion order aligned with the most recent pull for each player.
        lastPullTick.remove(playerId);
        lastPullTick.put(playerId, gameTime);
        if (lastPullTick.size() > MAX_PLAYERS) {
            lastPullTick.pollFirstEntry();
        }
    }

    public boolean wasPulledRecently(UUID playerId, long nowTick, long windowTicks) {
        Long pulledAt = lastPullTick.get(playerId);
        if (pulledAt == null || nowTick < pulledAt) {
            return false;
        }
        long elapsed = nowTick - pulledAt;
        return elapsed >= 0L && elapsed <= windowTicks;
    }

    int size() {
        return lastPullTick.size();
    }
}
