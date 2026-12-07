package dimblend.experience.loot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class UnvisitedLootParticlesTest {

    @Test
    void spreadIsUniformInsideTheOnePointFiveBlockSphere() {
        Vec3 center = new Vec3(10.0, 64.0, -3.0);
        Random random = new Random(1207L);
        for (int i = 0; i < 2000; i++) {
            Vec3 offset = UnvisitedLootParticleRules.randomOffset(
                    random.nextDouble(), random.nextDouble(), random.nextDouble());
            assertTrue(offset.length() <= UnvisitedLootParticleRules.SPREAD_RADIUS + 1.0e-9,
                    "offset escaped the sphere: " + offset);
        }
        Vec3 centerOfSphere = UnvisitedLootParticleRules.randomOffset(0.0, 0.0, 0.0);
        assertTrue(centerOfSphere.lengthSqr() < 1.0e-12, "u1=0 must collapse to the container center");
        Vec3 down = UnvisitedLootParticleRules.randomOffset(1.0, 0.0, 0.0);
        assertEquals(-UnvisitedLootParticleRules.SPREAD_RADIUS, down.y, 1.0e-9);
        assertTrue(center.distanceToSqr(center.add(down)) <= UnvisitedLootParticleRules.SPREAD_RADIUS
                * UnvisitedLootParticleRules.SPREAD_RADIUS + 1.0e-9);
    }

    @Test
    void scanCadenceAndCooldownBoundariesAreExact() {
        assertTrue(UnvisitedLootParticleRules.isScanTick(0, 5));
        assertFalse(UnvisitedLootParticleRules.isScanTick(4, 5));
        assertTrue(UnvisitedLootParticleRules.isScanTick(5, 5));

        assertTrue(UnvisitedLootParticleRules.isDue(100, UnvisitedLootParticleRules.NEVER));
        assertFalse(UnvisitedLootParticleRules.isDue(100, 81));
        assertTrue(UnvisitedLootParticleRules.isDue(100, 80));
    }

    @Test
    void visibilityUsesTheInclusiveTwentyFourBlockRadius() {
        Vec3 center = new Vec3(0.0, 64.0, 0.0);
        assertTrue(UnvisitedLootParticleRules.isWithin(new Vec3(24.0, 64.0, 0.0), center,
                UnvisitedLootParticleRules.VIEW_RADIUS));
        assertFalse(UnvisitedLootParticleRules.isWithin(new Vec3(24.01, 64.0, 0.0), center,
                UnvisitedLootParticleRules.VIEW_RADIUS));
    }
}
