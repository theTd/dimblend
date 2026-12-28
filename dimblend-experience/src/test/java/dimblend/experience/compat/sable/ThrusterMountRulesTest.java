package dimblend.experience.compat.sable;

import static dimblend.experience.compat.sable.ThrusterMountRules.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

class ThrusterMountRulesTest {
    @Test
    void onlyNamedPropulsionBlocksAreRestricted() {
        assertEquals(BlockScope.SURVIVAL_TWO, ACTIVE_BLOCK_SCOPE);
        for (String path : List.of("thruster", "ion_thruster", "creative_thruster", "vector_thruster",
                "liquid_vector_thruster", "creative_vector_thruster")) {
            var id = ResourceLocation.fromNamespaceAndPath("createpropulsion", path);
            assertTrue(restricted(BlockScope.ALL_SIX, id));
            assertEquals(Set.of("thruster", "ion_thruster").contains(path), restricted(BlockScope.SURVIVAL_TWO, id));
        }
        assertFalse(restricted(BlockScope.ALL_SIX, ResourceLocation.parse("other:thruster")));
        assertFalse(restricted(BlockScope.ALL_SIX, ResourceLocation.parse("createpropulsion:cable")));
    }

    @Test
    void worldsAreUnrestrictedAndTrainsNeedBothConditions() {
        for (int bogeys = 0; bogeys <= 5; bogeys++) {
            assertTrue(allowed(false, false, bogeys));
            assertFalse(allowed(true, false, bogeys));
            assertEquals(bogeys >= 4, allowed(true, true, bogeys));
        }
    }

    @Test
    void coupledScopeDeduplicatesIdsAndStopsAtFour() {
        assertEquals(BogeyScope.SINGLE_SABLE, ACTIVE_BOGEY_SCOPE);
        UUID root = UUID.randomUUID(), second = UUID.randomUUID(), third = UUID.randomUUID();
        assertEquals(2, count(BogeyScope.SINGLE_SABLE, root, () -> fail("unnecessary traversal"),
                Function.identity(), (body, limit) -> 2));
        assertEquals(4, count(BogeyScope.COUPLED_TRAIN, root,
                () -> List.of(root, UUID.fromString(root.toString()), second, third), Function.identity(),
                (body, limit) -> {
                    assertNotEquals(third, body);
                    assertEquals(body.equals(root) ? 4 : 2, limit);
                    return 2;
                }));
    }

    @Test
    void continuousFailureRequiredForSixtyTicks() {
        assertTrue(BREAK_EXISTING_ON_TICK);
        var grace = new Grace();
        var block = new Object();
        for (long tick : new long[] {0, 20, 40, 59}) {
            assertFalse(grace.due(block, tick, false));
        }
        assertTrue(grace.due(block, 60, false));
        assertFalse(grace.due(block, 80, true));
        assertFalse(grace.due(block, 100, false));
        assertFalse(grace.due(block, 120, false));
        assertFalse(grace.due(block, 140, false));
        assertFalse(grace.due(new Object(), 160, false), "replacement");
        assertTrue(grace.expired(181));
    }

    @Test
    void missedObservationRestartsGrace() {
        var grace = new Grace();
        var block = new Object();
        assertFalse(grace.due(block, 0, false));
        assertFalse(grace.due(block, 20, false));
        assertFalse(grace.due(block, 60, false));
    }

    @Test
    void finalCheckUsesLiveBogeysAndNeverDestroysOnStaleTicketAbsence() {
        var window = new Window();
        UUID id = UUID.randomUUID();
        assertFalse(window.allowed(40, id, Set::of, () -> 3));
        assertEquals(BreakCheck.BREAK, window.confirm(41, id, 3, () -> fail("no graph required")));
        assertEquals(BreakCheck.WAIT_FOR_TICKETS, window.confirm(59, id, 4, () -> fail("early traversal")));
        assertEquals(BreakCheck.RECOVERED, window.confirm(60, id, 4, () -> Set.of(id)));
        assertEquals(BreakCheck.BREAK, window.confirm(80, id, 4, Set::of));
    }

    @Test
    void sharesClosureAcrossBodiesAndVerdictWithinOneWindow() {
        var window = new Window();
        UUID root = UUID.randomUUID(), detached = UUID.randomUUID();
        assertTrue(window.allowed(10, root, () -> Set.of(root), () -> 4));
        assertTrue(window.fresh(10));
        assertFalse(window.allowed(15, detached, () -> fail("second traversal"), () -> 6));
        assertTrue(window.allowed(29, root, () -> fail("second traversal"), () -> fail("recount")));
        assertFalse(window.fresh(29));
        assertFalse(window.allowed(30, root, Set::of, () -> 4));
        assertTrue(window.fresh(30));
        assertFalse(new Window().allowed(10, root, () -> Set.of(root), () -> 3));
    }
}
