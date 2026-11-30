package dimblend.radio.server;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

/** Server-thread state for opening and editing the per-jukebox tuning screen. */
final class RadioTuneSessions {
    static final int REQUEST_INTERVAL_TICKS = 10;
    static final int SESSION_TTL_TICKS = 20 * 120;

    private final Map<UUID, Integer> lastRequest = new HashMap<>();
    private final Map<UUID, Session> sessions = new HashMap<>();

    boolean acceptRequest(UUID player, int now) {
        Integer previous = lastRequest.get(player);
        if (previous != null && now - previous < REQUEST_INTERVAL_TICKS) {
            return false;
        }
        lastRequest.put(player, now);
        return true;
    }

    void open(UUID player, ResourceKey<Level> dimension, BlockPos pos, int now, int volume) {
        sessions.put(player, new Session(dimension, pos.immutable(), now, volume));
    }

    Session get(UUID player, ResourceKey<Level> dimension, BlockPos pos, int now) {
        Session session = sessions.get(player);
        if (session == null || !session.dimension().equals(dimension) || !session.pos().equals(pos)
                || now - session.openedAtTick() >= SESSION_TTL_TICKS) {
            return null;
        }
        return session;
    }

    void updateVolume(UUID player, Session session, int volume) {
        sessions.put(player, new Session(session.dimension(), session.pos(), session.openedAtTick(), volume));
    }

    void close(UUID player) {
        sessions.remove(player);
    }

    void remove(UUID player) {
        close(player);
        lastRequest.remove(player);
    }

    void clear() {
        sessions.clear();
        lastRequest.clear();
    }

    record Session(ResourceKey<Level> dimension, BlockPos pos, int openedAtTick, int volume) {
    }
}
