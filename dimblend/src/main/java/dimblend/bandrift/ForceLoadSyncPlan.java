package dimblend.bandrift;

import java.util.List;
import java.util.UUID;

/**
 * Pure decision logic for {@link ForceLoadedSableSync}: when is the force-loaded Sable id set worth
 * one packet? Kept free of Minecraft types so the cadence is unit-tested instead of playtested.
 *
 * <p>NeoForge loads payload classes on both sides and this module cannot depend on client classes,
 * so the whole "two triggers" data path starts here: the server collects the ids, this decides
 * whether they travel, the client stores them and the renderer reads a box from the client's own
 * sub-levels.</p>
 *
 * <h2>Three rules, in order</h2>
 * <ol>
 *   <li><b>Nothing to say.</b> Empty set on both sides: no packet. An idle world must be silent —
 *       the set is empty whenever no train is moving or occupied, which is most of the time.</li>
 *   <li><b>Rate limit.</b> At most one packet per {@link #INTERVAL_TICKS} (12 ticks, in the
 *       required 10–20 band). A change that lands mid-interval is not lost: the comparison is
 *       against the last <em>sent</em> set, so the next eligible tick picks it up.</li>
 *   <li><b>Change or heartbeat.</b> Send when the set differs from the last sent one, and also
 *       every {@link #HEARTBEAT_INTERVALS} intervals even when it does not.</li>
 * </ol>
 *
 * <p><b>Why the heartbeat.</b> A player who joins (or changes dimension) while a train is already
 * force-loaded starts with an empty client set. Nothing about the set will change for minutes, so a
 * change-only sync would leave that player's seam permanently closed to the train. The heartbeat is
 * 3 s at interval 12 — cheap (a handful of UUIDs) and it also repairs a dropped packet.</p>
 *
 * <p><b>Why a heartbeat and not a join hook.</b> A per-player "push the set to this player now"
 * would be the obvious alternative, but that needs a join/dimension event listener in the entry
 * class, which this change is not allowed to touch. The heartbeat costs one packet per player per
 * 3 s, which is a rounding error next to the chunk traffic it protects.</p>
 */
public final class ForceLoadSyncPlan {
    /** Ticks between two sync packets: inside the required 10–20 band, low enough to lead a 100 m/s train. */
    public static final int INTERVAL_TICKS = 12;
    /** Resend an unchanged set after this many intervals (3 s at {@link #INTERVAL_TICKS}). */
    public static final int HEARTBEAT_INTERVALS = 5;
    /** Sentinel for "this level has never sent a packet". */
    public static final long NEVER = Long.MIN_VALUE;

    private ForceLoadSyncPlan() {
    }

    /** {@code shouldSend} with the shipped interval. */
    public static boolean shouldSend(long nowTick, long lastSendTick, List<UUID> current, List<UUID> lastSent) {
        return shouldSend(nowTick, lastSendTick, current, lastSent, INTERVAL_TICKS);
    }

    /**
     * Whether this tick should broadcast {@code current}.
     *
     * @param nowTick      the level's game time
     * @param lastSendTick game time of the last broadcast, or {@link #NEVER}
     * @param current      the ids that are force-loaded right now
     * @param lastSent     the ids the last broadcast carried
     * @param intervalTicks minimum ticks between two packets; must be positive
     */
    public static boolean shouldSend(long nowTick, long lastSendTick, List<UUID> current, List<UUID> lastSent,
                                     int intervalTicks) {
        if (current == null || lastSent == null) {
            return false;
        }
        int interval = Math.max(1, intervalTicks);
        if (current.isEmpty() && lastSent.isEmpty()) {
            // Silent idle world: nothing ever needs clearing.
            return false;
        }
        if (lastSendTick == NEVER) {
            return true;
        }
        if (nowTick < lastSendTick) {
            // A new level (or a load that reset the clock) starts from a clean slate.
            return true;
        }
        long elapsed = nowTick - lastSendTick;
        if (elapsed < interval) {
            return false;
        }
        if (!current.equals(lastSent)) {
            return true;
        }
        return elapsed >= (long) interval * HEARTBEAT_INTERVALS;
    }
}
