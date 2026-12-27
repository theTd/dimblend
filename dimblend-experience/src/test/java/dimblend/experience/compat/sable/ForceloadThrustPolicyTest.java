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
        filterPropulsion(group, false);
        assertEquals(linear, total.getLocalForce());
        assertEquals(torque, total.getLocalTorque());
        assertEquals(1, group.getRecordedPointForces().size());
        filterPropulsion(group, true);
        assertEquals(0, total.getLocalForce().lengthSquared());
        assertEquals(0, total.getLocalTorque().lengthSquared());
        assertTrue(group.getRecordedPointForces().isEmpty());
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
