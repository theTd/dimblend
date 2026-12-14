package dimblend.purge;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

/**
 * Pure gates behind {@link UnpoweredTrainXSpeedCap}, plus the per-tick memo that decides how often
 * they are evaluated.
 *
 * <p>Nothing here touches Sable / Simurail types: the caller hands in plain numbers and flags, so
 * the unit tests can load this class without those jars (same discipline as
 * {@code SableStructureProtectionRules}).
 */
final class UnpoweredTrainXSpeedCapRules {
    static final double MAX_UNPOWERED_X_SPEED = 1.0D;
    static final int MIN_PHYSICS_BOGEYS = SableStructureProtectionRules.MIN_STRUCTURE_PHYSICS_BOGEYS;
    static final float SPEED_EPSILON = 1.0E-4F;

    private UnpoweredTrainXSpeedCapRules() {
    }

    static boolean isBogeyReceivingStressInput(boolean removed, boolean enabled, float speed) {
        return !removed && enabled && Float.isFinite(speed) && Math.abs(speed) > SPEED_EPSILON;
    }

    /**
     * Every gate that does not depend on the current velocity, and therefore answers the same
     * thing for every physics sub-step of one server tick: the car must be force-loaded, must not
     * be a nest-exempt carriage, must carry {@link #MIN_PHYSICS_BOGEYS} unremoved physics bogeys,
     * and no bogey anywhere in its coupled consist may take stress input.
     */
    static boolean isCapEligible(int bogeyCount, boolean anyConsistBogeyDriven, boolean forceLoaded,
                                 boolean exemptNest) {
        return forceLoaded && !exemptNest && bogeyCount >= MIN_PHYSICS_BOGEYS && !anyConsistBogeyDriven;
    }

    static double computeDeltaVx(int bogeyCount, boolean anyConsistBogeyDriven, boolean forceLoaded,
                                 boolean exemptNest, double brakeFloorPositiveX, double currentVx) {
        if (!isCapEligible(bogeyCount, anyConsistBogeyDriven, forceLoaded, exemptNest)
                || !Double.isFinite(currentVx)) {
            return 0.0D;
        }
        double maxPos = Double.isFinite(brakeFloorPositiveX)
                ? Math.max(MAX_UNPOWERED_X_SPEED, brakeFloorPositiveX) : MAX_UNPOWERED_X_SPEED;
        if (currentVx > maxPos) {
            return maxPos - currentVx;
        }
        return currentVx < -MAX_UNPOWERED_X_SPEED ? -MAX_UNPOWERED_X_SPEED - currentVx : 0.0D;
    }

    /**
     * Per-dimension, per-{@code gameTime} memo of the sub-levels {@link UnpoweredTrainXSpeedCap}
     * may brake.
     *
     * <p>Rapier completes several physics sub-steps per server tick and
     * {@code ForgeSablePostPhysicsTickEvent} fires inside that loop
     * ({@code SubLevelPhysicsSystem#tickPipelinePhysics}), while the expensive half of the answer —
     * {@code ServerSubLevelContainer#collectForceLoadedSubLevels()} (one
     * {@code SubLevelHelper.getLoadingDependencyChain} with its {@code getAllIntersecting} and
     * {@code ObjectOpenHashSet} allocations per ticketed sub-level), the per-actor bogey scan and
     * the consist BFS — is tick-scoped, not sub-step-scoped. Sub-steps 2..N of one tick reuse this
     * entry, so they only read a live velocity and apply the delta.
     *
     * <p>Only a dimension key, a tick stamp and sub-level UUIDs are stored: no {@code ServerLevel}
     * and no {@code ServerSubLevel} reference can survive here, so an unloaded world cannot be
     * pinned. Callers drop the entry on {@code LevelEvent.Unload} and the whole map on
     * {@code ServerStoppedEvent}, mirroring {@code MinimumSpeedState}.
     */
    static final class PerTickEligibility {
        private final Map<ResourceKey<Level>, Entry> byDimension = new ConcurrentHashMap<>();

        /** This tick's memo, or {@code null} when {@code gameTime} has not been scanned yet. */
        Set<UUID> get(ResourceKey<Level> dimension, long gameTime) {
            if (dimension == null) {
                return null;
            }
            Entry entry = this.byDimension.get(dimension);
            return entry != null && entry.gameTime() == gameTime ? entry.eligible() : null;
        }

        /** Memoizes {@code eligible} as this tick's answer for {@code dimension}. */
        void put(ResourceKey<Level> dimension, long gameTime, Set<UUID> eligible) {
            if (dimension != null) {
                this.byDimension.put(dimension, new Entry(gameTime, Set.copyOf(eligible)));
            }
        }

        /** Forgets one dimension; used when its level unloads. */
        void clear(ResourceKey<Level> dimension) {
            if (dimension != null) {
                this.byDimension.remove(dimension);
            }
        }

        /** Forgets everything; used when the server stops so a new save cannot inherit stale sets. */
        void clearAll() {
            this.byDimension.clear();
        }

        private record Entry(long gameTime, Set<UUID> eligible) {
        }
    }
}
