package dimblend.blocks.compat.create.smokestack;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.blocks.compat.create.smokestack.CopperEncasedSmokestackRules.ComputedState;
import dimblend.blocks.compat.create.smokestack.CopperEncasedSmokestackRules.NeighborInfo;
import java.util.Arrays;
import net.minecraft.core.Direction;
import org.junit.jupiter.api.Test;

class CopperEncasedSmokestackRulesTest {

    @Test
    void onlyBareNonBendNonCobbleEncasedSmokestackCanTakeCopperCasing() {
        assertTrue(CopperEncasedSmokestackRules.isBareSmokestack("up", false));
        assertTrue(CopperEncasedSmokestackRules.isBareSmokestack("east", false));
        assertFalse(CopperEncasedSmokestackRules.isBareSmokestack("bend", false));
        assertFalse(CopperEncasedSmokestackRules.isBareSmokestack("up", true));
        assertFalse(CopperEncasedSmokestackRules.isBareSmokestack(null, false));
        assertFalse(CopperEncasedSmokestackRules.isBareSmokestack("invalid", false));
    }

    @Test
    void outletIsOpenEndFalse() {
        assertTrue(CopperEncasedSmokestackRules.isOutlet(false));
        assertFalse(CopperEncasedSmokestackRules.isOutlet(true));
    }

    @Test
    void stateUnchangedWhenConnectedStraightTubeBelowAndOpenAbove() {
        NeighborInfo[] neighbors = emptyNeighbors();
        neighbors[Direction.DOWN.ordinal()] = new NeighborInfo(true, false, false, null, false);

        ComputedState computed = CopperEncasedSmokestackRules.recompute(Direction.UP, neighbors);
        assertFalse(computed.bend());
        assertEquals(Direction.UP, computed.facing());
        assertFalse(computed.end());
        assertTrue(computed.base());
        assertFalse(CopperEncasedSmokestackRules.hasStateChanged(Direction.UP, false, true, computed));
    }

    @Test
    void addingPerpendicularSmokestackTurnsIntoBendAndTriggersDrop() {
        NeighborInfo[] neighbors = emptyNeighbors();
        neighbors[Direction.DOWN.ordinal()] = new NeighborInfo(true, false, true, Direction.UP, false);
        neighbors[Direction.EAST.ordinal()] = new NeighborInfo(true, false, true, Direction.EAST, false);

        ComputedState computed = CopperEncasedSmokestackRules.recompute(Direction.UP, neighbors);
        assertTrue(computed.bend());
        assertNull(computed.facing());
        assertTrue(CopperEncasedSmokestackRules.hasStateChanged(Direction.UP, false, true, computed));
    }

    @Test
    void extendingAboveOutletChangesEndFlagAndTriggersDrop() {
        NeighborInfo[] neighbors = emptyNeighbors();
        neighbors[Direction.DOWN.ordinal()] = new NeighborInfo(true, false, false, null, false);
        neighbors[Direction.UP.ordinal()] = new NeighborInfo(true, false, true, Direction.UP, false);

        ComputedState computed = CopperEncasedSmokestackRules.recompute(Direction.UP, neighbors);
        assertFalse(computed.bend());
        assertEquals(Direction.UP, computed.facing());
        assertTrue(computed.end());
        assertTrue(computed.base());
        assertTrue(CopperEncasedSmokestackRules.hasStateChanged(Direction.UP, false, true, computed));
    }

    @Test
    void removingSupportBelowChangesBaseFlagAndTriggersDrop() {
        NeighborInfo[] neighbors = emptyNeighbors();

        ComputedState computed = CopperEncasedSmokestackRules.recompute(Direction.UP, neighbors);
        assertFalse(computed.bend());
        assertEquals(Direction.UP, computed.facing());
        assertFalse(computed.end());
        assertFalse(computed.base());
        assertTrue(CopperEncasedSmokestackRules.hasStateChanged(Direction.UP, false, true, computed));
    }

    @Test
    void sittingDirectlyOnThermalSourceKeepsUpFacingAndEndFalseBaseFalse() {
        NeighborInfo[] neighbors = emptyNeighbors();
        neighbors[Direction.DOWN.ordinal()] = new NeighborInfo(false, true, false, null, false);

        ComputedState computed = CopperEncasedSmokestackRules.recompute(Direction.UP, neighbors);
        assertFalse(computed.bend());
        assertEquals(Direction.UP, computed.facing());
        assertFalse(computed.end());
        assertFalse(computed.base());
        assertFalse(CopperEncasedSmokestackRules.hasStateChanged(Direction.UP, false, false, computed));
    }

    private static NeighborInfo[] emptyNeighbors() {
        NeighborInfo[] arr = new NeighborInfo[Direction.values().length];
        Arrays.fill(arr, NeighborInfo.NONE);
        return arr;
    }
}
