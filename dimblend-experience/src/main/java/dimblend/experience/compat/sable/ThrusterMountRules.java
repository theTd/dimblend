package dimblend.experience.compat.sable;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.IntSupplier;
import java.util.function.Supplier;
import java.util.function.ToIntBiFunction;
import net.minecraft.resources.ResourceLocation;

final class ThrusterMountRules {
    enum BlockScope { ALL_SIX, SURVIVAL_TWO }
    enum BogeyScope { SINGLE_SABLE, COUPLED_TRAIN }
    enum BreakCheck { RECOVERED, WAIT_FOR_TICKETS, BREAK }
    static final BlockScope ACTIVE_BLOCK_SCOPE = BlockScope.SURVIVAL_TWO;
    static final BogeyScope ACTIVE_BOGEY_SCOPE = BogeyScope.SINGLE_SABLE;
    static final int MIN_PHYSICS_BOGEYS = 4;
    static final boolean BREAK_EXISTING_ON_TICK = true;
    static final int INVALID_BREAK_GRACE_TICKS = 60;
    static final int CHECK_INTERVAL = 20;

    private ThrusterMountRules() {}

    static boolean restricted(BlockScope scope, ResourceLocation block) {
        return "createpropulsion".equals(block.getNamespace()) && switch (block.getPath()) {
            case "thruster", "ion_thruster" -> true;
            case "creative_thruster", "vector_thruster", "liquid_vector_thruster", "creative_vector_thruster"
                    -> scope == BlockScope.ALL_SIX;
            default -> false;
        };
    }

    static boolean allowed(boolean onSable, boolean forceLoaded, int bogeys) {
        return !onSable || (forceLoaded && bogeys >= MIN_PHYSICS_BOGEYS);
    }

    /** Sable's connected chain includes the root. Count each UUID once and stop at the threshold. */
    static <T> int count(BogeyScope scope, T root, Supplier<? extends Iterable<T>> chain,
                         Function<T, UUID> id, ToIntBiFunction<T, Integer> counter) {
        if (scope == BogeyScope.SINGLE_SABLE) {
            return counter.applyAsInt(root, MIN_PHYSICS_BOGEYS);
        }
        Set<UUID> seen = new HashSet<>();
        int count = 0;
        for (T member : chain.get()) {
            UUID uuid = id.apply(member);
            if (uuid != null && seen.add(uuid)) {
                count += counter.applyAsInt(member, MIN_PHYSICS_BOGEYS - count);
                if (count >= MIN_PHYSICS_BOGEYS) {
                    break;
                }
            }
        }
        return count;
    }

    /** One per level. All staggered checks in this window share one loading graph traversal. */
    static final class Window {
        private final Map<UUID, Boolean> verdicts = new HashMap<>();
        private Set<UUID> closure;
        private long sampledAt;

        Set<UUID> closure(long now, Supplier<Set<UUID>> snapshot) {
            if (closure == null || now < sampledAt || now - sampledAt >= CHECK_INTERVAL) {
                closure = snapshot.get();
                sampledAt = now;
                verdicts.clear();
            }
            return closure;
        }

        boolean allowed(long now, UUID body, Supplier<Set<UUID>> snapshot, IntSupplier bogeys) {
            closure(now, snapshot);
            return verdicts.computeIfAbsent(body, id -> ThrusterMountRules.allowed(true,
                    closure.contains(id), bogeys.getAsInt()));
        }

        boolean fresh(long now) {
            return closure != null && sampledAt == now;
        }

        BreakCheck confirm(long now, UUID id, int liveBogeys, Supplier<Set<UUID>> snapshot) {
            if (liveBogeys < MIN_PHYSICS_BOGEYS) {
                return BreakCheck.BREAK;
            }
            // A new ticket may have arrived since the cached refusal. Never break on stale absence.
            if (closure(now, snapshot).contains(id)) {
                return BreakCheck.RECOVERED;
            }
            return fresh(now) ? BreakCheck.BREAK : BreakCheck.WAIT_FOR_TICKETS;
        }
    }

    /** A replacement block, missed check (e.g. unloaded chunk), or recovery starts a new grace period. */
    static final class Grace {
        private long first;
        private long last;
        private Object owner;
        boolean waitingForTickets;

        boolean due(Object block, long now, boolean valid) {
            if (valid) {
                owner = null;
                return false;
            }
            if (owner != block || now < last || now - last > CHECK_INTERVAL) {
                first = now;
                owner = block;
                waitingForTickets = false;
            }
            last = now;
            return now - first >= INVALID_BREAK_GRACE_TICKS;
        }

        boolean expired(long now) {
            return owner == null || now - last > CHECK_INTERVAL;
        }
    }
}
