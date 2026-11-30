package dimblend.experience.compat.simurail;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class TrainBrakeEdgeDeduplicatorTest {
    private static final SoundEvent BRAKE =
            SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath("test", "brake"));

    @Test
    void identicalEdgesAreDeduplicatedIndependentlyInEachDimension() {
        var edges = new TrainBrakeEdgeDeduplicator();

        assertTrue(edges.shouldBroadcast(Level.OVERWORLD, Vec3.ZERO, BRAKE, 100));
        assertTrue(edges.shouldBroadcast(Level.NETHER, Vec3.ZERO, BRAKE, 100));
        assertFalse(edges.shouldBroadcast(Level.OVERWORLD, Vec3.ZERO, BRAKE, 101));
        assertFalse(edges.shouldBroadcast(Level.NETHER, Vec3.ZERO, BRAKE, 101));
        assertTrue(edges.shouldBroadcast(Level.OVERWORLD, Vec3.ZERO, BRAKE, 106));
    }

    @Test
    void levelUnloadAndServerStopResetTheAffectedEdges() {
        var edges = new TrainBrakeEdgeDeduplicator();
        assertTrue(edges.shouldBroadcast(Level.OVERWORLD, Vec3.ZERO, BRAKE, 100));
        assertTrue(edges.shouldBroadcast(Level.NETHER, Vec3.ZERO, BRAKE, 100));

        edges.clearDimension(Level.OVERWORLD);
        assertTrue(edges.shouldBroadcast(Level.OVERWORLD, Vec3.ZERO, BRAKE, 101));
        assertFalse(edges.shouldBroadcast(Level.NETHER, Vec3.ZERO, BRAKE, 101));

        edges.clear();
        assertTrue(edges.shouldBroadcast(Level.OVERWORLD, Vec3.ZERO, BRAKE, 101));
        assertTrue(edges.shouldBroadcast(Level.NETHER, Vec3.ZERO, BRAKE, 101));
    }

    @Test
    void aRewoundClockDoesNotSuppressNewEdges() {
        var edges = new TrainBrakeEdgeDeduplicator();

        assertTrue(edges.shouldBroadcast(Level.OVERWORLD, Vec3.ZERO, BRAKE, 100));
        assertTrue(edges.shouldBroadcast(Level.OVERWORLD, Vec3.ZERO, BRAKE, 10));
        assertFalse(edges.shouldBroadcast(Level.OVERWORLD, Vec3.ZERO, BRAKE, 11));
    }
}
