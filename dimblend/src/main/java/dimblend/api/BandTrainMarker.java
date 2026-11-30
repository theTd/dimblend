package dimblend.api;

import org.jetbrains.annotations.Nullable;
import java.util.Set;
import java.util.UUID;

/**
 * Lets another mod take over the region progress bar's train marker (the "white line").
 *
 * <p>While an override applies to a player, the server reports {@link Marker#centerX()} as their
 * marker position instead of the locator's own pick, and the client
 * draws it red when {@link Marker#alert()} is true. Clearing the override restores the normal
 * locator on the next sync.
 *
 * <p>Server-thread only. Requirement: dimblend-dragonchase/docs/requirements.md §3.3.
 */
public final class BandTrainMarker {
    /** The marker to show: a world block X and whether to draw it as an alert (red). */
    public record Marker(double centerX, boolean alert) {
    }

    public record ScopedMarker(Marker marker, double minX, double maxX, @Nullable Set<UUID> participants) {
        public ScopedMarker {
            participants = participants == null ? null : Set.copyOf(participants);
        }

        public boolean appliesTo(UUID playerId, double playerX) {
            if (participants != null && playerId != null && participants.contains(playerId)) {
                return true;
            }
            return Double.isFinite(minX) && Double.isFinite(maxX) && playerX >= minX && playerX <= maxX;
        }
    }

    private static volatile Marker override;
    private static volatile ScopedMarker scopedOverride;

    public static void setOverride(@Nullable Marker marker) {
        override = marker;
        scopedOverride = null;
    }

    public static void setScopedOverride(@Nullable ScopedMarker scoped) {
        scopedOverride = scoped;
        if (scoped != null) {
            override = null;
        }
    }

    @Nullable
    public static ScopedMarker scopedOverride() {
        return scopedOverride;
    }

    @Nullable
    public static Marker overrideFor(UUID playerId, double playerX) {
        ScopedMarker scoped = scopedOverride;
        return scoped == null ? override : scoped.appliesTo(playerId, playerX) ? scoped.marker() : null;
    }

    /**
     * Drops the override. Called when the server stops: the field is static, so a marker left by
     * a chase must not survive into the next world (where the red line would point at a nest
     * that no longer exists).
     */
    public static void clear() {
        override = null;
        scopedOverride = null;
    }

    @Nullable
    public static Marker override() {
        return override;
    }

    private BandTrainMarker() {
    }
}
