package dimblend.blocks.compat.create.pullswitch;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

final class PullRingSwitchTiming {
    private static final int TAP_TICKS = 20;
    private static final int REPEAT_TAIL_TICKS = 10;

    private final Map<UUID, Hold> holds = new HashMap<>();

    void pull(UUID player, long now) {
        Hold previous = holds.get(player);
        if (previous == null || now >= previous.endTick()) {
            holds.put(player, new Hold(now, now + TAP_TICKS));
            return;
        }
        long first = previous.firstTick();
        holds.put(player, new Hold(first, Math.max(first + TAP_TICKS, now + REPEAT_TAIL_TICKS)));
    }

    int signalAt(long now) {
        for (Hold hold : holds.values()) {
            if (now < hold.endTick()) {
                return 15;
            }
        }
        return 0;
    }

    void prune(long now) {
        holds.values().removeIf(hold -> now >= hold.endTick());
    }

    void clear() {
        holds.clear();
    }

    private record Hold(long firstTick, long endTick) {
    }
}
