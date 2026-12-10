package dimblend.blocks.compat.create.pullswitch;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Per-player hold sessions of a pull ring switch.
 *
 * <p>Three budgets meet here. A tap always keeps the signal up for a full second ({@link #TAP_TICKS}). A repeat only
 * has to bridge the gap until the next one arrives ({@link #REPEAT_TAIL_TICKS}). An explicit release trims the tail of
 * a long hold down to {@link #RELEASE_TAIL_TICKS}.</p>
 *
 * <p><b>Why the repeat tail is 10 ticks and not 4.</b> The vanilla client re-sends a right click every
 * {@code rightClickDelay} ticks, which is exactly 4 ({@code Minecraft#rightClickDelay = 4}). The lease is checked with
 * {@code now >= endTick}, so a repeat landing on the deadline counts as a brand new tap and restarts the one-second
 * window: pulling for longer than a second would blink the signal off for a tick, clank the chain twice, and leave the
 * switch lit for almost a second after the player let go. Ten ticks swallow the 4-tick cadence with six ticks of
 * jitter to spare, and the client's zero-byte release packet is what provides the precise 0.2s tail.</p>
 */
final class PullRingSwitchTiming {
    /** A single pull stays on for a full second. */
    static final int TAP_TICKS = 20;
    /** Server-side keep-alive after a repeat: absorbs the vanilla 4-tick cadence and up to 6 ticks of jitter. */
    static final int REPEAT_TAIL_TICKS = 10;
    /** Client-confirmed release: the signal ends 0.20s after the player lets go. */
    static final int RELEASE_TAIL_TICKS = 4;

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

    /**
     * Ends the player's hold as if the last pull happened {@link #RELEASE_TAIL_TICKS} ago.
     *
     * <p>The deadline only ever moves backwards: the result is the earlier of the current deadline and
     * {@code max(first + TAP_TICKS, now + RELEASE_TAIL_TICKS)}. So a release never truncates the one-second floor of a
     * tap, never stretches a deadline a repeat already set, and never pushes one out further.</p>
     *
     * @return {@code true} when the session had already expired and was dropped, {@code false} when it was clamped
     */
    boolean release(UUID player, long now) {
        Hold previous = holds.get(player);
        if (previous == null) {
            return false;
        }
        if (now >= previous.endTick()) {
            holds.remove(player);
            return true;
        }
        long clampedEnd = Math.min(previous.endTick(),
                Math.max(previous.firstTick() + TAP_TICKS, now + RELEASE_TAIL_TICKS));
        holds.put(player, new Hold(previous.firstTick(), clampedEnd));
        return false;
    }

    int signalAt(long now) {
        for (Hold hold : holds.values()) {
            if (now < hold.endTick()) {
                return 15;
            }
        }
        return 0;
    }

    void prune(long now, Consumer<UUID> onRemoved) {
        // The callback may touch other maps, but never this one; an iterator keeps the removal itself CME-free.
        Iterator<Map.Entry<UUID, Hold>> iterator = holds.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<UUID, Hold> entry = iterator.next();
            if (now >= entry.getValue().endTick()) {
                iterator.remove();
                onRemoved.accept(entry.getKey());
            }
        }
    }

    void prune(long now) {
        prune(now, player -> {
        });
    }

    void clear(Consumer<UUID> onRemoved) {
        for (UUID player : holds.keySet()) {
            onRemoved.accept(player);
        }
        holds.clear();
    }

    void clear() {
        clear(player -> {
        });
    }

    private record Hold(long firstTick, long endTick) {
    }
}
