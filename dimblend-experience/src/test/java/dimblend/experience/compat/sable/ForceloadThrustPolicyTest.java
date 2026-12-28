package dimblend.experience.compat.sable;

import static dimblend.experience.compat.sable.ForceloadThrustPolicy.*;
import static org.junit.jupiter.api.Assertions.*;

import dev.ryanhcode.sable.api.physics.force.QueuedForceGroup;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.junit.jupiter.api.Test;

class ForceloadThrustPolicyTest {
    private final UUID root = UUID.randomUUID();
    private final UUID carriage = UUID.randomUUID();
    private final UUID intersecting = UUID.randomUUID();
    private final UUID detached = UUID.randomUUID();

    @Test
    void connectedChainIsAnExplicitAlternative() {
        var calls = new AtomicInteger();
        var blocked = members(Membership.CONNECTED_CHAIN, List.of(root, carriage), id -> {
            calls.incrementAndGet();
            return List.of(root, carriage);
        }, () -> fail("AABB loading closure must not be requested"), Function.identity());
        assertEquals(Set.of(root, carriage), blocked);
        assertEquals(1, calls.get());
        assertFalse(blocked.contains(intersecting));
        assertFalse(blocked.contains(detached));
    }

    @Test
    void forceLoadedClosureIsActive() {
        assertEquals(Membership.FORCE_LOADED_CLOSURE, MEMBERSHIP);
        var blocked = members(MEMBERSHIP, List.of(root),
                id -> fail("must not walk actor graph"), () -> List.of(root, carriage, intersecting),
                Function.identity());
        assertEquals(Set.of(root, carriage, intersecting), blocked);
        assertFalse(blocked.contains(detached));
    }

    @Test
    void unidentifiedBodiesAreNotBlocked() {
        var bodies = List.of(root, detached);
        for (var mode : Membership.values()) {
            assertEquals(Set.of(root), members(mode, bodies, id -> bodies, () -> bodies,
                    id -> id.equals(detached) ? null : id));
        }
        assertFalse(new StepCache<>().blocked(new Object(), null, level -> fail("unexpected snapshot")));
    }

    @Test
    void blockedReceiverLosesLinearAngularAndDiagramEntriesTogether() {
        var group = new QueuedForceGroup(null);
        var linear = new Vector3d(3, 0, 0);
        var torque = new Vector3d(0, 4, 0);
        var total = group.getForceTotal();
        total.applyLinearAndAngularImpulse(linear, torque);
        group.getRecordedPointForces().add(new QueuedForceGroup.PointForce(new Vector3d(), linear));
        filterPropulsion(group, false, true, List.of());
        assertEquals(linear, total.getLocalForce());
        assertEquals(torque, total.getLocalTorque());
        assertEquals(1, group.getRecordedPointForces().size());
        filterPropulsion(group, true, true, List.of());
        assertEquals(0, total.getLocalForce().lengthSquared());
        assertEquals(0, total.getLocalTorque().lengthSquared());
        assertTrue(group.getRecordedPointForces().isEmpty());
    }

    @Test
    void onlyAdapterImpulsesAndTheirDiagramEntriesSurviveReset() {
        assertTrue(EXEMPT_PROPULSION_THRUSTERS);
        var level = new Object();
        var cache = new StepCache<Object>();
        var point = new Vector3d(2, 0, 0);
        var impulse = new Vector3d(0, 3, 0);
        cache.record(level, root, point, impulse);
        point.zero();
        impulse.zero();
        cache.record(level, root, new Vector3d(0, 1, 0), new Vector3d(0, 0, 4));
        var recorded = cache.take(level, root);
        assertTrue(cache.take(level, root).isEmpty());

        // No live body in JUnit. Model a body with COM at the origin and tracking enabled.
        var group = new QueuedForceGroup(null) {
            @Override
            public void applyAndRecordPointForce(Vector3dc position, Vector3dc force) {
                getForceTotal().applyLinearAndAngularImpulse(force, new Vector3d(position).cross(force));
                getRecordedPointForces().add(new PointForce(position, force));
            }
        };
        group.applyAndRecordPointForce(new Vector3d(0, 0, 5), new Vector3d(9, 0, 0)); // propeller
        var total = group.getForceTotal();
        total.applyLinearAndAngularImpulse(new Vector3d(1, 1, 1), new Vector3d(7, 8, 9)); // recoil
        recorded.forEach(force -> group.applyAndRecordPointForce(force.point(), force.force()));
        filterPropulsion(group, false, true, recorded);
        assertEquals(3, group.getRecordedPointForces().size(), "unblocked body must not receive a duplicate");
        filterPropulsion(group, true, true, recorded);
        assertEquals(new Vector3d(0, 3, 4), total.getLocalForce());
        assertEquals(new Vector3d(4, 0, 6), total.getLocalTorque());
        assertEquals(recorded, group.getRecordedPointForces());
        assertEquals(new Vector3d(2, 0, 0), recorded.getFirst().point());
        filterPropulsion(group, true, false, recorded);
        assertEquals(0, total.getLocalForce().lengthSquared());
        assertEquals(0, total.getLocalTorque().lengthSquared());
        assertTrue(group.getRecordedPointForces().isEmpty());
    }

    @Test
    void unusedThrusterSamplesNeverCrossBodiesLevelsOrSteps() {
        var cache = new StepCache<Object>();
        var first = new Object();
        var second = new Object();
        cache.record(first, root, new Vector3d(), new Vector3d(1));
        cache.record(second, root, new Vector3d(), new Vector3d(2));
        assertTrue(cache.take(first, carriage).isEmpty());
        cache.endStep(first);
        assertTrue(cache.take(first, root).isEmpty());
        assertEquals(new Vector3d(2), cache.take(second, root).getFirst().force());
        cache.record(second, root, new Vector3d(), new Vector3d(3));
        cache.clear();
        assertTrue(cache.take(second, root).isEmpty());
    }

    @Test
    void oneSnapshotPerLevelUntilStepEndsOrServerStops() {
        var cache = new StepCache<Object>();
        var first = new Object();
        var second = new Object();
        assertTrue(cache.blocked(first, root, level -> members(MEMBERSHIP, List.of(root),
                id -> fail("must not walk actor graph"), () -> List.of(root, carriage, intersecting),
                Function.identity())));
        assertTrue(cache.blocked(first, carriage, level -> fail("unexpected rescan")));
        assertTrue(cache.blocked(first, intersecting, level -> fail("unexpected rescan")));
        assertFalse(cache.blocked(first, detached, level -> fail("unexpected rescan")));
        assertFalse(cache.blocked(second, root, level -> Set.of()));
        cache.endStep(first);
        assertFalse(cache.blocked(first, carriage, level -> Set.of(root)), "detached this substep");
        assertFalse(cache.blocked(second, root, level -> fail("invalidated the wrong dimension")));
        cache.clear();
        assertFalse(cache.blocked(first, root, level -> Set.of()));
        assertTrue(cache.blocked(second, root, level -> Set.of(root)));
    }
}
