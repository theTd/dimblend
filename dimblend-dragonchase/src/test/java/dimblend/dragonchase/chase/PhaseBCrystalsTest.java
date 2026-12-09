package dimblend.dragonchase.chase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.dragonchase.structure.CarKind;
import java.util.Set;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class PhaseBCrystalsTest {
    private final DragonChaseSavedData data = new DragonChaseSavedData();
    private final DropRandom random = new DropRandom();

    @Test
    void delayUsesShowcaseStartAndFirstEligibleTickOnlySetsBaseline() {
        data.phase = DragonChaseSavedData.Phase.ACTIVE;
        assertNull(roll(200, 17, 0));
        data.phaseBShowcaseStartTick = 200;
        assertNull(roll(358, 0, 0));
        assertNull(roll(359, 17, 0));
        assertNull(data.lastNestChunk);
        assertNull(roll(360, 32, 0));
        assertNull(roll(361, 47.999, 0));
        assertEquals(0, random.rolls);
        assertEquals(new Vec3(48, 65, -11), roll(362, 48, 0));
        assertEquals(1, random.rolls);
    }

    @Test
    void bothAxesUseFloorAcrossZeroAndEachCrossingRollsOnce() {
        data.phase = DragonChaseSavedData.Phase.ACTIVE;
        data.phaseBShowcaseStartTick = 0;
        assertNull(roll(160, 0.25, 0.25));

        random.chance = 0.10F;
        assertNull(roll(161, -0.25, 0.25));
        assertNull(roll(162, -0.5, 0.25));
        assertEquals(1, random.rolls);

        random.chance = Math.nextDown(0.10F);
        random.side = true;
        random.height = 8;
        assertEquals(new Vec3(-0.5, 73, 10.75), roll(163, -0.5, -0.25));
        assertEquals(2, random.rolls);
        data.phase = DragonChaseSavedData.Phase.WON;
        assertNull(roll(164, 90, 90));
        assertEquals(2, random.rolls);
    }

    @Test
    void saveRetainsBaselineAndUnfinishedCarAndVictoryForgetsCrystals() {
        data.phase = DragonChaseSavedData.Phase.ACTIVE;
        data.phaseBTriggered = true;
        data.phaseBShowcaseStartTick = 200;
        data.showcaseQueuedBreathFraction = 0.49D;
        data.pendingCarKind = CarKind.BRAKE;
        data.pendingCarDeadline = 250;
        data.pendingCarRetryAt = 202;
        data.fireballCooldownUntil = 260;
        UUID crystal = UUID.randomUUID();
        data.worldCrystalIds.add(crystal);
        assertNull(roll(360, 0, 0));

        DragonChaseSavedData loaded = DragonChaseSavedData.load(data.save(new CompoundTag(), null));
        assertEquals(data.lastNestChunk, loaded.lastNestChunk);
        assertEquals(Set.of(crystal), loaded.worldCrystalIds);
        assertTrue(loaded.showcasePending());
        assertEquals(0.49D, loaded.showcaseQueuedBreathFraction);
        assertEquals(200L, loaded.phaseBShowcaseStartTick);
        loaded.finishPhaseBShowcase(320);
        assertFalse(loaded.showcasePending());
        assertEquals(370L, loaded.pendingCarDeadline);
        assertEquals(322L, loaded.pendingCarRetryAt);
        assertEquals(380L, loaded.fireballCooldownUntil);
        loaded.finishPhaseBShowcase(321);
        assertEquals(370L, loaded.pendingCarDeadline);

        assertTrue(DragonChaseSavedData.load(loaded.victorySnapshot(null)).worldCrystalIds.isEmpty());
        loaded.forgetChase();
        assertFalse(loaded.phaseBShowcaseDone);
        assertEquals(-1L, loaded.phaseBShowcaseStartTick);
        assertNull(loaded.lastNestChunk);
        assertTrue(loaded.worldCrystalIds.isEmpty());
    }

    @Test
    void elapsedLoadGraceCannotFailChaseWhileShowcasing() {
        data.beginGrace(100);
        long afterGrace = 100 + ChaseMath.LOAD_GRACE_TICKS;
        assertFalse(ChaseDirector.checksChaseFailure(data, afterGrace - 1, false));
        assertFalse(ChaseDirector.checksChaseFailure(data, afterGrace + 1000, true));
        assertTrue(ChaseDirector.checksChaseFailure(data, afterGrace + 1000, false));
    }

    private Vec3 roll(long tick, double x, double z) {
        return ChaseWorldCrystals.rollDrop(data, tick, x, 65.0D, z, random).orElse(null);
    }

    private static final class DropRandom extends LegacyRandomSource {
        private int rolls;
        private float chance;
        private boolean side;
        private int height;

        private DropRandom() {
            super(0L);
        }

        @Override
        public float nextFloat() {
            rolls++;
            return chance;
        }

        @Override
        public boolean nextBoolean() {
            return side;
        }

        @Override
        public int nextInt(int bound) {
            assertEquals(9, bound);
            return height;
        }
    }
}
