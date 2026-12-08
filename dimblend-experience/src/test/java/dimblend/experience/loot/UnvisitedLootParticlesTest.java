package dimblend.experience.loot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class UnvisitedLootParticlesTest {

    @Test
    void pulseHasTenParticlesWithAnAxisSpreadOfOnePointTwoFiveAtThreeSigma() {
        assertEquals(1.25, UnvisitedLootParticleRules.SPREAD_RADIUS);
        assertEquals(10, UnvisitedLootParticleRules.PARTICLES_PER_PULSE);
        assertEquals(1.25 / 3.0, UnvisitedLootParticleRules.GAUSSIAN_SPREAD);
    }

    @Test
    void scanLimitsCountContainersAndPackets() {
        assertEquals(64, UnvisitedLootParticleRules.MAX_PARTICLES_PER_SCAN);
        assertEquals(8, UnvisitedLootParticleRules.MAX_PARTICLES_PER_PLAYER_PER_SCAN);
        assertEquals(80, UnvisitedLootParticleRules.MAX_PARTICLES_PER_PLAYER_PER_SCAN
                * UnvisitedLootParticleRules.PARTICLES_PER_PULSE);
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
