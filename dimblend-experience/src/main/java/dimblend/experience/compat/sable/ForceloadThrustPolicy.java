package dimblend.experience.compat.sable;

import dev.ryanhcode.sable.api.SubLevelHelper;
import dev.ryanhcode.sable.api.physics.force.ForceGroups;
import dev.ryanhcode.sable.api.physics.force.QueuedForceGroup;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.neoforge.event.ForgeSablePostPhysicsTickEvent;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;

/** Receiver-side suppression, including nozzle rays that only add to a target's force total. */
public final class ForceloadThrustPolicy {
    enum Membership { CONNECTED_CHAIN, FORCE_LOADED_CLOSURE }
    static final Membership MEMBERSHIP = Membership.FORCE_LOADED_CLOSURE;
    private static final StepCache<ServerLevel> CACHE = new StepCache<>();

    private ForceloadThrustPolicy() {}

    public static void register() {
        // Sable publishes this after every applyQueuedForces loop, including multiple substeps per tick.
        NeoForge.EVENT_BUS.addListener((ForgeSablePostPhysicsTickEvent event) ->
                CACHE.endStep(event.getPhysicsSystem().getLevel()));
        NeoForge.EVENT_BUS.addListener((LevelEvent.Unload event) -> {
            if (event.getLevel() instanceof ServerLevel level) {
                CACHE.endStep(level);
            }
        });
        NeoForge.EVENT_BUS.addListener((ServerStoppingEvent event) -> CACHE.clear());
    }

    public static void suppressAllPropulsion(ServerSubLevel body) {
        var groups = body.getQueuedForceGroups();
        if (groups == null) {
            return;
        }
        var propulsion = groups.get(ForceGroups.PROPULSION.get());
        if (propulsion != null) {
            boolean blocked = CACHE.blocked(body.getLevel(), body.getUniqueId(), ForceloadThrustPolicy::snapshot);
            filterPropulsion(propulsion, blocked);
        }
    }

    static void filterPropulsion(QueuedForceGroup propulsion, boolean blocked) {
        // ALL_PROPULSION_GROUP includes spray recoil. Keep all other groups in the normal pipeline.
        if (blocked) {
            propulsion.reset();
        }
    }

    private static Set<UUID> snapshot(ServerLevel level) {
        var container = SubLevelContainer.getContainer(level);
        if (container == null) {
            return Set.of();
        }
        return members(MEMBERSHIP, container.collectForceLoadTickets().keySet(),
                SubLevelHelper::getConnectedChain, container::collectForceLoadedSubLevels, SubLevel::getUniqueId);
    }

    static <T> Set<UUID> members(Membership mode, Iterable<? extends T> roots,
                                 Function<T, ? extends Iterable<? extends T>> chain,
                                 Supplier<? extends Iterable<? extends T>> closure, Function<T, UUID> id) {
        Set<UUID> blocked = new HashSet<>();
        if (mode == Membership.FORCE_LOADED_CLOSURE) {
            for (T body : closure.get()) {
                UUID bodyId = id.apply(body);
                if (bodyId != null) {
                    blocked.add(bodyId);
                }
            }
        } else {
            for (T root : roots) {
                // getConnectedChain includes the root and recursively visits all its dependencies.
                UUID rootId = id.apply(root);
                if (rootId == null || blocked.add(rootId)) {
                    for (T body : chain.apply(root)) {
                        UUID bodyId = id.apply(body);
                        if (bodyId != null) {
                            blocked.add(bodyId);
                        }
                    }
                }
            }
        }
        return blocked;
    }

    /** Server thread only. A level with no propulsion group never walks the graph. */
    static final class StepCache<L> {
        private final Map<L, Set<UUID>> byLevel = new IdentityHashMap<>();

        boolean blocked(L level, UUID id, Function<L, Set<UUID>> snapshot) {
            return id != null && byLevel.computeIfAbsent(level, snapshot).contains(id);
        }

        void endStep(L level) {
            byLevel.remove(level);
        }

        void clear() {
            byLevel.clear();
        }
    }
}
