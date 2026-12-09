package dimblend.dragonchase.chase;

import dimblend.DimBlendRegistries;
import dimblend.dragonchase.DimBlendDragonChase;
import dimblend.dragonchase.DragonChaseRegistries;
import dimblend.dragonchase.carriage.CarCrystalExplosion;
import dimblend.dragonchase.entity.ChaseDragon;
import dimblend.dragonchase.entity.ChaseDragonHandle.Mode;
import dimblend.dragonchase.entity.ChaseFireball;
import dimblend.dragonchase.music.ChaseMusicPhase;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@PrefixGameTestTemplate(false)
public final class PhaseBGameTests {
    private static final double X = 2408.0D;
    private static final Vec3 NEST = new Vec3(X + 40.0D, 64.0D, 0.0D);
    private static final Vec3 TRAIN = new Vec3(X - 40.0D, 64.0D, 0.0D);
    private static final Vec3 STATION = new Vec3(X, 74.0D, 0.0D);
    private static final AABB SHOT_AREA = new AABB(X - 48.0D, 60.0D, -24.0D, X + 48.0D, 130.0D, 24.0D);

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
            helper.assertTrue(data.worldCrystalIds.contains(crystal.getUUID()) && data.pendingCarKind == null,
                    "arrival registers the world crystal and does not queue a carriage");
            List<EndCrystal> loaded = new ArrayList<>();
            helper.assertTrue(ChaseWorldCrystals.addHealingCrystals(level, data, loaded) == 1
                    && loaded.equals(List.of(crystal)), "world crystal is both one healing unit and a beam target");
            dragon.setHealth(100.0F);
            dragon.tickCount = 20;
            dragon.aiStep();
            helper.assertTrue(dragon.getHealth() == 101.0F, "one world crystal heals one point per second");

            crystal.hurt(level.damageSources().magic(), 1.0F);
            helper.assertTrue(crystal.isRemoved() && data.worldCrystalIds.isEmpty(),
                    "destroyed crystal is instantly pruned from saved tracking");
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
            survivor.discard();
            dragon.discard();
        });
    }

    private static EndCrystal landCrystal(GameTestHelper helper, ServerLevel level, ChaseDragon dragon, Vec3 target) {
        Vec3 from = new Vec3(target.x, ChaseWorldCrystals.LAUNCH_Y, target.z);
        ChaseFireball.spawnCrystalDrop(level, dragon.getUUID(), from, target);
        ChaseFireball fireball = level.getEntitiesOfClass(ChaseFireball.class, SHOT_AREA).getFirst();
        helper.assertTrue(fireball.position().equals(from) && from.y == 128.0D, "the drop starts at world y=128");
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
                && !crystal.showsBottom() && !crystal.getTags().contains(CarCrystalExplosion.CRYSTAL_TAG),
                "the crystal has the exact target, vanilla type and explosion behavior, and no base");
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

    private static void withTickingSite(GameTestHelper helper, Consumer<ServerLevel> test) {
        ServerLevel level = helper.getLevel().getServer().getLevel(DimBlendRegistries.ROTATING_LEVEL);
        helper.assertTrue(level != null, "fixture loads rotating dimension");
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
