package dimblend.server;

import javax.annotation.Nullable;

/**
 * Pure state machine for dedicated-server empty pause ({@code pause-when-empty-seconds}).
 *
 * <p>Tracks consecutive empty ticks when no real players are online and the server is not
 * running a {@code /tick sprint}. Uses {@code long} tick counters so large configured values
 * (up to {@link Integer#MAX_VALUE} seconds) cannot overflow.
 */
public final class EmptyServerPauseState {
    /** Exact MC 1.21.2+ {@code server.properties} key. */
    public static final String PROPERTY_KEY = "pause-when-empty-seconds";
    /** Default delay in seconds before pausing an empty dedicated server. */
    public static final int DEFAULT_PAUSE_SECONDS = 60;
    /** Vanilla nominal tick rate used to convert seconds to ticks. */
    public static final int TICKS_PER_SECOND = 20;

    public enum Action {
        /** Normal server tick; was not paused. */
        RUN_NORMAL,
        /** Leaving paused state on this tick; run resume hooks, then normal server tick. */
        RESUME_AND_RUN,
        /** Crossing threshold on this tick; save/log/pause housekeeping, then skip world tick. */
        ENTER_PAUSE,
        /** Remaining paused; run minimal housekeeping, then skip world tick. */
        STAY_PAUSED
    }

    public record Snapshot(
            boolean paused,
            int configuredSeconds,
            @Nullable Integer overrideSeconds,
            int effectiveSeconds,
            long emptyTicks,
            long thresholdTicks,
            int playerCount,
            boolean sprinting
    ) {
        public String stateLabel() {
            if (this.paused) {
                return "paused";
            }
            if (this.effectiveSeconds <= 0) {
                return "disabled";
            }
            if (this.sprinting) {
                return "sprinting";
            }
            if (this.playerCount > 0) {
                return "idle";
            }
            return "counting";
        }
    }

    private long emptyTicks;
    private boolean paused;
    @Nullable
    private Integer overrideSeconds;

    /** Returns the active threshold in seconds ({@code <= 0} means disabled). */
    public int effectiveSeconds(int configuredSeconds) {
        Integer override = this.overrideSeconds;
        return override != null ? override : configuredSeconds;
    }

    /** Converts a threshold in seconds to ticks, or {@code 0} when disabled. */
    public static long thresholdTicks(int seconds) {
        return seconds <= 0 ? 0L : (long) seconds * TICKS_PER_SECOND;
    }

    public boolean isPaused() {
        return this.paused;
    }

    public long emptyTicks() {
        return this.emptyTicks;
    }

    @Nullable
    public Integer overrideSeconds() {
        return this.overrideSeconds;
    }

    /**
     * Sets a runtime override ({@code null} restores {@code server.properties};
     * {@code <= 0} disables empty pause until changed or server restart).
     */
    public void setOverrideSeconds(@Nullable Integer seconds) {
        if (seconds != null && seconds < 0) {
            this.overrideSeconds = 0;
        } else {
            this.overrideSeconds = seconds;
        }
    }

    /**
     * Resets the empty-tick counter whenever a real player finishes login, restarting the full
     * delay even if that player disconnects before the next server tick. Does not clear
     * {@link #paused}: leaving pause must flow through {@link #step} so resume hooks always run.
     */
    public void onPlayerLoggedIn() {
        this.emptyTicks = 0L;
    }

    /** Resets all state (including runtime override) between server lifecycles. */
    public void reset() {
        this.emptyTicks = 0L;
        this.paused = false;
        this.overrideSeconds = null;
    }

    /**
     * Evaluates one tick-loop iteration on a dedicated server.
     *
     * @param configuredSeconds value from {@code server.properties} ({@code <= 0} disables)
     * @param playerCount number of real online players ({@code PlayerList#getPlayerCount()})
     * @param sprinting whether {@code ServerTickRateManager#isSprinting()} is active
     */
    public Action step(int configuredSeconds, int playerCount, boolean sprinting) {
        int effective = this.effectiveSeconds(configuredSeconds);
        long threshold = thresholdTicks(effective);
        if (threshold <= 0L || playerCount > 0 || sprinting) {
            this.emptyTicks = 0L;
            if (this.paused) {
                this.paused = false;
                return Action.RESUME_AND_RUN;
            }
            return Action.RUN_NORMAL;
        }

        if (this.paused) {
            if (this.emptyTicks < threshold) {
                // Admin raised the threshold above the elapsed empty time while paused:
                // resume and continue counting toward the new threshold.
                this.paused = false;
                return Action.RESUME_AND_RUN;
            }
            return Action.STAY_PAUSED;
        }

        this.emptyTicks++;
        if (this.emptyTicks >= threshold) {
            this.paused = true;
            return Action.ENTER_PAUSE;
        }
        return Action.RUN_NORMAL;
    }

    /** Returns true if a paused server will leave pause on its next loop iteration. */
    public boolean willResumeNextTick(int configuredSeconds, int playerCount, boolean sprinting) {
        if (!this.paused) {
            return false;
        }
        int effective = this.effectiveSeconds(configuredSeconds);
        long threshold = thresholdTicks(effective);
        return threshold <= 0L || playerCount > 0 || sprinting || this.emptyTicks < threshold;
    }

    /**
     * Reports whether {@code MinecraftServer#isPaused()} should return {@code true}.
     * Yields to an active {@code /tick sprint} so {@code MinecraftServer#runServer()} enters
     * sprint scheduling immediately without spending an extra normal tick before sprinting.
     */
    public boolean isPausedForTickLoop(boolean sprinting) {
        return this.paused && !sprinting;
    }

    public Snapshot snapshot(int configuredSeconds, int playerCount, boolean sprinting) {
        int effective = this.effectiveSeconds(configuredSeconds);
        return new Snapshot(
                this.paused,
                configuredSeconds,
                this.overrideSeconds,
                effective,
                this.emptyTicks,
                thresholdTicks(effective),
                playerCount,
                sprinting
        );
    }
}
