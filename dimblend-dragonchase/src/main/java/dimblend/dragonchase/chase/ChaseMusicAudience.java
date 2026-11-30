package dimblend.dragonchase.chase;

import dimblend.dragonchase.music.ChaseMusicPhase;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiConsumer;

/** Server-thread record of what each connection was sent. Wire IDLE represents silence. */
final class ChaseMusicAudience {
    record State(ChaseMusicPhase phase, int track) {
        static final State NONE = new State(ChaseMusicPhase.IDLE, -1);

        State within(boolean included) {
            return included ? this : NONE;
        }
    }

    private final Map<UUID, State> lastSent = new HashMap<>();

    State previous(UUID player) {
        return lastSent.get(player);
    }

    boolean update(UUID player, State next) {
        return !next.equals(lastSent.put(player, next));
    }

    void forget(UUID player) {
        lastSent.remove(player);
    }

    void clear() {
        lastSent.clear();
    }

    void drain(BiConsumer<UUID, State> reset) {
        lastSent.forEach((player, state) -> {
            if (!State.NONE.equals(state)) {
                reset.accept(player, State.NONE);
            }
        });
        clear();
    }
}
