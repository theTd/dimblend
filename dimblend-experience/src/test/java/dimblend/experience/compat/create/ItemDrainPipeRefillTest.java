package dimblend.experience.compat.create;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.simibubi.create.content.fluids.FlowSource;

import net.minecraft.core.Direction;

class ItemDrainPipeRefillTest {

    @Test
    void recoversAnEndpointOnlyOncePerFaceAndIdentity() {
        ItemDrainPipeRefill.RecoveryState recovery = new ItemDrainPipeRefill.RecoveryState();
        FlowSource first = new FlowSource.Blocked(null);
        FlowSource replacement = new FlowSource.Blocked(null);

        assertTrue(recovery.claim(Direction.EAST, first));
        assertFalse(recovery.claim(Direction.EAST, first));
        assertTrue(recovery.claim(Direction.UP, first));
        assertTrue(recovery.claim(Direction.EAST, replacement));
        assertFalse(recovery.claim(Direction.EAST, first));
        assertFalse(recovery.claim(Direction.EAST, replacement));
    }

    @Test
    void healthyOrUnclassifiedEndpointsDoNotTriggerRecovery() {
        ItemDrainPipeRefill.RecoveryState recovery = new ItemDrainPipeRefill.RecoveryState();
        FlowSource stale = new FlowSource.Blocked(null);

        assertFalse(recovery.claim(Direction.WEST, null));
        assertFalse(recovery.claim(Direction.WEST, new FlowSource.OtherPipe(null)));
        assertFalse(recovery.claim(Direction.WEST, new FlowSource.FluidHandler(null)));
        assertTrue(recovery.claim(Direction.WEST, stale));
        assertFalse(recovery.claim(Direction.WEST, new FlowSource.FluidHandler(null)));
        assertFalse(recovery.claim(Direction.WEST, stale));
    }
}
