package dimblend.purge;

import com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity;
import dev.ryanhcode.sable.api.block.BlockEntitySubLevelActor;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.neoforge.event.ForgeSablePostPhysicsTickEvent;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.plot.LevelPlot;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import dimblend.api.MinimumSpeedState;
import dimblend.api.NonCrewCarriages;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/**
 * Caps how fast an unpowered, force-loaded Sable train can drift along {@code X}.
 *
 * <p>Rapier runs several physics sub-steps per server tick and
 * {@code ForgeSablePostPhysicsTickEvent} fires inside that loop, so the expensive half of the
 * answer (which sub-levels may be braked this tick) is scanned once per {@code (dimension,
 * gameTime)} and every sub-step after the first only reads a live velocity and applies the delta.
 */
public final class UnpoweredTrainXSpeedCap {
    private static final int MAX_CONSIST_SIZE = 64;
    private static final Vector3dc ZERO_ANGULAR = new Vector3d();
    private static final UnpoweredTrainXSpeedCapRules.PerTickEligibility ELIGIBLE =
            new UnpoweredTrainXSpeedCapRules.PerTickEligibility();

    private UnpoweredTrainXSpeedCap() {
    }

    public static void register() {
        NeoForge.EVENT_BUS.addListener(UnpoweredTrainXSpeedCap::afterPhysics);
        // The lifecycle hooks live here instead of in DimBlend because this class names Sable and
        // Simurail types: it may only be loaded while both mods are present, which is exactly the
        // guard DimBlend#<init> already applies to register().
        NeoForge.EVENT_BUS.addListener(UnpoweredTrainXSpeedCap::onLevelUnload);
        NeoForge.EVENT_BUS.addListener(UnpoweredTrainXSpeedCap::onServerStopped);
    }

    /** Drops one dimension's memo when its level unloads; the same key {@code MinimumSpeedState} uses. */
    private static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) {
            ELIGIBLE.clear(level.dimension());
        }
    }

    /** Same reasoning as {@link MinimumSpeedState#clearAll()}: nothing survives into the next save. */
    private static void onServerStopped(ServerStoppedEvent ignored) {
        ELIGIBLE.clearAll();
    }

    private static void afterPhysics(ForgeSablePostPhysicsTickEvent event) {
        SubLevelPhysicsSystem physics = event.getPhysicsSystem();
        ServerLevel level = physics.getLevel();
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) {
            return;
        }
        Set<UUID> eligible = eligibleThisTick(level, container);
        if (eligible.isEmpty()) {
            return;
        }
        Vector3d velocity = new Vector3d();
        for (UUID id : eligible) {
            // Membership was proved during this tick's scan; the sub-level can still be gone by now
            // (tickPipelinePhysics runs processSubLevelRemovals on every sub-step).
            if (!(container.getSubLevel(id) instanceof ServerSubLevel car) || car.isRemoved()) {
                continue;
            }
            RigidBodyHandle handle = physics.getPhysicsHandle(car);
            if (handle == null || !handle.isValid()) {
                continue;
            }
            handle.getLinearVelocity(velocity);
            double floor = MinimumSpeedState.brakeFloor(level, id);
            // The bogey count is not re-scanned per sub-step: the tick scan already proved it is at
            // least MIN_PHYSICS_BOGEYS and that no bogey in the consist takes stress input, so those
            // arguments cannot cross their own gates here. Only the clamp and the live chase floor
            // still vary between sub-steps.
            double delta = UnpoweredTrainXSpeedCapRules.computeDeltaVx(
                    UnpoweredTrainXSpeedCapRules.MIN_PHYSICS_BOGEYS, false, true, false, floor, velocity.x);
            if (delta != 0.0D) {
                handle.addLinearAndAngularVelocity(new Vector3d(delta, 0, 0), ZERO_ANGULAR);
            }
        }
    }

    /** Scans the level once per server tick; every later sub-step of that tick reuses the result. */
    private static Set<UUID> eligibleThisTick(ServerLevel level, ServerSubLevelContainer container) {
        long gameTime = level.getGameTime();
        Set<UUID> cached = ELIGIBLE.get(level.dimension(), gameTime);
        if (cached != null) {
            return cached;
        }
        Set<UUID> eligible = evaluateEligible(level, container);
        ELIGIBLE.put(level.dimension(), gameTime, eligible);
        return eligible;
    }

    /**
     * The one expensive pass per tick: which force-loaded sub-levels may be capped right now.
     *
     * <p>Every consist is walked once even when several of its cars hold force-load tickets, so a
     * long train costs one BFS per tick instead of one per car per sub-step. A consist is dropped
     * whole as soon as any of its bogeys takes stress input, and one larger than
     * {@link #MAX_CONSIST_SIZE} cars is dropped as well: a train that big is never braked on a
     * guess, the same fail-open the coupler-only walk used.
     */
    private static Set<UUID> evaluateEligible(ServerLevel level, ServerSubLevelContainer container) {
        var forced = container.collectForceLoadedSubLevels();
        if (forced.isEmpty()) {
            return Set.of();
        }
        Set<UUID> eligible = new HashSet<>();
        Set<ServerSubLevel> visited = new HashSet<>();
        for (ServerSubLevel root : forced) {
            if (root == null || root.isRemoved() || root.getUniqueId() == null
                    || !isPlotReady(root.getPlot()) || !visited.add(root)) {
                continue;
            }
            Consist consist = scanConsist(root);
            visited.addAll(consist.seen);
            if (consist.truncated) {
                continue;
            }
            for (Member member : consist.members) {
                if (!forced.contains(member.car()) || !isCapShape(level, member.car())) {
                    continue;
                }
                // Any member in collectForceLoadedSubLevels() (direct ticket or Sable loading-dependency
                // expansion) with >= 4 bogeys qualifies when the whole coupled consist has no driven bogey.
                if (UnpoweredTrainXSpeedCapRules.isCapEligible(
                        member.bogeyCount(), consist.driven, true, false)) {
                    eligible.add(member.car().getUniqueId());
                }
            }
        }
        return eligible.isEmpty() ? Set.of() : eligible;
    }

    /** True once a plot has at least one loaded chunk and a non-empty bounding box. */
    private static boolean isPlotReady(LevelPlot plot) {
        return plot != null
                && !plot.getLoadedChunks().isEmpty()
                && plot.getBoundingBox() != null
                && !BoundingBox3i.EMPTY.equals(plot.getBoundingBox());
    }

    /** Gates that need nothing but the car itself: live ready plot and the nest exemption. */
    private static boolean isCapShape(ServerLevel level, ServerSubLevel car) {
        return !car.isRemoved()
                && car.getUniqueId() != null
                && isPlotReady(car.getPlot())
                && !NonCrewCarriages.isForceLoadProtected(level, car.getUniqueId());
    }

    /**
     * Walks the coupled consist from {@code root} and counts bogeys on the way.
     *
     * <p>Every {@link BlockEntitySubLevelActor} on a ready plot contributes its
     * {@code sable$getLoadingDependencies()} — Sable's own definition of "these sub-levels load and
     * unload together". For Simurail that is the automatic coupler's partner plus both coupled
     * bogey neighbours ({@code PhysicsBogeyBlockEntity#sable$getConnectionDependencies()}), so a
     * consist is walked through every link a driver can actually couple, not just couplers.
     * The iterable itself and each element are null-checked: the interface's default bodies return
     * {@code null} for actors that define no link at all (for example a gangway joint), and a
     * coupler can hand out a partner that has already unloaded.
     */
    private static Consist scanConsist(ServerSubLevel root) {
        Consist consist = new Consist();
        ArrayDeque<ServerSubLevel> pending = new ArrayDeque<>();
        consist.seen.add(root);
        pending.add(root);
        while (!pending.isEmpty()) {
            ServerSubLevel car = pending.remove();
            int bogeys = 0;
            LevelPlot plot = car.getPlot();
            if (isPlotReady(plot)) {
                for (BlockEntitySubLevelActor actor : plot.getBlockEntityActors()) {
                    if (actor == null || (actor instanceof BlockEntity blockEntity && blockEntity.isRemoved())) {
                        continue;
                    }
                    if (actor instanceof PhysicsBogeyBlockEntity bogey) {
                        if (UnpoweredTrainXSpeedCapRules.isBogeyReceivingStressInput(
                                false, bogey.getOptions().enabled, bogey.getSpeed())) {
                            consist.driven = true;
                        }
                        bogeys++;
                    }
                    Iterable<SubLevel> dependencies = actor.sable$getLoadingDependencies();
                    if (dependencies == null) {
                        continue;
                    }
                    for (SubLevel dependency : dependencies) {
                        if (!(dependency instanceof ServerSubLevel other) || other.isRemoved()
                                || !isPlotReady(other.getPlot()) || !consist.seen.add(other)) {
                            continue;
                        }
                        if (consist.seen.size() > MAX_CONSIST_SIZE) {
                            consist.truncated = true;
                            return consist;
                        }
                        pending.add(other);
                    }
                }
            }
            consist.members.add(new Member(car, bogeys));
        }
        return consist;
    }

    /** One sub-level of a consist and the physics bogeys counted on its plot this tick. */
    private record Member(ServerSubLevel car, int bogeyCount) {
    }

    /** A whole coupled group: every discovered/scanned member, drive state, and size cap state. */
    private static final class Consist {
        private final ObjectOpenHashSet<ServerSubLevel> seen = new ObjectOpenHashSet<>();
        private final List<Member> members = new ArrayList<>();
        private boolean driven;
        private boolean truncated;
    }
}
