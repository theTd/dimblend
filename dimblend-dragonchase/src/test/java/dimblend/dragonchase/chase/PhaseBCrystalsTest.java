package dimblend.dragonchase.chase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.dragonchase.entity.WorldCrystalPillars;
import dimblend.dragonchase.structure.CarKind;
import java.util.Set;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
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
        assertEquals(new Vec3(48 + 16, 65 + 8, -11), roll(362, 48, 0));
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
        assertEquals(new Vec3(-0.5 + 16, 65 + 8 + 8, 10.75), roll(163, -0.5, -0.25));
        assertEquals(2, random.rolls);
        data.phase = DragonChaseSavedData.Phase.WON;
        assertNull(roll(164, 90, 90));
        assertEquals(2, random.rolls);
    }

    @Test
    void offsetConstantsShiftTargetAndKeepChunkGateOnUnshiftedNest() {
        assertEquals(16.0D, ChaseWorldCrystals.OFFSET_X, 0.0D);
        assertEquals(8.0D, ChaseWorldCrystals.OFFSET_Y, 0.0D);
        assertEquals(136.0D, ChaseWorldCrystals.LAUNCH_Y, 0.0D);
        assertEquals(128.0D + ChaseWorldCrystals.OFFSET_Y, ChaseWorldCrystals.LAUNCH_Y, 0.0D);

        data.phase = DragonChaseSavedData.Phase.ACTIVE;
        data.phaseBShowcaseStartTick = 0;
        assertNull(roll(160, 0.25, 0.25));
        random.chance = 0.05F;
        random.height = 0;
        // The shifted target X would fall in the next chunk, but the gate reads the unshifted nest.
        assertNull(roll(161, 15.75, 0.25));
        assertEquals(0, random.rolls);
        assertEquals(new Vec3(16.25 + 16.0, 65.0 + 8.0, -10.75), roll(162, 16.25, 0.25));
        assertEquals(1, random.rolls);
    }

    @Test
    void capRuleAllowsBelowFourAndBlocksAtFour() {
        assertEquals(4, ChaseWorldCrystals.MAX_WORLD_CRYSTALS);
        assertTrue(ChaseWorldCrystals.canLaunchDrop(0, 0));
        assertTrue(ChaseWorldCrystals.canLaunchDrop(3, 0));
        assertTrue(ChaseWorldCrystals.canLaunchDrop(2, 1));
        assertFalse(ChaseWorldCrystals.canLaunchDrop(4, 0));
        assertFalse(ChaseWorldCrystals.canLaunchDrop(3, 1));
        assertFalse(ChaseWorldCrystals.canLaunchDrop(0, 4));
        assertFalse(ChaseWorldCrystals.canLaunchDrop(5, 0));
    }

    @Test
    void worldCrystalLifetimeIsEightSeconds() {
        assertEquals(160L, ChaseWorldCrystals.CRYSTAL_LIFETIME_TICKS);
        assertEquals(8.0D, ChaseWorldCrystals.CRYSTAL_LIFETIME_TICKS / 20.0D, 0.0D);
    }

    @Test
    void endGatewayPillarBeamUsesHalfThicknessMagentaConstants() {
        assertEquals(0.075F, WorldCrystalPillars.BEAM_RADIUS, 0.0F);
        assertEquals(0.0875F, WorldCrystalPillars.BEAM_GLOW_RADIUS, 0.0F);
        assertEquals(0.15F * 0.5F, WorldCrystalPillars.BEAM_RADIUS, 0.0F);
        assertEquals(0.175F * 0.5F, WorldCrystalPillars.BEAM_GLOW_RADIUS, 0.0F);
        assertEquals("dimblend_dragonchase.world_crystal", ChaseWorldCrystals.WORLD_CRYSTAL_TAG);
    }

    @Test
    void saveRetainsBaselineAndUnfinishedCarAndVictoryNeverPersistsWorldCrystals() {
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

        CompoundTag saved = data.save(new CompoundTag(), null);
        assertFalse(saved.contains("world_crystals"), "0.2.0 world crystals must never be written to disk");
        DragonChaseSavedData loaded = DragonChaseSavedData.load(saved);
        assertEquals(data.lastNestChunk, loaded.lastNestChunk);
        assertTrue(loaded.worldCrystalIds.isEmpty(), "world crystals never survive a restart");
        assertTrue(loaded.worldCrystalSpawnTicks.isEmpty());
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

        CompoundTag victory = loaded.victorySnapshot(null);
        assertTrue(DragonChaseSavedData.load(victory).worldCrystalIds.isEmpty());
        assertFalse(victory.contains("world_crystals"),
                "with no pending legacy ids, the victory snapshot omits world_crystals too");
        loaded.forgetChase();
        assertFalse(loaded.phaseBShowcaseDone);
        assertEquals(-1L, loaded.phaseBShowcaseStartTick);
        assertNull(loaded.lastNestChunk);
        assertTrue(loaded.worldCrystalIds.isEmpty());
    }

    @Test
    void legacySavedWorldCrystalsAreIgnoredOnLoad() {
        UUID legacyId = UUID.randomUUID();
        CompoundTag legacy = new CompoundTag();
        ListTag crystals = new ListTag();
        crystals.add(NbtUtils.createUUID(legacyId));
        legacy.put("world_crystals", crystals);

        DragonChaseSavedData loaded = DragonChaseSavedData.load(legacy);
        assertTrue(loaded.worldCrystalIds.isEmpty(),
                "0.1.0 saved ids stay out of worldCrystalIds, so healing and the cap ignore them");
        assertTrue(loaded.worldCrystalSpawnTicks.isEmpty(), "0.1.0 ids carry no live spawn tick");
        assertEquals(Set.of(legacyId), loaded.legacyWorldCrystalIds,
                "0.1.0 saved ids wait in legacyWorldCrystalIds for join-time cleanup");

        UUID liveId = UUID.randomUUID();
        loaded.worldCrystalIds.add(liveId);
        CompoundTag saved = loaded.save(new CompoundTag(), null);
        ListTag persisted = saved.getList("world_crystals", Tag.TAG_INT_ARRAY);
        assertEquals(1, persisted.size(), "only pending legacy ids are persisted");
        assertEquals(legacyId, NbtUtils.loadUUID(persisted.getFirst()));
        DragonChaseSavedData reloaded = DragonChaseSavedData.load(saved);
        assertTrue(reloaded.legacyWorldCrystalIds.contains(legacyId));
        assertFalse(reloaded.worldCrystalIds.contains(liveId),
                "new 0.2.0 world crystals are never written to disk");
        CompoundTag victory = loaded.victorySnapshot(null);
        ListTag victoryCrystals = victory.getList("world_crystals", Tag.TAG_INT_ARRAY);
        assertEquals(1, victoryCrystals.size(),
                "victory snapshot preserves pending 0.1.0 legacy crystal ids");
        assertEquals(legacyId, NbtUtils.loadUUID(victoryCrystals.getFirst()));
        DragonChaseSavedData restarted = DragonChaseSavedData.load(victory);
        assertTrue(restarted.legacyWorldCrystalIds.contains(legacyId),
                "legacy ids survive a victory checkpoint for join-time cleanup");
        assertTrue(restarted.worldCrystalIds.isEmpty(),
                "0.2.0 world crystals stay out of the victory snapshot");

        loaded.legacyWorldCrystalIds.clear();
        assertFalse(loaded.save(new CompoundTag(), null).contains("world_crystals"),
                "purged legacy ids stop persisting");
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
