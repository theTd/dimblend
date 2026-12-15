package dimblend.dragonchase.chase;

import dimblend.DimBlendRegistries;
import dimblend.dragonchase.DimBlendDragonChase;
import dimblend.dragonchase.DragonChaseRegistries;
import dimblend.dragonchase.carriage.CarCrystalExplosion;
import dimblend.dragonchase.entity.ChaseDragon;
import dimblend.dragonchase.entity.ChaseDragonHandle.Mode;
import dimblend.dragonchase.entity.ChaseEntityTickets;
import dimblend.dragonchase.entity.ChaseFireball;
import dimblend.dragonchase.music.ChaseMusicPhase;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@PrefixGameTestTemplate(false)
public final class PhaseBGameTests {
    private static final double X = 2408.0D;
    private static final Vec3 NEST = new Vec3(X + 40.0D, 64.0D, 0.0D);
    private static final Vec3 TRAIN = new Vec3(X - 40.0D, 64.0D, 0.0D);
    private static final Vec3 STATION = new Vec3(X, 74.0D, 0.0D);
    private static final AABB SHOT_AREA = new AABB(X - 48.0D, 60.0D, -24.0D, X + 48.0D, 150.0D, 24.0D);

    @GameTest(template = "empty", templateNamespace = DimBlendDragonChase.MODID, batch = "dc_phase_b_moves")
    public static void phaseBInterruptsAndResumesBothSavedMoves(GameTestHelper helper) {
        withTickingSite(helper, level -> {
            checkInterruptedBreath(helper, level);
            checkInterruptedFireball(helper, level);
        });
    }

    private static void checkInterruptedBreath(GameTestHelper helper, ServerLevel level) {
        DragonChaseSavedData data = DragonChaseSavedData.get(level);
        ChaseDragon dragon = spawnDragon(helper, level, data);
        dragon.setChaseAnchors(NEST, TRAIN);
        helper.assertTrue(ChaseDirector.breatheBehindNest(dragon, NEST.x), "breath starts");
        stepDragon(dragon, 18);
        CompoundTag before = dragon.saveWithoutId(new CompoundTag());
        helper.assertTrue(before.getBoolean("BreathApproached") && before.getInt("BreathTicks") > 0,
                "breath is already spraying");

        dragon.setHealth(dragon.getMaxHealth() * 0.5F);
        ChaseDirector.maybeTriggerPhaseB(level, data, dragon);
        helper.assertFalse(data.phaseBTriggered, "exactly half health keeps Phase A");
        startShowcaseWithHit(helper, level, data, dragon);
        stepDragon(dragon, 60);
        helper.assertTrue(dragon.position().distanceTo(STATION) < 0.001D, "dragon retreats to the live breath station");
        stepDragon(dragon, 25);
        helper.assertTrue(dragon.headUpProgress() == 1.0F, "muzzle is raised at the first shots");
        helper.assertFalse(dragon.hurt(dragon.getSubEntities()[0], level.damageSources().magic(), 10.0F),
                "multipart hits also respect showcase invulnerability");

        dragon = reloadDragon(helper, level, data, dragon);
        helper.assertTrue(dragon.headUpProgress() == 1.0F, "the pose survives reload");
        stepDragon(dragon, 35);
        helper.assertTrue(data.phaseBShowcaseDone && dragon.mode() == Mode.CHASE_BREATH && dragon.headUpProgress() == 0.0F,
                "the showcase clears its pose and resumes breath immediately");
        CompoundTag resumed = dragon.saveWithoutId(new CompoundTag());
        helper.assertTrue(resumed.getInt("BreathTicks") == before.getInt("BreathTicks")
                && resumed.getBoolean("BreathApproached"), "breath resumes at its interrupted spray tick");

        List<ChaseFireball> shots = level.getEntitiesOfClass(ChaseFireball.class, SHOT_AREA);
        helper.assertTrue(shots.size() == 8, "all eight showcase shots fire once across the reload");
        for (ChaseFireball shot : shots) {
            CompoundTag tag = shot.saveWithoutId(new CompoundTag());
            helper.assertTrue(tag.getBoolean("VisualOnly") && tag.getDouble("LaunchX") == tag.getDouble("TargetX")
                    && tag.getDouble("LaunchZ") == tag.getDouble("TargetZ")
                    && tag.getDouble("TargetY") > tag.getDouble("LaunchY"), "each shot is visual and rises vertically");
            ChaseFireball loaded = reloadShot(level, shot, tag);
            stepShot(loaded, tag.getInt("TravelTicks"));
            helper.assertTrue(loaded.isRemoved(), "visual shot disappears after impact");
        }
        helper.assertTrue(data.pendingCarKind == null, "visual impacts never queue a car");

        stepDragon(dragon, ChaseDragon.BREATH_TICKS - resumed.getInt("BreathTicks"));
        helper.assertTrue(dragon.mode() == Mode.CHASE_CATCH_UP && data.breathZones.size() == 1,
                "the unfinished breath completes once and places its original gameplay effect");
        long start = data.phaseBShowcaseStartTick;
        dragon.setHealth(300.0F);
        dragon.tickCount += 20;
        dragon.setHealth(200.0F);
        dragon.hurt(level.damageSources().magic(), 1.0F);
        helper.assertTrue(data.phaseBShowcaseStartTick == start && dragon.mode() != Mode.CHASE_SHOWCASE,
                "healing and another drop cannot replay the introduction");
        data.forgetChase();
        dragon.discard();
    }

    private static void checkInterruptedFireball(GameTestHelper helper, ServerLevel level) {
        DragonChaseSavedData data = DragonChaseSavedData.get(level);
        ChaseDragon dragon = spawnDragon(helper, level, data);
        Vec3 landing = new Vec3(X + 16.0D, 80.0D, 0.0D);
        // A separately launched shot can still be in flight when the next manoeuvre is interrupted.
        helper.assertTrue(dragon.fireFireballAt(landing), "the first fireball launches");
        ChaseFireball inFlight = level.getEntitiesOfClass(ChaseFireball.class, SHOT_AREA).getFirst();
        stepShot(inFlight, 4);
        dragon.setChaseAnchors(NEST, TRAIN);
        helper.assertTrue(dragon.fireFireballAt(landing), "the anchored fireball retreat starts");
        stepDragon(dragon, 3);
        CompoundTag before = dragon.saveWithoutId(new CompoundTag());

        dragon.setHealth(200.0F);
        startShowcaseWithHit(helper, level, data, dragon);
        stepDragon(dragon, 30);
        dragon = reloadDragon(helper, level, data, dragon);
        inFlight = reloadShot(level, inFlight, inFlight.saveWithoutId(new CompoundTag()));
        stepShot(inFlight, 30);
        helper.assertTrue(inFlight.saveWithoutId(new CompoundTag()).getInt("ElapsedTicks") == 4
                && data.pendingCarKind == null, "an already launched functional shot stays suspended across reload");
        stepDragon(dragon, 90);

        CompoundTag resumed = dragon.saveWithoutId(new CompoundTag());
        helper.assertTrue(dragon.mode() == Mode.CHASE_FIREBALL && data.phaseBShowcaseDone
                && resumed.getInt("RetreatTicks") == before.getInt("RetreatTicks")
                && resumed.getDouble("FireballLandingY") == landing.y
                && resumed.getDouble("FireballBackOffset") == before.getDouble("FireballBackOffset"),
                "the fireball retreat resumes with its original aim and remaining approach time");
        stepShot(inFlight, ChaseFireball.TRAVEL_TICKS - 4);
        helper.assertTrue(inFlight.isRemoved() && data.pendingCarKind != null,
                "the suspended functional shot completes and queues a car");

        data.pendingCarKind = null;
        for (int tick = 0; tick < ChaseDragon.FIREBALL_RETREAT_TIMEOUT && dragon.mode() == Mode.CHASE_FIREBALL; tick++) {
            dragon.aiStep();
        }
        helper.assertTrue(dragon.mode() == Mode.CHASE_CATCH_UP, "the resumed retreat fires and then catches up");
        List<ChaseFireball> shots = level.getEntitiesOfClass(ChaseFireball.class, SHOT_AREA);
        List<ChaseFireball> functional = shots.stream()
                .filter(shot -> !shot.saveWithoutId(new CompoundTag()).getBoolean("VisualOnly")).toList();
        helper.assertTrue(functional.size() == 1, "the resumed manoeuvre launches one functional shot");
        stepShot(functional.getFirst(), ChaseFireball.TRAVEL_TICKS);
        helper.assertTrue(data.pendingCarKind != null, "the resumed manoeuvre's shot queues a car");
        shots.forEach(ChaseFireball::discard);
        data.forgetChase();
        dragon.discard();
    }

    @GameTest(template = "empty", templateNamespace = DimBlendDragonChase.MODID, batch = "dc_phase_b_crystals")
    public static void descendingFireballLandsAndRegistersVanillaHealingCrystal(GameTestHelper helper) {
        withTickingSite(helper, level -> {
            DragonChaseSavedData data = DragonChaseSavedData.get(level);
            ChaseDragon dragon = spawnDragon(helper, level, data);
            Vec3 target = new Vec3(X, 70.0D, 11.0D);
            EndCrystal crystal = landCrystal(helper, level, dragon, target);
            helper.assertTrue(data.worldCrystalIds.contains(crystal.getUUID())
                    && data.worldCrystalSpawnTicks.containsKey(crystal.getUUID())
                    && data.pendingCarKind == null,
                    "arrival registers the world crystal, its spawn tick, and does not queue a carriage");
            List<EndCrystal> loaded = new ArrayList<>();
            helper.assertTrue(ChaseWorldCrystals.addHealingCrystals(level, data, loaded) == 1
                    && loaded.equals(List.of(crystal)), "world crystal is both one healing unit and a beam target");
            dragon.setHealth(100.0F);
            dragon.tickCount = 20;
            dragon.aiStep();
            helper.assertTrue(dragon.getHealth() == 101.0F, "one world crystal heals one point per second");

            crystal.hurt(level.damageSources().magic(), 1.0F);
            helper.assertTrue(crystal.isRemoved() && data.worldCrystalIds.isEmpty()
                    && data.worldCrystalSpawnTicks.isEmpty(),
                    "destroyed crystal is instantly pruned from tracking");
            // Vanilla crystal destruction can damage this nearby dragon. Compare against the
            // post-explosion health to isolate the next healing tick from the blast.
            float afterExplosion = dragon.getHealth();
            dragon.tickCount = 40;
            dragon.aiStep();
            helper.assertTrue(dragon.getHealth() == afterExplosion, "destroyed crystal stops healing");

            EndCrystal survivor = landCrystal(helper, level, dragon, target);
            data.forgetChase();
            helper.assertTrue(data.worldCrystalIds.isEmpty() && !survivor.isRemoved()
                    && level.getEntity(survivor.getUUID()) == survivor, "forgetting the chase leaves the vanilla entity alive");
            helper.assertTrue(data.worldCrystalSpawnTicks.containsKey(survivor.getUUID()),
                    "forgetting the chase leaves the live crystal's lifetime tracking");
            int[] pillars = ChaseWorldCrystals.pillarIds(level, data);
            helper.assertTrue(pillars.length == 1 && pillars[0] == survivor.getId(),
                    "the still-living timed crystal keeps its pillar after combat tracking clears");
            survivor.discard();
            helper.assertTrue(data.worldCrystalSpawnTicks.isEmpty()
                    && ChaseWorldCrystals.pillarIds(level, data).length == 0,
                    "the discarded survivor leaves lifetime tracking and pillars on its leave event");
            dragon.discard();
        });
    }

    @GameTest(template = "empty", templateNamespace = DimBlendDragonChase.MODID, batch = "dc_phase_b_crystal_lifetime")
    public static void worldCrystalLifetimeExpiresExplodesAndStopsHealing(GameTestHelper helper) {
        withTickingSite(helper, level -> {
            DragonChaseSavedData data = DragonChaseSavedData.get(level);
            ChaseWorldCrystals.clear(level);
            ChaseDragon dragon = spawnDragon(helper, level, data);
            Vec3 target = new Vec3(X + 16.0D, 75.0D, 20.0D);
            ChaseWorldCrystals.land(level, dragon.getUUID(), target);
            EndCrystal crystal = onlyCrystal(helper, level, target);
            helper.assertTrue(crystal.getTags().contains(ChaseWorldCrystals.WORLD_CRYSTAL_TAG),
                    "world crystal carries the lifecycle tag");
            helper.assertFalse(crystal.shouldBeSaved(), "world crystal never saves with its chunk");
            helper.assertTrue(data.worldCrystalIds.contains(crystal.getUUID())
                    && Long.valueOf(level.getGameTime()).equals(data.worldCrystalSpawnTicks.get(crystal.getUUID())),
                    "spawn tick is recorded in memory");
            dragon.setHealth(100.0F);
            dragon.tickCount = 20;
            dragon.aiStep();
            helper.assertTrue(dragon.getHealth() == 101.0F, "live world crystal heals one point per second");
            BlockPos witness = BlockPos.containing(target).above(3);
            var previous = level.getBlockState(witness);
            level.setBlockAndUpdate(witness, Blocks.STONE.defaultBlockState());
            long now = level.getGameTime();
            data.worldCrystalSpawnTicks.put(crystal.getUUID(),
                    now - (ChaseWorldCrystals.CRYSTAL_LIFETIME_TICKS - 1L));
            ChaseWorldCrystals.tickLifetimes(level);
            helper.assertTrue(!crystal.isRemoved() && data.worldCrystalIds.contains(crystal.getUUID()),
                    "still alive one tick before eight seconds");
            data.worldCrystalSpawnTicks.put(crystal.getUUID(), now - ChaseWorldCrystals.CRYSTAL_LIFETIME_TICKS);
            ChaseWorldCrystals.tickLifetimes(level);
            helper.assertTrue(crystal.isRemoved(), "the crystal explodes and vanishes at eight seconds");
            helper.assertTrue(data.worldCrystalIds.isEmpty() && data.worldCrystalSpawnTicks.isEmpty(),
                    "the expired crystal leaves tracking and healing");
            helper.assertTrue(level.getBlockState(witness).is(Blocks.STONE),
                    "ExplosionInteraction.NONE never breaks nearby blocks");
            dragon.setHealth(100.0F);
            dragon.tickCount = 40;
            dragon.aiStep();
            helper.assertTrue(dragon.getHealth() == 100.0F, "expired crystal no longer heals");
            List<EndCrystal> loaded = new ArrayList<>();
            helper.assertTrue(ChaseWorldCrystals.addHealingCrystals(level, data, loaded) == 0 && loaded.isEmpty(),
                    "expired crystal no longer draws a beam");
            level.setBlockAndUpdate(witness, previous);
            dragon.discard();
            data.forgetChase();
        });
    }

    @GameTest(template = "empty", templateNamespace = DimBlendDragonChase.MODID, batch = "dc_phase_b_crystal_cap")
    public static void worldCrystalCapBlocksDescendingDropUntilOneExpires(GameTestHelper helper) {
        withTickingSite(helper, level -> {
            DragonChaseSavedData data = DragonChaseSavedData.get(level);
            ChaseWorldCrystals.clear(level);
            data.forgetChase();
            UUID dragonId = UUID.randomUUID();
            data.phase = DragonChaseSavedData.Phase.ACTIVE;
            data.dragonId = dragonId;
            data.phaseBTriggered = true;
            // Never negative on a fresh GameTestServer world: the delay gate reads [0, now).
            long dropNow = Math.max(level.getGameTime(), 1000L);
            data.phaseBShowcaseStartTick = dropNow - 1000L;
            Vec3[] targets = {
                    new Vec3(X + 16.0D, 75.0D, 20.0D),
                    new Vec3(X + 32.0D, 75.0D, 20.0D),
                    new Vec3(X + 16.0D, 75.0D, -20.0D),
                    new Vec3(X + 32.0D, 75.0D, -20.0D)};
            for (Vec3 target : targets) {
                ChaseWorldCrystals.land(level, dragonId, target);
            }
            helper.assertTrue(data.worldCrystalIds.size() == 4, "four world crystals active");
            ChaseWorldCrystals.land(level, dragonId, new Vec3(X + 24.0D, 75.0D, 20.0D));
            helper.assertTrue(data.worldCrystalIds.size() == 4, "land guard keeps the cap at four");

            AABB nestA = new AABB(X + 16.0D, 65.0D, 10.0D, X + 17.0D, 70.0D, 11.0D);
            AABB nestB = new AABB(X + 32.0D, 65.0D, 10.0D, X + 33.0D, 70.0D, 11.0D);
            AABB dropArea = new AABB(X + 16.0D, 60.0D, -24.0D, X + 112.0D, 160.0D, 48.0D);
            for (int i = 0; i < 200; i++) {
                data.lastNestChunk = null;
                ChaseWorldCrystals.tick(level, data, (i & 1) == 0 ? nestA : nestB, dropNow);
            }
            helper.assertTrue(crystalDrops(level, dropArea).isEmpty(),
                    "four crystals block a new descending fireball");
            helper.assertTrue(data.lastNestChunk == null, "cap short-circuits before the chunk gate advances");

            EndCrystal victim = level.getEntitiesOfClass(EndCrystal.class,
                    new AABB(X, 60.0D, -32.0D, X + 64.0D, 90.0D, 48.0D)).getFirst();
            // On a fresh world this stored tick may be negative; tickLifetimes compares
            // now - spawnTick, so the 160-tick age still expires exactly.
            data.worldCrystalSpawnTicks.put(victim.getUUID(),
                    level.getGameTime() - ChaseWorldCrystals.CRYSTAL_LIFETIME_TICKS);
            ChaseWorldCrystals.tickLifetimes(level);
            helper.assertTrue(victim.isRemoved() && data.worldCrystalIds.size() == 3,
                    "one expiry leaves three crystals");

            ChaseFireball launched = null;
            Vec3 expectedCenter = null;
            for (int i = 0; i < 200 && launched == null; i++) {
                AABB box = (i & 1) == 0 ? nestA : nestB;
                ChaseWorldCrystals.tick(level, data, box, dropNow);
                List<ChaseFireball> drops = crystalDrops(level, dropArea);
                if (!drops.isEmpty()) {
                    launched = drops.getFirst();
                    expectedCenter = box.getCenter();
                }
            }
            helper.assertTrue(launched != null && expectedCenter != null,
                    "three crystals allow a new descending fireball");
            helper.assertTrue(data.crystalDropFireballs.containsKey(launched.getUUID()),
                    "in-flight crystal drop is tracked for the cap");
            CompoundTag shot = launched.saveWithoutId(new CompoundTag());
            double targetX = shot.getDouble("TargetX");
            double targetY = shot.getDouble("TargetY");
            double targetZ = shot.getDouble("TargetZ");
            helper.assertTrue(Math.abs(targetX - (expectedCenter.x + ChaseWorldCrystals.OFFSET_X)) < 1.0E-9D,
                    "the drop targets x + 16");
            int row = (int) (targetY - (65.0D + ChaseWorldCrystals.OFFSET_Y));
            helper.assertTrue(row >= 0 && row <= 8 && targetY == 65.0D + ChaseWorldCrystals.OFFSET_Y + row,
                    "the drop targets y + 8 plus the 0..8 roll");
            helper.assertTrue(Math.abs(Math.abs(targetZ - expectedCenter.z) - 11.0D) < 1.0E-9D,
                    "the drop keeps the +-11 lateral offset");
            helper.assertTrue(launched.position().equals(
                    new Vec3(targetX, ChaseWorldCrystals.LAUNCH_Y, targetZ)),
                    "the drop launches from world y=136 above the shifted target");
            CompoundTag savedDrop = launched.saveWithoutId(new CompoundTag());
            ChaseFireball reloadedDrop = reloadShot(level, launched, savedDrop);
            helper.assertTrue(data.crystalDropFireballs.size() == 1
                    && data.crystalDropFireballs.containsKey(reloadedDrop.getUUID()),
                    "reloaded in-flight crystal drop re-registers for the cap");
            data.lastNestChunk = null;
            for (int i = 0; i < 50; i++) {
                ChaseWorldCrystals.tick(level, data, (i & 1) == 0 ? nestA : nestB, dropNow);
            }
            helper.assertTrue(data.lastNestChunk == null && crystalDrops(level, dropArea).size() == 1,
                    "reloaded in-flight drop still counts as the fourth cap slot");
            reloadedDrop.discard();
            helper.assertTrue(data.crystalDropFireballs.isEmpty(), "finished reloaded drop leaves the in-flight set");
            for (EndCrystal crystal : List.copyOf(level.getEntitiesOfClass(EndCrystal.class,
                    new AABB(X, 60.0D, -40.0D, X + 64.0D, 90.0D, 40.0D)))) {
                crystal.discard();
            }
            data.forgetChase();
        });
    }

    @GameTest(template = "empty", templateNamespace = DimBlendDragonChase.MODID, batch = "dc_phase_b_crystal_unload")
    public static void worldCrystalVanishesOnLeaveAndLegacyJoin(GameTestHelper helper) {
        ServerLevel level = rotatingLevel(helper);
        DragonChaseSavedData data = DragonChaseSavedData.get(level);
        ChaseWorldCrystals.clear(level);
        data.forgetChase();
        Vec3 targetA = new Vec3(2736.0D, 75.0D, 656.0D);
        Vec3 targetB = new Vec3(2800.0D, 75.0D, 656.0D);
        ChunkPos chunkA = new ChunkPos(BlockPos.containing(targetA));
        ChunkPos chunkB = new ChunkPos(BlockPos.containing(targetB));
        forceChunkWithNeighbors(level, chunkA);
        forceChunkWithNeighbors(level, chunkB);
        whenEntityTicking(helper, level, targetA, targetB, () -> {
            try {
                verifyWorldCrystalLeaveAndLegacyJoin(helper, level, targetA, targetB, chunkA);
                helper.succeed();
            } finally {
                level.setChunkForced(chunkA.x, chunkA.z, false);
                level.setChunkForced(chunkB.x, chunkB.z, false);
            }
        });
    }

    private static void verifyWorldCrystalLeaveAndLegacyJoin(GameTestHelper helper, ServerLevel level, Vec3 targetA,
            Vec3 targetB, ChunkPos chunkA) {
        DragonChaseSavedData data = DragonChaseSavedData.get(level);
        ChaseWorldCrystals.clear(level);
        data.forgetChase();
        UUID dragonId = UUID.randomUUID();
        data.phase = DragonChaseSavedData.Phase.ACTIVE;
        data.dragonId = dragonId;

        ChaseWorldCrystals.land(level, dragonId, targetA);
        EndCrystal crystalA = onlyCrystal(helper, level, targetA);
        helper.assertTrue(level.getEntity(crystalA.getUUID()) == crystalA,
                "crystal A is tracked while its forced chunk is entity-ticking");
        helper.assertTrue(crystalA.getRemovalReason() == null && !crystalA.shouldBeSaved(),
                "live world crystal is unsaved before any leave event");

        // Real NeoForge transition: releasing the forced ticket lets the next ServerChunkCache
        // tick demote the holder (ChunkHolder.updateFutures -> ChunkMap.onFullChunkStatusChange
        // -> PersistentEntitySectionManager.updateChunkStatus) while it iterates the entity
        // section, stopTracking -> ServerLevel.EntityCallbacks.onTrackingEnd posts the leave
        // event on NeoForge.EVENT_BUS. Driving that tick here lets us observe the deferred state
        // before chase tickLifetimes runs.
        helper.assertTrue(level.setChunkForced(chunkA.x, chunkA.z, false), "crystal A chunk ticket is released");
        for (int attempt = 0; attempt < 6 && data.worldCrystalIds.contains(crystalA.getUUID()); attempt++) {
            level.getChunkSource().tick(() -> false, false);
        }
        helper.assertTrue(data.worldCrystalIds.isEmpty()
                && data.worldCrystalSpawnTicks.isEmpty()
                && ChaseWorldCrystals.pillarIds(level, data).length == 0,
                "real tracked-to-hidden transition clears tracking and pillars immediately");
        helper.assertTrue(level.getEntity(crystalA.getUUID()) == null,
                "the hidden crystal leaves the visible entity storage");
        helper.assertTrue(!crystalA.isRemoved() && data.pendingWorldCrystalDiscards.contains(crystalA),
                "still-live crystal from a null-reason visibility leave is queued for deferred discard");
        ChaseWorldCrystals.tickLifetimes(level);
        helper.assertTrue(crystalA.isRemoved() && data.pendingWorldCrystalDiscards.isEmpty(),
                "the next lifetime tick discards the queued crystal outside section iteration");

        ChaseWorldCrystals.land(level, dragonId, targetB);
        EndCrystal crystalB = onlyCrystal(helper, level, targetB);
        helper.assertTrue(level.getEntity(crystalB.getUUID()) == crystalB,
                "crystal B is tracked while its forced chunk is entity-ticking");
        // Entity#setRemoved(UNLOADED_TO_CHUNK) is final and fires the leave event from the
        // section callback while the section is still accessible, so the real listener clears
        // tracking immediately.
        crystalB.setRemoved(Entity.RemovalReason.UNLOADED_TO_CHUNK);
        helper.assertTrue(data.worldCrystalIds.isEmpty() && data.worldCrystalSpawnTicks.isEmpty()
                && data.pendingWorldCrystalDiscards.isEmpty(),
                "UNLOADED_TO_CHUNK leave removes tracking immediately and needs no deferred discard");
        ChaseWorldCrystals.tickLifetimes(level);
        List<EndCrystal> loaded = new ArrayList<>();
        helper.assertTrue(ChaseWorldCrystals.addHealingCrystals(level, data, loaded) == 0 && loaded.isEmpty(),
                "an unloaded crystal never continues healing");

        EndCrystal legacy = new EndCrystal(level, targetB.x + 4.0D, 75.0D, targetB.z);
        legacy.addTag(ChaseWorldCrystals.WORLD_CRYSTAL_TAG);
        helper.assertFalse(level.addFreshEntity(legacy),
                "tagged crystal without a live spawn record is rejected on join");
        helper.assertTrue(legacy.isRemoved() && data.worldCrystalIds.isEmpty(),
                "legacy saved world crystal is discarded cleanly");

        EndCrystal legacyUntagged = new EndCrystal(level, targetB.x + 8.0D, 75.0D, targetB.z);
        data.legacyWorldCrystalIds.add(legacyUntagged.getUUID());
        helper.assertFalse(level.addFreshEntity(legacyUntagged),
                "0.1.0 untagged world crystal is rejected on join");
        helper.assertTrue(legacyUntagged.isRemoved() && data.legacyWorldCrystalIds.isEmpty(),
                "0.1.0 untagged crystal is purged and its legacy id forgotten");
        data.forgetChase();
    }

    @GameTest(template = "empty", templateNamespace = DimBlendDragonChase.MODID, batch = "dc_phase_b_crystal_fireball_hide")
    public static void hiddenCrystalDropKeepsCapSlotUntilRemoved(GameTestHelper helper) {
        ServerLevel level = rotatingLevel(helper);
        DragonChaseSavedData data = DragonChaseSavedData.get(level);
        ChaseWorldCrystals.clear(level);
        data.forgetChase();
        Vec3 launch = new Vec3(2880.0D, ChaseWorldCrystals.LAUNCH_Y, 720.0D);
        Vec3 dropTarget = new Vec3(2880.0D, 75.0D, 725.0D);
        Vec3 crystalBase = new Vec3(2960.0D, 75.0D, 720.0D);
        ChunkPos dropChunk = new ChunkPos(BlockPos.containing(launch));
        ChunkPos crystalChunk = new ChunkPos(BlockPos.containing(crystalBase));
        forceChunkWithNeighbors(level, dropChunk);
        forceChunkWithNeighbors(level, crystalChunk);
        whenEntityTicking(helper, level, launch, crystalBase, () -> {
            try {
                verifyHiddenCrystalDropKeepsCapSlot(helper, level, launch, dropTarget, crystalBase, dropChunk);
                helper.succeed();
            } finally {
                level.setChunkForced(dropChunk.x, dropChunk.z, false);
                level.setChunkForced(crystalChunk.x, crystalChunk.z, false);
            }
        });
    }

    private static void verifyHiddenCrystalDropKeepsCapSlot(GameTestHelper helper, ServerLevel level, Vec3 launch,
            Vec3 dropTarget, Vec3 crystalBase, ChunkPos dropChunk) {
        DragonChaseSavedData data = DragonChaseSavedData.get(level);
        ChaseWorldCrystals.clear(level);
        data.forgetChase();
        UUID dragonId = UUID.randomUUID();
        data.phase = DragonChaseSavedData.Phase.ACTIVE;
        data.dragonId = dragonId;
        data.phaseBTriggered = true;
        long now = Math.max(level.getGameTime(), 1000L);
        data.phaseBShowcaseStartTick = now - 1000L;

        for (int i = 0; i < 3; i++) {
            ChaseWorldCrystals.land(level, dragonId,
                    new Vec3(crystalBase.x + i * 3.0D, crystalBase.y, crystalBase.z));
        }
        helper.assertTrue(data.worldCrystalIds.size() == 3, "three tracked world crystals fill three cap slots");

        ChaseFireball.spawnCrystalDrop(level, dragonId, launch, dropTarget);
        List<ChaseFireball> spawned = level.getEntitiesOfClass(ChaseFireball.class,
                new AABB(launch, launch).inflate(4.0D));
        helper.assertTrue(spawned.size() == 1, "the crystal drop spawns tracked in its ticking chunk");
        ChaseFireball fireball = spawned.getFirst();
        helper.assertTrue(level.getEntity(fireball.getUUID()) == fireball
                && data.crystalDropFireballs.containsKey(fireball.getUUID()),
                "in-flight crystal drop is tracked for the cap");

        // Release the drop's own entity ticket and the forced chunk ticket, then drive the same
        // ServerChunkCache tick: the section goes TICKING -> HIDDEN and posts EntityLeaveLevelEvent
        // with a null removal reason. The drop stays alive and must keep its cap slot.
        ChaseEntityTickets.releaseChase(level, fireball.getUUID());
        helper.assertTrue(level.setChunkForced(dropChunk.x, dropChunk.z, false),
                "crystal drop chunk ticket is released");
        for (int attempt = 0; attempt < 6 && level.getEntity(fireball.getUUID()) != null; attempt++) {
            level.getChunkSource().tick(() -> false, false);
        }
        helper.assertTrue(level.getEntity(fireball.getUUID()) == null && !fireball.isRemoved()
                && data.crystalDropFireballs.containsKey(fireball.getUUID()),
                "visibility loss hides the drop without freeing its cap slot");

        AABB nestBox = new AABB(3080.0D, 65.0D, 720.0D, 3081.0D, 70.0D, 721.0D);
        data.lastNestChunk = null;
        ChaseWorldCrystals.tick(level, data, nestBox, now);
        helper.assertTrue(data.lastNestChunk == null && data.crystalDropFireballs.containsKey(fireball.getUUID()),
                "a visibility-lost fireball still blocks a new drop at the cap");

        // HIDDEN -> UNLOADED_TO_CHUNK calls Entity#setRemoved(UNLOADED_TO_CHUNK) directly: no remove
        // override and no leave event (section is HIDDEN). The next cap check sees isRemoved() and
        // frees the slot.
        fireball.setRemoved(Entity.RemovalReason.UNLOADED_TO_CHUNK);
        helper.assertTrue(data.crystalDropFireballs.containsKey(fireball.getUUID()),
                "hidden-to-unloaded setRemoved fires no leave event, leaving lazy cleanup to the next check");
        data.lastNestChunk = null;
        ChaseWorldCrystals.tick(level, data, nestBox, now);
        helper.assertTrue(!data.crystalDropFireballs.containsKey(fireball.getUUID())
                && data.lastNestChunk != null,
                "the unloaded hidden drop frees its cap slot on the next cap check");

        for (ChaseFireball drop : List.copyOf(data.crystalDropFireballs.values())) {
            drop.discard();
        }
        for (UUID id : List.copyOf(data.worldCrystalIds)) {
            Entity crystal = level.getEntity(id);
            if (crystal != null) {
                crystal.discard();
            }
        }
        ChaseWorldCrystals.clear(level);
        data.forgetChase();
    }

    @GameTest(template = "empty", templateNamespace = DimBlendDragonChase.MODID, batch = "dc_phase_b_crystal_cancel")
    public static void canceledCrystalDropJoinNeverReservesCapSlot(GameTestHelper helper) {
        withTickingSite(helper, level -> {
            DragonChaseSavedData data = DragonChaseSavedData.get(level);
            ChaseWorldCrystals.clear(level);
            data.forgetChase();
            UUID dragonId = UUID.randomUUID();
            data.phase = DragonChaseSavedData.Phase.ACTIVE;
            data.dragonId = dragonId;
            data.phaseBTriggered = true;
            long now = Math.max(level.getGameTime(), 1000L);
            data.phaseBShowcaseStartTick = now - 1000L;
            Vec3 launch = new Vec3(X, ChaseWorldCrystals.LAUNCH_Y, 0.0D);
            Vec3 dropTarget = new Vec3(X, 75.0D, 6.0D);
            AABB nestBox = new AABB(X + 80.0D, 65.0D, 0.0D, X + 81.0D, 70.0D, 1.0D);
            for (int i = 0; i < 3; i++) {
                ChaseWorldCrystals.land(level, dragonId, new Vec3(X - 8.0D + i * 4.0D, 75.0D, 12.0D));
            }
            helper.assertTrue(data.worldCrystalIds.size() == 3, "three world crystals leave one cap slot");

            boolean[] cancelJoins = {true};
            List<ChaseFireball> canceled = new ArrayList<>();
            Consumer<EntityJoinLevelEvent> canceller = event -> {
                if (cancelJoins[0] && event.getEntity() instanceof ChaseFireball fireball
                        && dragonId.equals(fireball.crystalChaseId())) {
                    canceled.add(fireball);
                    event.setCanceled(true);
                }
            };
            NeoForge.EVENT_BUS.addListener(EntityJoinLevelEvent.class, canceller);
            try {
                // (a) Fresh spawn canceled before insertion.
                ChaseFireball.spawnCrystalDrop(level, dragonId, launch, dropTarget);
                helper.assertFalse(canceled.isEmpty(), "join listener canceled the fresh crystal drop");
                ChaseFireball rejected = canceled.getFirst();
                helper.assertTrue(!rejected.isRemoved() && level.getEntity(rejected.getUUID()) == null,
                        "canceled fresh drop never enters the level yet is not marked removed");
                helper.assertTrue(data.crystalDropFireballs.isEmpty(),
                        "canceled fresh drop never enters the in-flight cap map");
                data.lastNestChunk = null;
                ChaseWorldCrystals.tick(level, data, nestBox, now);
                helper.assertTrue(data.lastNestChunk != null && data.crystalDropFireballs.isEmpty(),
                        "canceled fresh drop leaves the last cap slot free");

                // A real drop to save and later reload.
                cancelJoins[0] = false;
                int canceledBefore = canceled.size();
                ChaseFireball.spawnCrystalDrop(level, dragonId, launch, dropTarget);
                List<ChaseFireball> live = crystalDrops(level, SHOT_AREA);
                helper.assertTrue(canceled.size() == canceledBefore && live.size() == 1
                        && data.crystalDropFireballs.size() == 1
                        && data.crystalDropFireballs.containsKey(live.getFirst().getUUID()),
                        "uncanceled crystal drop registers on insertion");
                CompoundTag saved = live.getFirst().saveWithoutId(new CompoundTag());
                live.getFirst().discard();
                helper.assertTrue(data.crystalDropFireballs.isEmpty(), "discarded drop frees its slot");

                // (b) Restored from saved data and canceled before insertion.
                cancelJoins[0] = true;
                int canceledReloads = canceled.size();
                ChaseFireball restored = new ChaseFireball(DragonChaseRegistries.DRAGON_FIREBALL.get(), level);
                restored.load(saved);
                helper.assertFalse(level.addFreshEntity(restored), "canceled reload is rejected from the level");
                helper.assertTrue(canceled.size() == canceledReloads + 1
                        && !restored.isRemoved() && level.getEntity(restored.getUUID()) == null,
                        "canceled reload never enters the level yet is not marked removed");
                helper.assertTrue(data.crystalDropFireballs.isEmpty(),
                        "canceled reload never enters the in-flight cap map");
                data.lastNestChunk = null;
                ChaseWorldCrystals.tick(level, data, nestBox, now);
                helper.assertTrue(data.lastNestChunk != null && data.crystalDropFireballs.isEmpty(),
                        "canceled reload leaves the last cap slot free");

                // Uncancelled reload still registers via onAddedToLevel.
                cancelJoins[0] = false;
                ChaseFireball reloaded = new ChaseFireball(DragonChaseRegistries.DRAGON_FIREBALL.get(), level);
                reloaded.load(saved);
                helper.assertTrue(level.addFreshEntity(reloaded)
                        && data.crystalDropFireballs.size() == 1
                        && data.crystalDropFireballs.get(reloaded.getUUID()) == reloaded,
                        "uncanceled reload registers the saved drop");
                reloaded.discard();
                helper.assertTrue(data.crystalDropFireballs.isEmpty(), "discarded reload frees its slot");
            } finally {
                NeoForge.EVENT_BUS.unregister(canceller);
                for (ChaseFireball drop : List.copyOf(data.crystalDropFireballs.values())) {
                    drop.discard();
                }
                for (UUID id : List.copyOf(data.worldCrystalIds)) {
                    Entity crystal = level.getEntity(id);
                    if (crystal != null) {
                        crystal.discard();
                    }
                }
                ChaseWorldCrystals.clear(level);
                data.forgetChase();
            }
        });
    }

    private static EndCrystal onlyCrystal(GameTestHelper helper, ServerLevel level, Vec3 target) {
        List<EndCrystal> crystals = level.getEntitiesOfClass(EndCrystal.class, new AABB(target, target).inflate(1.0D));
        helper.assertTrue(crystals.size() == 1, "exactly one crystal at " + target);
        return crystals.getFirst();
    }

    private static List<ChaseFireball> crystalDrops(ServerLevel level, AABB area) {
        List<ChaseFireball> drops = new ArrayList<>();
        for (ChaseFireball shot : level.getEntitiesOfClass(ChaseFireball.class, area)) {
            if (shot.saveWithoutId(new CompoundTag()).hasUUID("CrystalChase")) {
                drops.add(shot);
            }
        }
        return drops;
    }

    private static EndCrystal landCrystal(GameTestHelper helper, ServerLevel level, ChaseDragon dragon, Vec3 target) {
        Vec3 from = new Vec3(target.x, ChaseWorldCrystals.LAUNCH_Y, target.z);
        ChaseFireball.spawnCrystalDrop(level, dragon.getUUID(), from, target);
        ChaseFireball fireball = level.getEntitiesOfClass(ChaseFireball.class, SHOT_AREA).getFirst();
        helper.assertTrue(fireball.position().equals(from) && from.y == 136.0D
                && from.y == ChaseWorldCrystals.LAUNCH_Y, "the drop starts at world y=136");
        stepShot(fireball, 10);
        helper.assertTrue(fireball.getY() < from.y && fireball.getY() > target.y, "the drop descends before arrival");
        CompoundTag saved = fireball.saveWithoutId(new CompoundTag());
        fireball = reloadShot(level, fireball, saved);
        stepShot(fireball, saved.getInt("TravelTicks") - saved.getInt("ElapsedTicks"));
        helper.assertTrue(fireball.isRemoved(), "the reloaded descending shot discards exactly at arrival");
        List<EndCrystal> crystals = level.getEntitiesOfClass(EndCrystal.class, new AABB(target, target).inflate(1.0D));
        helper.assertTrue(crystals.size() == 1, "exactly one crystal spawns");
        EndCrystal crystal = crystals.getFirst();
        helper.assertTrue(crystal.getType() == EntityType.END_CRYSTAL && crystal.position().equals(target)
                && !crystal.showsBottom() && crystal.getTags().contains(ChaseWorldCrystals.WORLD_CRYSTAL_TAG)
                && !crystal.shouldBeSaved() && !crystal.getTags().contains(CarCrystalExplosion.CRYSTAL_TAG),
                "the crystal has the exact target, vanilla type, world-crystal tag, never saves, and no base");
        return crystal;
    }

    private static ChaseDragon spawnDragon(GameTestHelper helper, ServerLevel level, DragonChaseSavedData data) {
        data.forgetChase();
        ChaseDragon dragon = ChaseDragon.createChase(level, STATION, 400.0F);
        data.phase = DragonChaseSavedData.Phase.ACTIVE;
        data.dragonId = dragon.getUUID();
        data.musicPhase = ChaseMusicPhase.PHASE_A;
        helper.assertTrue(level.addFreshEntity(dragon), "spawn fixture dragon");
        return dragon;
    }

    private static void startShowcaseWithHit(GameTestHelper helper, ServerLevel level, DragonChaseSavedData data,
            ChaseDragon dragon) {
        helper.assertTrue(dragon.hurt(level.damageSources().magic(), 1.0F), "threshold hit lands");
        helper.assertTrue(dragon.mode() == Mode.CHASE_SHOWCASE && data.phaseBTriggered
                && data.musicPhase == ChaseMusicPhase.PHASE_B && data.phaseBShowcaseStartTick == level.getGameTime(),
                "damage starts the introduction in the same call as the Phase B music");
        float health = dragon.getHealth();
        helper.assertFalse(dragon.hurt(level.damageSources().genericKill(), Float.MAX_VALUE),
                "even kill-type damage is blocked during the introduction");
        helper.assertTrue(dragon.getHealth() == health, "blocked damage leaves health unchanged");
    }

    private static ChaseDragon reloadDragon(GameTestHelper helper, ServerLevel level, DragonChaseSavedData data,
            ChaseDragon original) {
        CompoundTag saved = original.saveWithoutId(new CompoundTag());
        data.dragonId = null;
        original.discard();
        ChaseDragon restored = ChaseDragon.createChase(level, original.position(), original.getMaxHealth());
        restored.load(saved);
        data.dragonId = restored.getUUID();
        helper.assertTrue(level.addFreshEntity(restored), "reload fixture dragon");
        stepDragon(restored, 1);
        helper.assertTrue(restored.saveWithoutId(new CompoundTag()).getInt("ShowcaseTicks") == saved.getInt("ShowcaseTicks"),
                "reload without anchors holds showcase progress");
        restored.setChaseAnchors(NEST, TRAIN);
        return restored;
    }

    private static ChaseFireball reloadShot(ServerLevel level, ChaseFireball original, CompoundTag saved) {
        original.discard();
        ChaseFireball restored = new ChaseFireball(DragonChaseRegistries.DRAGON_FIREBALL.get(), level);
        restored.load(saved);
        level.addFreshEntity(restored);
        return restored;
    }

    private static void stepDragon(ChaseDragon dragon, int ticks) {
        for (int tick = 0; tick < ticks; tick++) {
            dragon.tickCount++;
            dragon.aiStep();
        }
    }

    private static void stepShot(ChaseFireball shot, int ticks) {
        for (int tick = 0; tick < ticks && !shot.isRemoved(); tick++) {
            shot.tickCount++;
            shot.tick();
        }
    }

    private static ServerLevel rotatingLevel(GameTestHelper helper) {
        ServerLevel level = helper.getLevel().getServer().getLevel(DimBlendRegistries.ROTATING_LEVEL);
        helper.assertTrue(level != null, "fixture loads rotating dimension");
        return level;
    }

    /** Pre-generates the 5x5 FULL ring and forces {@code chunk} so it can promote to ENTITY_TICKING. */
    private static void forceChunkWithNeighbors(ServerLevel level, ChunkPos chunk) {
        for (int x = chunk.x - 2; x <= chunk.x + 2; x++) {
            for (int z = chunk.z - 2; z <= chunk.z + 2; z++) {
                level.getChunk(x, z);
            }
        }
        level.setChunkForced(chunk.x, chunk.z, true);
    }

    private static void whenEntityTicking(GameTestHelper helper, ServerLevel level, Vec3 a, Vec3 b, Runnable action) {
        if (level.isPositionEntityTicking(BlockPos.containing(a))
                && level.isPositionEntityTicking(BlockPos.containing(b))) {
            action.run();
            return;
        }
        helper.runAfterDelay(1, () -> whenEntityTicking(helper, level, a, b, action));
    }

    private static void withTickingSite(GameTestHelper helper, Consumer<ServerLevel> test) {
        ServerLevel level = rotatingLevel(helper);
        ChunkPos center = new ChunkPos(BlockPos.containing(STATION));
        for (int x = center.x - 4; x <= center.x + 4; x++) {
            for (int z = center.z - 3; z <= center.z + 2; z++) {
                level.getChunk(x, z);
            }
        }
        level.setChunkForced(center.x, center.z, true);
        runWhenTicking(helper, level, center, test);
    }

    private static void runWhenTicking(GameTestHelper helper, ServerLevel level, ChunkPos center,
            Consumer<ServerLevel> test) {
        if (!level.isPositionEntityTicking(BlockPos.containing(STATION))) {
            helper.runAfterDelay(1, () -> runWhenTicking(helper, level, center, test));
            return;
        }
        try {
            test.accept(level);
            helper.succeed();
        } finally {
            level.setChunkForced(center.x, center.z, false);
        }
    }

    private PhaseBGameTests() {
    }
}
