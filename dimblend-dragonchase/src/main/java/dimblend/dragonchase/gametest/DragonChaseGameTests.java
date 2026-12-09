package dimblend.dragonchase.gametest;

import com.crystaelix.simurail.content.automatic_coupler.AutomaticCouplerBlockEntity;
import com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity;
import com.crystaelix.simurail.content.bogey.PhysicsBogeyControlMode;
import com.simibubi.create.content.trains.track.ITrackBlock;
import com.simibubi.create.content.trains.track.TrackPropagator;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.api.sublevel.ticket.SubLevelLoadingTicketType;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import dimblend.api.CorridorRails;
import dimblend.api.MinimumSpeedState;
import dimblend.api.NonCrewCarriages;
import dimblend.api.RegionLanes;
import dimblend.api.RegionOverrides;
import dimblend.api.WarpGateColumns;
import dimblend.dragonchase.DimBlendDragonChase;
import dimblend.dragonchase.DragonChaseRegistries;
import dimblend.dragonchase.block.DragonChaseBlocks;
import dimblend.dragonchase.carriage.CarCrystalExplosion;
import dimblend.dragonchase.carriage.CarRegistry;
import dimblend.dragonchase.carriage.CarRules;
import dimblend.dragonchase.carriage.DragonCarriages;
import dimblend.dragonchase.chase.ChaseDirector;
import dimblend.dragonchase.chase.DragonChaseSavedData;
import dimblend.dragonchase.entity.ChaseDragon;
import dimblend.dragonchase.entity.ChaseDragonHandle;
import dimblend.dragonchase.entity.ChaseFireball;
import dimblend.dragonchase.structure.CarBlocks;
import dimblend.dragonchase.structure.CarKind;
import dimblend.dragonchase.structure.CarMotion;
import dimblend.dragonchase.structure.CarPlans;
import dimblend.dragonchase.structure.DragonCars;
import dimblend.dragonchase.structure.NestRewardTable;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import dimblend.dragonchase.chase.PhaseBGameTests;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.GenerationChunkHolder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.util.Mth;
import net.minecraft.util.StaticCache2D;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.chunk.status.ChunkPyramid;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.BuiltinStructureSets;
import net.minecraft.world.level.levelgen.structure.BuiltinStructures;
import net.minecraft.world.level.levelgen.structure.StructureCheck;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.levelgen.structure.structures.EndCityPieces;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3d;
import org.jetbrains.annotations.Nullable;

/**
 * End-to-end checks of the chase that a pure unit test cannot see: a real Sable
 * sub-level assembly, the real {@code PhysicsBogeyBlockEntity}, the real rotating dimension's
 * worldgen and the real entity damage budget.
 *
 * <p><b>Their own world.</b> The suite only runs under {@code -PwithDragonChaseGameTest}, which
 * adds the {@code dragonChaseFixture} resource set: the rotating dimension in the {@code
 * minecraft:flat} preset and the {@code dimblend_dragonchase:empty} structure template. Neither
 * resource exists in a normal build, so the published jar cannot ship a test world.
 *
 * <p><b>Absolute sites, not template coordinates.</b> The template is empty and every structure is
 * placed at fixed corridor coordinates in {@code dimblend:rotating} — the same shape
 * {@code ChassisGameTests} uses. Each site owns its own X so two tests never fight over the same
 * blocks, and every test removes what it built before it succeeds.
 *
 * <p><b>Batches are per concern.</b> One batch per test keeps the director state machine
 * ({@link DragonChaseSavedData}) from being rewritten while another test inspects a build: the
 * director ticks the shared save every server tick, so a test that leaves {@code ACTIVE} state
 * behind would be read by the next batch in the same level.
 */
@PrefixGameTestTemplate(false)
public final class DragonChaseGameTests {
    /** The corridor every car is built in (the same key every other DimBlend feature resolves). */
    private static final ResourceKey<Level> ROTATING =
            ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse("dimblend:rotating"));

    /** Rails sit at this Y in the corridor; assemblies start one block above. */
    private static final int TRACK_Y = 64;

    /** The nest's fixed test site, far from every other site. */
    private static final int NEST_X = 512;
    /** The brake car and the crystal car, 64 blocks apart so their couplers cannot find each other. */
    private static final int BRAKE_X = 1024;
    private static final int CRYSTAL_X = 1088;
    /** The dragon / fireball site. */
    private static final int DRAGON_X = 1536;
    /** The retreat / forward-shot / catch-up site (spans RETREAT_X - 112 .. RETREAT_X + 16). */
    private static final int RETREAT_X = 2048;
    /** A random-drawn region (the only kind an override may target) that no test has generated. */
    private static final int FORCED_END_REGION = 90;

    public static void register(RegisterGameTestsEvent event) {
        event.register(DragonChaseGameTests.class);
        // §3.4 batch 1204: held breath curtains keep their own world-level checks beside this suite
        // (same fixture, same -PwithDragonChaseGameTest gate, separate batches).
        event.register(ChaseBreathCurtainGameTests.class);
        event.register(PhaseBGameTests.class);
    }

    private static ServerLevel rotating(GameTestHelper helper) {
        ServerLevel level = helper.getLevel().getServer().getLevel(ROTATING);
        helper.assertTrue(level != null, "the rotating dimension must be loaded by the fixture preset");
        return level;
    }

    /**
     * Forces (or releases) every chunk a car or entity at {@code centerX} touches, pre-generates
     * the 2-chunk {@code ChunkStatus.FULL} ring {@code ChunkMap#prepareEntityTickingChunk} requires
     * before promoting a forced chunk to {@code FullChunkStatus.ENTITY_TICKING}, and binds the
     * generated track to Create's graph.
     *
     * <p>{@code setChunkForced} is required in {@code dimblend:rotating} because GameTestServer has
     * no players there: a plain {@code getChunk} has no ticket, so the next {@code chunkSource.tick}
     * unloads the chunk, unloading both vanilla entities ({@code UNLOADED_TO_CHUNK}) and
     * non-force-loaded Sable cars ({@code SubLevelHoldingChunkMap#processUnload}). Forcing world
     * chunks simulates a player's tracking window without adding a {@code SubLevelLoadingTicket} to
     * the car itself.
     */
    private static void forceSite(ServerLevel level, int centerX, boolean forced) {
        int minCoreX = (centerX - 16) >> 4;
        int maxCoreX = (centerX + 16) >> 4;
        if (forced) {
            for (int x = minCoreX - 2; x <= maxCoreX + 2; x++) {
                for (int z = -3; z <= 2; z++) {
                    level.getChunk(x, z);
                }
            }
        }
        for (int x = minCoreX; x <= maxCoreX; x++) {
            for (int z = -2; z <= 1; z++) {
                level.setChunkForced(x, z, forced);
            }
        }
        if (forced) {
            BlockPos rail = new BlockPos(centerX, TRACK_Y, 0);
            if (CorridorRails.isGeneratedTrack(level, rail)) {
                TrackPropagator.onRailAdded(level, rail, level.getBlockState(rail));
            }
        }
    }

    private static void whenEntityTicking(
            GameTestHelper helper, ServerLevel level, BlockPos a, BlockPos b, Runnable action) {
        if (level.isPositionEntityTicking(a) && level.isPositionEntityTicking(b)) {
            action.run();
            return;
        }
        helper.runAfterDelay(1, () -> whenEntityTicking(helper, level, a, b, action));
    }

    private static void preloadPlot(ServerLevel level, ServerSubLevel car) {
        var box = car.getPlot().getBoundingBox();
        for (int cx = box.minX() >> 4; cx <= box.maxX() >> 4; cx++) {
            for (int cz = box.minZ() >> 4; cz <= box.maxZ() >> 4; cz++) {
                level.getChunk(cx, cz);
            }
        }
    }

    @Nullable
    private static PhysicsBogeyBlockEntity bogeyOf(ServerLevel level, ServerSubLevel car, CarKind kind) {
        BlockPos pos = CarMotion.plotPos(car, CarPlans.of(kind).bogey());
        return level.getBlockEntity(pos) instanceof PhysicsBogeyBlockEntity bogey ? bogey : null;
    }

    private static String keyOf(Holder<Biome> biome) {
        return biome.unwrapKey().map(key -> key.location().toString()).orElse("<unregistered>");
    }

    // ------------------------------------------------------------------------------------------
    // 1. Director: nest assembly, kill rewards, WON phase survival (§3.3, §3.6)
    // ------------------------------------------------------------------------------------------

    /**
     * Assembles the real nest, kills a chase without a dragon and proves the nest survives the
     * post-kill lose check.
     *
     * <p>The regression this pins is P0-1: {@code Phase.WON} used to run the ACTIVE lose check, so
     * the rewarded nest was deleted on the first tick without a car behind it — exactly the moment
     * a victorious player slows down to open the shulker box (§3.6 says the failure rule no longer
     * applies after the kill).
     */
    @GameTest(template = "empty", templateNamespace = DimBlendDragonChase.MODID,
            batch = "dc_director", timeoutTicks = 200)
    public static void nestAssemblyRewardsAndWonPhaseSurvival(GameTestHelper helper) {
        ServerLevel level = rotating(helper);
        forceSite(level, NEST_X, true);
        helper.assertTrue(DragonCars.footprintReady(level, CarKind.NEST, NEST_X),
                "the nest footprint must be a full loaded chunk set before the build");

        ServerSubLevel nest = DragonCars.buildNest(level, NEST_X);
        helper.assertTrue(nest != null, "the nest assembles on generated corridor track");
        if (nest == null) {
            forceSite(level, NEST_X, false);
            return;
        }
        preloadPlot(level, nest);
        helper.assertTrue(DragonCarriages.kindOf(level, nest.getUniqueId()) == CarKind.NEST,
                "the assembled nest is registered as CarKind.NEST");
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        helper.assertTrue(container != null, "Sable must have a sub-level container in the corridor");
        if (container == null) {
            forceSite(level, NEST_X, false);
            return;
        }
        helper.assertTrue(container.collectForceLoadedSubLevels().stream()
                        .anyMatch(car -> car.getUniqueId().equals(nest.getUniqueId())),
                "the nest carries a force-load ticket for the whole chase");
        helper.assertTrue(NonCrewCarriages.ids(level).contains(nest.getUniqueId()),
                "the nest is reported as a non-crew carriage to every other DimBlend feature");

        DragonChaseSavedData data = DragonChaseSavedData.get(level);
        data.phase = DragonChaseSavedData.Phase.ACTIVE;
        data.nestId = nest.getUniqueId();
        data.nestCenterX = NEST_X;
        data.generation = 1;
        data.graceUntil = 0L;

        ChaseDirector.killChase(level, data);
        helper.assertTrue(data.phase == DragonChaseSavedData.Phase.WON,
                "the kill moves the chase to WON, got " + data.phase);
        helper.assertTrue(data.generation == 2, "the kill bumps the generation once, got " + data.generation);
        helper.assertTrue(container.getAllTickets().containsKey(nest.getUniqueId()),
                "victory retains the nest ticket until gate removal");
        ChaseDirector.killChase(level, data);
        helper.assertTrue(data.generation == 2,
                "a repeated kill cannot reward or bump twice, got " + data.generation);

        assertNestRewards(helper, level, nest);

        // Five real server ticks with graceAlreadyElapsed and no car behind the nest: every tick
        // used to end in failChase here, deleting the nest and its rewards.
        helper.runAfterDelay(5, () -> {
            helper.assertTrue(data.phase == DragonChaseSavedData.Phase.WON,
                    "WON must survive the lose check with nothing behind the nest, got " + data.phase);
            helper.assertTrue(container.getSubLevel(nest.getUniqueId()) != null && !nest.isRemoved(),
                    "the rewarded nest must not be deleted after the kill (P0-1)");
            ChaseDirector.debugReset(level);
            forceSite(level, NEST_X, false);
            helper.succeed();
        });
    }

    @GameTest(template = "empty", templateNamespace = DimBlendDragonChase.MODID,
            batch = "dc_victory_floor", timeoutTicks = 200)
    public static void wonFloorFollowsTheNestCoupler(GameTestHelper helper) {
        ServerLevel level = rotating(helper);
        forceSite(level, NEST_X, true);
        ServerSubLevel nest = DragonCars.buildNest(level, NEST_X);
        helper.assertTrue(nest != null, "the nest assembles");
        preloadPlot(level, nest);

        BlockPos couplerPos = new BlockPos(NEST_X - 13, TRACK_Y + 3, 0);
        BlockPos base = couplerPos.below();
        CarPlans.Cell eastCoupler = CarPlans.of(CarKind.NEST).couplers().getLast();
        level.setBlockAndUpdate(base, Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(couplerPos, CarBlocks.stateFor(eastCoupler));
        ServerSubLevel playerCar = SubLevelAssemblyHelper.assembleBlocks(level, base, List.of(base, couplerPos),
                new BoundingBox3i(new BoundingBox(base.getX(), base.getY(), base.getZ(),
                        couplerPos.getX(), couplerPos.getY(), couplerPos.getZ())));
        playerCar.updateBoundingBox();
        playerCar.forceUpdateGlobalBounds();
        preloadPlot(level, playerCar);

        BlockPos nestCouplerPos = CarMotion.plotPos(nest, CarPlans.of(CarKind.NEST).couplers().getFirst());
        var nestCoupler = (AutomaticCouplerBlockEntity) level.getBlockEntity(nestCouplerPos);
        var playerCoupler = (AutomaticCouplerBlockEntity) level.getBlockEntity(playerCar.getPlot().getCenterBlock().above());
        helper.assertTrue(nestCoupler != null && playerCoupler != null, "both couplers exist in the assembled plots");
        nestCoupler.setPartner(playerCoupler.getBlockPos());
        helper.assertTrue(!NonCrewCarriages.ids(level).contains(playerCar.getUniqueId()),
                "the second car is an ordinary player assembly");

        DragonChaseSavedData data = setWonNest(level, nest, 0);
        data.targetCarId = playerCar.getUniqueId();
        helper.assertTrue(level.players().isEmpty(), "there is no encounter crew aboard");
        stopCar(helper, nest);
        stopCar(helper, playerCar);
        directorTick(level);
        assertFloor(helper, level, nest);
        assertFloor(helper, level, playerCar);

        nestCoupler.removePartner();
        stopCar(helper, nest);
        stopCar(helper, playerCar);
        directorTick(level);
        assertFloor(helper, level, nest);
        helper.assertTrue(MinimumSpeedState.brakeFloor(level, playerCar.getUniqueId()) == 0.0
                        && Math.abs(CarMotion.velocity(playerCar).x) < 1.0E-4,
                "the detached target car immediately stays stopped and can use its parking brake");

        ChaseDirector.debugReset(level);
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        container.removeSubLevel(playerCar, SubLevelRemovalReason.REMOVED);
        forceSite(level, NEST_X, false);
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = DimBlendDragonChase.MODID,
            batch = "dc_flush_gate", timeoutTicks = 200)
    public static void wonNestDissolvesAtTheFlushGateFace(GameTestHelper helper) {
        ServerLevel level = rotating(helper);
        int endRegion = 32;
        int slabX = (endRegion + 1) * RegionLanes.bandSize(level);
        level.getChunk(slabX >> 4, 0);
        ServerSubLevel nest = gateTestNest(helper, level, endRegion);
        moveNestNoseTo(nest, slabX);
        AABB box = nest.boundingBox().toMojang();
        helper.assertTrue(Math.abs(box.maxX - slabX) < 1.0E-7, "the nest is flush with the west gate face");
        helper.assertTrue(!WarpGateColumns.touchesGate(level, box), "the nest does not overlap the gate blocks");
        helper.assertTrue(WarpGateColumns.touchesGate(level, box.move(0.01, 0.0, 0.0)),
                "the loaded corridor has a gate directly in front of the nest");
        assertGateDissolve(helper, level, nest);
    }

    @GameTest(template = "empty", templateNamespace = DimBlendDragonChase.MODID,
            batch = "dc_unloaded_gate", timeoutTicks = 200)
    public static void wonNestSurvivesEndToEndButDissolvesBeyondAnUnloadedExit(GameTestHelper helper) {
        ServerLevel level = rotating(helper);
        int origin = 92;
        int bandSize = RegionLanes.bandSize(level);
        helper.assertTrue(RegionOverrides.forceLane(level.getServer(), origin, RegionOverrides.Override.END_BARREN)
                        && RegionOverrides.forceLane(level.getServer(), origin + 1, RegionOverrides.Override.END_BARREN),
                "both test bands are End");
        ServerSubLevel nest = gateTestNest(helper, level, origin);
        moveNestNoseTo(nest, (origin + 1) * bandSize + 4);
        directorTick(level);
        helper.assertTrue(DragonChaseSavedData.get(level).phase == DragonChaseSavedData.Phase.WON && !nest.isRemoved(),
                "a same-lane seam leaves the won nest running");

        int firstNonEnd = origin + 2;
        while ("end".equals(RegionLanes.laneName(level, firstNonEnd))) {
            firstNonEnd++;
        }
        int slabX = firstNonEnd * bandSize;
        helper.assertTrue(level.getChunkSource().getChunkNow(slabX >> 4, 0) == null,
                "the exit chunk has never been loaded");
        moveNestNoseTo(nest, slabX + 32);
        helper.assertTrue(nest.boundingBox().minX() > slabX + 1.0,
                "the nest appears wholly past the blocking seam as on reload");
        assertGateDissolve(helper, level, nest);
    }

    private static DragonChaseSavedData setWonNest(ServerLevel level, ServerSubLevel nest, int originRegion) {
        DragonChaseSavedData data = DragonChaseSavedData.get(level);
        data.prologueUsed = true;
        data.phase = DragonChaseSavedData.Phase.WON;
        data.nestId = nest.getUniqueId();
        data.nestRegion = originRegion;
        data.nestCenterX = Mth.floor(nest.boundingBox().toMojang().getCenter().x);
        data.graceUntil = 0L;
        return data;
    }

    private static void directorTick(ServerLevel level) {
        ChaseDirector.onLevelTick(new LevelTickEvent.Post(() -> true, level));
    }

    private static void stopCar(GameTestHelper helper, ServerSubLevel car) {
        helper.assertTrue(CarMotion.setVelocity(car, 0.0, 0.0, 0.0), "the car has a valid rigid body");
    }

    private static void assertFloor(GameTestHelper helper, ServerLevel level, ServerSubLevel car) {
        helper.assertTrue(MinimumSpeedState.brakeFloor(level, car.getUniqueId()) == 2.0
                        && Math.abs(CarMotion.velocity(car).x - 2.0) < 1.0E-4,
                "the nest coupler chain receives the 2 m/s floor, car " + car.getUniqueId());
    }

    private static ServerSubLevel gateTestNest(GameTestHelper helper, ServerLevel level, int originRegion) {
        forceSite(level, NEST_X, true);
        ServerSubLevel nest = DragonCars.buildNest(level, NEST_X);
        helper.assertTrue(nest != null, "the gate test nest assembles");
        preloadPlot(level, nest);
        setWonNest(level, nest, originRegion);
        stopCar(helper, nest);
        return nest;
    }

    private static void moveNestNoseTo(ServerSubLevel nest, double maxX) {
        var pose = nest.logicalPose();
        pose.position().add(maxX - nest.boundingBox().maxX(), 0.0, 0.0);
        RigidBodyHandle.of(nest).teleport(pose.position(), pose.orientation());
        nest.updateBoundingBox();
        nest.forceUpdateGlobalBounds();
    }

    private static void assertGateDissolve(GameTestHelper helper, ServerLevel level, ServerSubLevel nest) {
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        var id = nest.getUniqueId();
        helper.assertTrue(container.collectForceLoadTickets().getOrDefault(nest, Set.of()).stream()
                        .anyMatch(ticket -> ticket.type() == SubLevelLoadingTicketType.COMMAND_FORCED),
                "the nest starts with a COMMAND_FORCED ticket");
        directorTick(level);
        helper.assertTrue(DragonChaseSavedData.get(level).phase == DragonChaseSavedData.Phase.IDLE
                        && DragonCarriages.isDissolvingNest(level, id),
                "the blocking seam begins the dissolve");
        helper.runAfterDelay(12, () -> {
            helper.assertTrue(nest.isRemoved() && container.getSubLevel(id) == null,
                    "the dissolve removes the actual Sable sub-level");
            helper.assertTrue(!container.getAllTickets().containsKey(id),
                    "the dissolve releases the persistent COMMAND_FORCED ticket");
            ChaseDirector.debugReset(level);
            forceSite(level, NEST_X, false);
            helper.succeed();
        });
    }

    /** The twenty ore cells and the shulker box, read from the nest's own plot. */
    private static void assertNestRewards(GameTestHelper helper, ServerLevel level, ServerSubLevel nest) {
        CarPlans.Plan plan = CarPlans.of(CarKind.NEST);
        helper.assertTrue(plan.oreCells().size() == 20,
                "the nest drawing has twenty ore cells, got " + plan.oreCells().size());
        Map<String, Integer> expected = Map.of(
                "minecraft:copper_block", 2,
                "minecraft:iron_block", 8,
                "create:zinc_block", 5,
                "minecraft:gold_block", 2,
                "minecraft:diamond_block", 2,
                "minecraft:netherite_block", 1);
        Map<String, Integer> counted = new HashMap<>();
        for (CarPlans.Cell cell : plan.oreCells()) {
            BlockPos pos = CarMotion.plotPos(nest, cell);
            BlockState state = level.getBlockState(pos);
            helper.assertTrue(!state.isAir(), "ore cell " + pos + " must hold its storage block");
            counted.merge(BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString(), 1, Integer::sum);
        }
        helper.assertTrue(counted.equals(expected),
                "the twenty reward blocks are exactly the table's, got " + counted);

        CarPlans.Cell chest = plan.chestCell();
        helper.assertTrue(chest != null, "the nest drawing has a chest cell");
        if (chest == null) {
            return;
        }
        BlockPos chestPos = CarMotion.plotPos(nest, chest);
        helper.assertTrue(level.getBlockState(chestPos).is(CarBlocks.block(CarBlocks.SHULKER_BOX)),
                "the chest cell holds a shulker box");
        BlockEntity blockEntity = level.getBlockEntity(chestPos);
        helper.assertTrue(blockEntity instanceof RandomizableContainerBlockEntity,
                "the shulker box has a container block entity");
        if (!(blockEntity instanceof RandomizableContainerBlockEntity box)) {
            return;
        }
        helper.assertTrue(box.getContainerSize() == NestRewardTable.SHULKER_SLOTS,
                "a shulker box has " + NestRewardTable.SHULKER_SLOTS + " slots, got " + box.getContainerSize());
        int filled = 0;
        for (int slot = 0; slot < box.getContainerSize(); slot++) {
            if (!box.getItem(slot).isEmpty()) {
                filled++;
            }
        }
        helper.assertTrue(filled > 0, "the shulker box is stocked, filled slots " + filled);
    }

    // ------------------------------------------------------------------------------------------
    // 2. Cars: brake wiring, crystal spawning and the fall-away launch (§3.5)
    // ------------------------------------------------------------------------------------------

    /**
     * Builds a brake car and a crystal car, checks their assembled wiring, then falls the brake car
     * away and proves the bogey is released before the 45° launch.
     */
    @GameTest(template = "empty", templateNamespace = DimBlendDragonChase.MODID,
            batch = "dc_cars", timeoutTicks = 200)
    public static void brakeAndCrystalCarsAssembleAndFallAway(GameTestHelper helper) {
        ServerLevel level = rotating(helper);
        forceSite(level, BRAKE_X, true);
        forceSite(level, CRYSTAL_X, true);

        // Let DistanceManager promote the forced corridor chunks to ENTITY_TICKING before spawning
        // crystals and stepping non-force-loaded sub-levels.
        helper.runAfterDelay(2, () -> {
            ServerSubLevel brake = DragonCars.buildBrakeCar(level, BRAKE_X, 0.0D);
            ServerSubLevel crystal = DragonCars.buildCrystalCar(level, CRYSTAL_X, 0.0D);
            helper.assertTrue(brake != null, "the brake car assembles");
            helper.assertTrue(crystal != null, "the crystal car assembles");
            if (brake == null || crystal == null) {
                forceSite(level, BRAKE_X, false);
                forceSite(level, CRYSTAL_X, false);
                return;
            }
            preloadPlot(level, brake);
            preloadPlot(level, crystal);
            ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
            helper.assertTrue(container != null, "Sable must have a sub-level container in the corridor");
            if (container == null) {
                forceSite(level, BRAKE_X, false);
                forceSite(level, CRYSTAL_X, false);
                return;
            }
            helper.assertTrue(container.collectForceLoadedSubLevels().stream()
                            .noneMatch(car -> car.getUniqueId().equals(brake.getUniqueId())),
                    "the brake car is deliberately not force-loaded (§3.5)");
            helper.assertTrue(container.collectForceLoadedSubLevels().stream()
                            .noneMatch(car -> car.getUniqueId().equals(crystal.getUniqueId())),
                    "the crystal car is deliberately not force-loaded (§3.5)");

            CarPlans.Plan brakePlan = CarPlans.of(CarKind.BRAKE);
            BlockPos lampPos = CarMotion.plotPos(brake, brakePlan.lamp());
            helper.assertTrue(level.getBlockState(lampPos).is(CarBlocks.block(CarBlocks.REDSTONE_LAMP)),
                    "the brake car's lamp cell holds a redstone lamp");
            helper.assertTrue(level.getBlockState(lampPos).getValue(BlockStateProperties.LIT),
                    "the primed redstone signal must light the lamp");
            PhysicsBogeyBlockEntity bogey = bogeyOf(level, brake, CarKind.BRAKE);
            helper.assertTrue(bogey != null, "the brake car has a physics bogey");
            if (bogey == null) {
                forceSite(level, BRAKE_X, false);
                forceSite(level, CRYSTAL_X, false);
                return;
            }
            helper.assertTrue(bogey.getOptions().enabled, "the assembled bogey starts enabled");
            helper.assertTrue(bogey.getOptions().controlMode == PhysicsBogeyControlMode.BRAKING,
                    "the bogey brakes from the redstone signal it reads, mode " + bogey.getOptions().controlMode);

            List<EndCrystal> crystals = DragonCarriages.aliveCrystals(level);
            helper.assertTrue(!crystals.isEmpty() && crystals.size() <= 4,
                    "the crystal car grows 1-4 end crystals, got " + crystals.size());
            helper.assertTrue(DragonCarriages.healingCrystalCount(level) >= 1,
                    "the live crystals are counted for the dragon's unlimited-range heal, got "
                            + DragonCarriages.healingCrystalCount(level));

            // §3.5: the crystals ride one cell higher than the campfire (y+2 from the pedestal base,
            // i.e. one more than the original y+1) and are tagged at spawn, so the blast can tell
            // them apart from a crystal a player placed.
            CarRegistry.Car crystalRecord = CarRegistry.get(level).find(crystal.getUniqueId());
            helper.assertTrue(crystalRecord != null, "the crystal car has a registry record");
            if (crystalRecord != null) {
                List<CarRegistry.Crystal> slots = crystalRecord.crystals;
                helper.assertTrue(!slots.isEmpty(),
                        "the record tracks the crystals the assembler spawned, got " + slots.size());
                // C3: the pedestal stands ON the deck, not in it. Each crystal's campfire must occupy
                // dy 1 and the deck cell right under it (dy 0) must still be solid deck — neither air
                // nor the campfire itself (the older layout sank the campfire into the deck cell).
                // Coordinates: LevelPlot#getCenterBlock puts the plot anchor at Y = (min+max)/2
                // (Sable LevelPlot.java:133-139), so the whole car's Y is re-anchored there instead of
                // staying at the world-space DECK_Y; "y65/y66/y67" are the pre-assembly world values,
                // and dy is the only honest coordinate inside the plot.
                Block campfire = DragonChaseBlocks.OBSIDIAN_SOUL_CAMPFIRE.get();
                Block deckBlock = CarBlocks.block(CarBlocks.SLAB);
                for (CarRegistry.Crystal slot : slots) {
                    helper.assertTrue(slot.dy() == 2,
                            "a crystal sits two cells above the campfire base (y+2, one higher than the"
                                    + " original y+1), dy " + slot.dy());
                    BlockPos campfirePos = CarMotion.plotPos(crystal, slot.dx(), 1, slot.dz());
                    helper.assertTrue(level.getBlockState(campfirePos).is(campfire),
                            "every crystal (dy " + slot.dy() + ") must stand on a campfire at dy 1, but "
                                    + campfirePos + " holds " + level.getBlockState(campfirePos));
                }

                int campfireCells = 0;
                for (CarPlans.Cell endCell : CarPlans.of(CarKind.CRYSTAL).endCells()) {
                    helper.assertTrue(endCell.dy() == 0,
                            "the crystal car's end-stone cells are deck cells (dy 0), dy " + endCell.dy());
                    BlockPos deckPos = CarMotion.plotPos(crystal, endCell.dx(), 0, endCell.dz());
                    BlockPos campfirePos = CarMotion.plotPos(crystal, endCell.dx(), 1, endCell.dz());
                    helper.assertTrue(campfirePos.equals(deckPos.above()),
                            "the dy 1 campfire cell must be exactly one above the dy 0 deck cell, "
                                    + campfirePos + " vs " + deckPos);
                    BlockState deckState = level.getBlockState(deckPos);
                    helper.assertTrue(!deckState.isAir(),
                            "the deck cell under a pedestal (dy 0) must not be air, " + deckPos);
                    helper.assertTrue(!deckState.is(campfire),
                            "a campfire must not be sunk into the deck cell (dy 0), " + deckPos);
                    helper.assertTrue(deckState.is(deckBlock),
                            "the deck cell under a pedestal (dy 0) must keep the deck material, "
                                    + deckPos + " holds " + deckState);
                    BlockState above = level.getBlockState(campfirePos);
                    if (above.is(campfire)) {
                        campfireCells++;
                    } else {
                        helper.assertTrue(above.isAir(),
                                "the cell above a deck cell (dy 1) is neither a campfire nor air, "
                                        + campfirePos + " holds " + above);
                    }
                }
                helper.assertTrue(campfireCells >= 1,
                        "the crystal car stands at least one pedestal, got " + campfireCells);
                helper.assertTrue(campfireCells >= slots.size(),
                        "every tracked crystal has its own campfire pedestal, crystals=" + slots.size()
                                + " campfires=" + campfireCells);
                helper.assertTrue(crystals.stream()
                                .allMatch(carCrystal -> carCrystal.getTags().contains(
                                        CarCrystalExplosion.CRYSTAL_TAG)),
                        "every car crystal carries the persisted tag " + CarCrystalExplosion.CRYSTAL_TAG);
                helper.assertTrue(slots.stream().allMatch(
                                slot -> crystals.stream().anyMatch(carCrystal -> carCrystal.getUUID()
                                        .equals(slot.id()))),
                        "every tracked slot names one of the loaded crystals");
            }

            if (crystals.size() >= 2) {
                // §3.5: a car crystal's explosion only knocks back — it must not damage the crystals
                // next to it, or one hit would empty the whole car.
                EndCrystal victim = crystals.get(0);
                EndCrystal bystander = crystals.get(1);
                int before = crystals.size();
                victim.hurt(level.damageSources().generic(), 1.0F);
                helper.assertTrue(victim.isRemoved(), "the struck crystal is destroyed");
                helper.assertFalse(bystander.isRemoved(),
                        "the blast is knockback only: the neighbouring crystal survives");
                helper.assertTrue(DragonCarriages.aliveCrystals(level).size() == before - 1,
                        "exactly one crystal is gone, was " + before + ", now "
                                + DragonCarriages.aliveCrystals(level).size());
            }

            DragonCarriages.fallAway(level, brake);
            PhysicsBogeyBlockEntity falling = bogeyOf(level, brake, CarKind.BRAKE);
            helper.assertTrue(falling != null && !falling.getOptions().enabled,
                    "fall-away disables the bogey at once, so the rail lock can release before the launch");

            helper.runAfterDelay(CarRules.FALL_ARM_TICKS + 2, () -> {
                RigidBodyHandle handle = RigidBodyHandle.of(brake);
                helper.assertTrue(handle != null && handle.isValid(), "the launched car still has a body");
                if (handle != null) {
                    helper.assertTrue(handle.getLinearVelocity(new Vector3d()).y > 0.5D,
                            "fall-away launches the car upward, vy " + handle.getLinearVelocity(new Vector3d()).y);
                }
                DragonCarriages.removeNow(level, brake);
                DragonCarriages.removeNow(level, crystal);
                forceSite(level, BRAKE_X, false);
                forceSite(level, CRYSTAL_X, false);
                helper.runAfterDelay(5, helper::succeed);
            });
        });
    }

    // ------------------------------------------------------------------------------------------
    // 3. Worldgen: the forced END_BARREN region (§3.3, §4)
    // ------------------------------------------------------------------------------------------

    /** The legacy override keeps normal End biome, start, reference and piece generation. */
    @GameTest(template = "empty", templateNamespace = DimBlendDragonChase.MODID,
            batch = "dc_worldgen", timeoutTicks = 200)
    public static void barrenEndOverrideBiomeAndStructures(GameTestHelper helper) {
        ServerLevel level = rotating(helper);
        int bandSize = RegionLanes.bandSize(level);
        helper.assertTrue(bandSize > 0, "the corridor reports its band size");
        if (bandSize <= 0) {
            return;
        }
        int blockX = FORCED_END_REGION * bandSize + 256;
        helper.assertTrue(RegionOverrides.forceLane(level.getServer(), FORCED_END_REGION,
                        RegionOverrides.Override.END_BARREN),
                "a random-drawn region accepts the END_BARREN override");
        helper.assertTrue("end".equals(RegionLanes.laneName(level, FORCED_END_REGION)),
                "the forced region reports the end lane, got " + RegionLanes.laneName(level, FORCED_END_REGION));

        assertEndCityGenerated(helper, level, FORCED_END_REGION * bandSize, bandSize, blockX);

        // The End lane has phantom wide gauge with no foundation row.
        BlockState trackState = level.getBlockState(new BlockPos(blockX, TRACK_Y, 0));
        helper.assertTrue(trackState.getBlock() instanceof ITrackBlock,
                "the forced End corridor carries a rail, got "
                        + BuiltInRegistries.BLOCK.getKey(trackState.getBlock()));
        ResourceLocation phantomWide =
                ResourceLocation.fromNamespaceAndPath("railways", "track_phantom_wide");
        if (BuiltInRegistries.BLOCK.containsKey(phantomWide)) {
            helper.assertTrue(BuiltInRegistries.BLOCK.getKey(trackState.getBlock()).equals(phantomWide),
                    "the End lane's rail is the phantom wide gauge, got "
                            + BuiltInRegistries.BLOCK.getKey(trackState.getBlock()));
        }
        BlockState underTrack = level.getBlockState(new BlockPos(blockX, TRACK_Y - 1, 0));
        helper.assertFalse(isRoadbedMaterial(underTrack),
                "the End lane writes no foundation under its track, got "
                        + BuiltInRegistries.BLOCK.getKey(underTrack.getBlock()));
        helper.succeed();
    }

    private static void assertEndCityGenerated(
            GameTestHelper helper, ServerLevel level, int minX, int bandSize, int corridorX) {
        var registries = level.registryAccess();
        var source = level.getChunkSource();
        var generator = source.getGenerator();
        var templates = level.getStructureManager();
        // GameTestServer skips the starts step; decoration checks the manager's options separately.
        var structureCheck = new StructureCheck(source.chunkScanner(), registries, templates, level.dimension(),
                generator, source.randomState(), level, generator.getBiomeSource(), level.getSeed(),
                level.getServer().getFixerUpper());
        var structures = new StructureManager(level, new WorldOptions(level.getSeed(), true, false), structureCheck);
        var city = registries.registryOrThrow(Registries.STRUCTURE).getHolderOrThrow(BuiltinStructures.END_CITY)
                .value();
        var corridor = structureProbe(level, new ChunkPos(corridorX >> 4, 0));
        // Seed a valid start so the corridor assertion also exercises the overlap filter.
        var corridorBase = new EndCityPieces.EndCityPiece(templates, "base_floor",
                new BlockPos(corridorX, 80, 0), Rotation.NONE, true);
        corridor.setStartForStructure(city,
                new StructureStart(city, corridor.getPos(), 0, new PiecesContainer(List.of(corridorBase))));
        generator.createStructures(registries, source.getGeneratorState(), structures, corridor, templates);
        helper.assertTrue(corridor.getAllStarts().isEmpty(), "the protected End corridor still rejects starts");

        var placement = (RandomSpreadStructurePlacement) registries.registryOrThrow(Registries.STRUCTURE_SET)
                .getHolderOrThrow(BuiltinStructureSets.END_CITIES).value().placement();
        int spacing = placement.spacing();
        int minChunkX = (minX + 384) >> 4;
        int maxChunkX = (minX + bandSize - 384) >> 4;
        for (int gridZ = 1; gridZ <= 24; gridZ++) {
            for (int gridX = Math.floorDiv(minChunkX, spacing); gridX <= Math.floorDiv(maxChunkX, spacing); gridX++) {
                ChunkPos pos = placement.getPotentialStructureChunk(level.getSeed(), gridX * spacing, gridZ * spacing);
                if (pos.x < minChunkX || pos.x > maxChunkX || pos.getMinBlockZ() < 384) {
                    continue;
                }
                var probe = structureProbe(level, pos);
                generator.createStructures(registries, source.getGeneratorState(), structures, probe, templates);
                StructureStart start = probe.getStartForStructure(city);
                if (start == null || !start.isValid()) {
                    continue;
                }

                assertEndCityPlaced(helper, level, structures, probe, start);
                return;
            }
        }
        helper.fail("no valid End City start generated in the forced End search outside the protected corridor");
    }

    private static ProtoChunk structureProbe(ServerLevel level, ChunkPos pos) {
        return new ProtoChunk(pos, UpgradeData.EMPTY, level, level.registryAccess().registryOrThrow(Registries.BIOME),
                null);
    }

    private static void assertEndCityPlaced(GameTestHelper helper, ServerLevel level, StructureManager structures,
                                           ProtoChunk origin, StructureStart start) {
        var source = level.getChunkSource();
        var generator = source.getGenerator();
        BoundingBox base = start.getPieces().getFirst().getBoundingBox();
        ChunkPos originPos = origin.getPos();
        ChunkPos piecePos = new ChunkPos(base.getCenter());
        var city = start.getStructure();
        var end = level.getServer().getLevel(Level.END);
        int biomeX = QuartPos.fromBlock(originPos.getBlockX(7));
        int biomeY = QuartPos.fromBlock(base.minY());
        int biomeZ = QuartPos.fromBlock(originPos.getBlockZ(7));
        Holder<Biome> noiseBiome = generator.getBiomeSource().getNoiseBiome(biomeX, biomeY, biomeZ,
                end.getChunkSource().randomState().sampler());
        helper.assertTrue(!noiseBiome.is(Biomes.END_BARRENS) && city.biomes().contains(noiseBiome),
                "the forced End biome source preserves the End City biome, got " + keyOf(noiseBiome));

        var pyramid = ChunkPyramid.GENERATION_PYRAMID;
        var referenceStep = pyramid.getStepTo(ChunkStatus.STRUCTURE_REFERENCES);
        var biomeStep = pyramid.getStepTo(ChunkStatus.BIOMES);
        var decorationStep = pyramid.getStepTo(ChunkStatus.FEATURES);
        int writeRadius = decorationStep.blockStateWriteRadius();
        Set<ChunkPos> preparationChunks = new LinkedHashSet<>();
        preparationChunks.add(originPos);
        ChunkPos.rangeClosed(piecePos, writeRadius).forEach(preparationChunks::add);

        // Each prepared chunk needs its own 8-chunk reference neighborhood within the shared cache.
        int preparationRadius = Math.max(writeRadius, piecePos.getChessboardDistance(originPos));
        int cacheRadius = referenceStep.directDependencies().size() - 1 + preparationRadius;
        Map<Long, ProtoChunk> chunks = new HashMap<>();
        chunks.put(originPos.toLong(), origin);
        StaticCache2D<GenerationChunkHolder> cache = StaticCache2D.create(piecePos.x, piecePos.z,
                cacheRadius, (x, z) -> {
                    ChunkPos pos = new ChunkPos(x, z);
                    ProtoChunk chunk = chunks.computeIfAbsent(pos.toLong(), ignored -> structureProbe(level, pos));
                    chunk.setPersistedStatus(ChunkStatus.STRUCTURE_STARTS);
                    return new GenerationChunkHolder(pos) {
                        @Override
                        public ChunkAccess getChunkIfPresentUnchecked(ChunkStatus status) {
                            return chunk.getPersistedStatus().isOrAfter(status) ? chunk : null;
                        }

                        @Override
                        public ChunkStatus getPersistedStatus() {
                            return chunk.getPersistedStatus();
                        }

                        @Override
                        public int getTicketLevel() {
                            return 33;
                        }

                        @Override
                        public int getQueueLevel() {
                            return 0;
                        }
                    };
                });
        for (ChunkPos pos : preparationChunks) {
            ProtoChunk chunk = chunks.get(pos.toLong());
            var referenceRegion = new WorldGenRegion(level, cache, referenceStep, chunk);
            generator.createReferences(referenceRegion, structures.forWorldGenRegion(referenceRegion), chunk);
            chunk.setPersistedStatus(ChunkStatus.STRUCTURE_REFERENCES);
        }
        ProtoChunk pieceChunk = chunks.get(piecePos.toLong());
        helper.assertTrue(pieceChunk.getReferencesForStructure(city).contains(originPos.toLong()),
                "the decorated chunk references the End City start");

        for (ChunkPos pos : preparationChunks) {
            ProtoChunk chunk = chunks.get(pos.toLong());
            var biomeRegion = new WorldGenRegion(level, cache, biomeStep, chunk);
            // The biome worker reads references. A ServerLevel lookup queues onto the server thread joining here.
            generator.createBiomes(source.randomState(), Blender.empty(), structures.forWorldGenRegion(biomeRegion), chunk)
                    .join();
            // Decoration needs heightmaps even on the empty terrain used to isolate block placement.
            Heightmap.primeHeightmaps(chunk, ChunkStatus.NOISE.heightmapsAfter());
            Heightmap.primeHeightmaps(chunk, ChunkStatus.FINAL_HEIGHTMAPS);
            chunk.setPersistedStatus(ChunkStatus.CARVERS);
        }
        Holder<Biome> paletteBiome = origin.getNoiseBiome(biomeX, biomeY, biomeZ);
        helper.assertTrue(!paletteBiome.is(Biomes.END_BARRENS) && city.biomes().contains(paletteBiome),
                "the generated palette preserves the End City biome, got " + keyOf(paletteBiome));

        var decorationRegion = new WorldGenRegion(level, cache, decorationStep, pieceChunk) {
            @Override
            public boolean setBlock(BlockPos pos, BlockState state, int flags, int recursionLeft) {
                if (!ensureCanWrite(pos)) {
                    return false;
                }
                // WorldGenRegion would register POI changes in the live ServerLevel.
                if (!PoiTypes.forState(getBlockState(pos)).equals(PoiTypes.forState(state))) {
                    return getChunk(pos).setBlockState(pos, state, false) != null;
                }
                return super.setBlock(pos, state, flags, recursionLeft);
            }
        };
        generator.applyBiomeDecoration(decorationRegion, pieceChunk, structures.forWorldGenRegion(decorationRegion));
        boolean placed = BlockPos.betweenClosedStream(base).anyMatch(cell -> {
            BlockState state = decorationRegion.getBlockState(cell);
            return state.is(Blocks.PURPUR_BLOCK) || state.is(Blocks.END_STONE_BRICKS);
        });
        helper.assertTrue(placed, "the delegate decoration places the End City base blocks");
    }

    /** Roadbed materials of the corridor lanes' profiles; the End lane has none of them. */
    private static boolean isRoadbedMaterial(BlockState state) {
        return state.is(Blocks.COBBLESTONE) || state.is(Blocks.BLACKSTONE)
                || state.is(Blocks.POLISHED_DEEPSLATE);
    }

    // ------------------------------------------------------------------------------------------
    // 4. Entities: damage budget, GENERIC_KILL and the fireball's saved state (§3.4, §3.6)
    // ------------------------------------------------------------------------------------------

    /**
     * Spawns a real chase dragon, proves the 2%/s damage cap, proves {@code GENERIC_KILL} bypasses
     * it, and round-trips a fireball through NBT so a shot survives a chunk save.
     */
    @GameTest(template = "empty", templateNamespace = DimBlendDragonChase.MODID,
            batch = "dc_entities", timeoutTicks = 200)
    public static void dragonDamageCapKillBypassAndFireballNbt(GameTestHelper helper) {
        ServerLevel level = rotating(helper);
        forceSite(level, DRAGON_X, true);

        Vec3 from = new Vec3(DRAGON_X, 96.0D, 0.0D);
        Vec3 target = new Vec3(DRAGON_X - 12.0D, 65.0D, 0.0D);

        // Wait for ChunkMap#prepareEntityTickingChunk + PersistentEntitySectionManager to promote
        // both endpoints to FullChunkStatus.ENTITY_TICKING / Visibility.TICKING before adding
        // entities in dimblend:rotating.
        whenEntityTicking(helper, level, BlockPos.containing(from), BlockPos.containing(target), () -> {
            ChaseDragon dragon = ChaseDragon.createChase(level, from, 400.0F);
            helper.assertTrue(level.addFreshEntity(dragon), "the chase dragon spawns in the corridor");
            helper.assertTrue(ChaseDragon.FOLLOW_SWAY_AMPLITUDE == 32.0D,
                    "the chase sway stays the requirement's ±32, got " + ChaseDragon.FOLLOW_SWAY_AMPLITUDE);
            helper.assertTrue(ChaseDragon.FOLLOW_BOB_AMPLITUDE == 16.0D,
                    "the chase bob is the requirement's ±16, got " + ChaseDragon.FOLLOW_BOB_AMPLITUDE);

            helper.assertTrue(dragon.hurt(level.damageSources().magic(), 100.0F), "the hit lands");
            helper.assertTrue(dragon.getHealth() == 392.0F,
                    "2% of 400 health per second caps the 100-point hit at 8, health " + dragon.getHealth());

            ChaseFireball shot = new ChaseFireball(DragonChaseRegistries.DRAGON_FIREBALL.get(), level);
            shot.launch(from, target, ChaseFireball.TRAVEL_TICKS);
            CompoundTag tag = new CompoundTag();
            shot.addAdditionalSaveData(tag);
            ChaseFireball reloaded = new ChaseFireball(DragonChaseRegistries.DRAGON_FIREBALL.get(), level);
            reloaded.readAdditionalSaveData(tag);
            // A real reload restores the position from the entity's own NBT (written by the chunk); this
            // tag carries only the scripted trajectory, so the position is supplied here the same way.
            reloaded.setPos(from.x, from.y, from.z);
            helper.assertTrue(level.addFreshEntity(reloaded), "the reloaded shot is accepted by the level");

            helper.runAfterDelay(3, () -> {
                helper.assertTrue(!reloaded.isRemoved(),
                        "a three-tick-old shot is still in flight (it only discards on impact)");
                helper.assertTrue(reloaded.position().distanceTo(target) < from.distanceTo(target),
                        "the reloaded shot travels along the lerped path toward its target, at "
                                + reloaded.position());
                helper.assertTrue(reloaded.position().distanceTo(from) > 1.0D,
                        "the reloaded shot left its launch point, at " + reloaded.position());

                helper.assertTrue(dragon.hurt(level.damageSources().genericKill(), Float.MAX_VALUE),
                        "the kill hit lands");
                helper.assertTrue(dragon.mode() == ChaseDragonHandle.Mode.DYING,
                        "GENERIC_KILL bypasses the 2%/s cap, mode " + dragon.mode());
                dragon.discardSilently();
                reloaded.discard();
                forceSite(level, DRAGON_X, false);
                helper.succeed();
            });
        });
    }

    // ------------------------------------------------------------------------------------------
    // 5. Retreat-to-shoot, forward heading, reload hold (P1-1) and gradual catch-up
    // ------------------------------------------------------------------------------------------

    /**
     * Proves the remade chase dragon:
     * <ol>
     *   <li>accepts {@code fireFireballAt} by entering {@code CHASE_FIREBALL} and rejects an
     *       overlapping {@code breatheOnto} so the director keeps thresholds queued,</li>
     *   <li>holds {@code CHASE_FIREBALL} on the first entity tick after an NBT reload before
     *       {@code LevelTickEvent.Post} supplies {@code nestCenter} (P1-1 regression),</li>
     *   <li>pulls back toward the player-train reference without turning backwards, fires forward
     *       along +X, and enters {@code CHASE_CATCH_UP} to gradually close back on the nest.</li>
     * </ol>
     */
    @GameTest(template = "empty", templateNamespace = DimBlendDragonChase.MODID,
            batch = "dc_retreat", timeoutTicks = 250)
    public static void dragonRetreatsWithoutTurningReloadsAndCatchesUp(GameTestHelper helper) {
        ServerLevel level = rotating(helper);
        for (int site = RETREAT_X - 128; site <= RETREAT_X; site += 32) {
            forceSite(level, site, true);
        }

        Vec3 nest = new Vec3(RETREAT_X, TRACK_Y, 0.0D);
        Vec3 trainFront = new Vec3(RETREAT_X - 96.0D, TRACK_Y, 0.0D);
        Vec3 spawn = new Vec3(RETREAT_X, 96.0D, 0.0D);
        Vec3 retreatGoal = new Vec3(RETREAT_X - 88.0D, 84.0D, 0.0D);

        whenEntityTicking(helper, level, BlockPos.containing(spawn), BlockPos.containing(retreatGoal), () -> {
            ChaseDragon dragon = ChaseDragon.createChase(level, spawn, 400.0F);
            helper.assertTrue(level.addFreshEntity(dragon), "the chase dragon spawns at the retreat site");
            dragon.setChaseAnchors(nest, trainFront);

            Vec3 landing = new Vec3(RETREAT_X - 12.0D, 65.0D, 0.0D);
            helper.assertTrue(dragon.fireFireballAt(landing), "CHASE_FOLLOW accepts the fireball manoeuvre");
            helper.assertTrue(dragon.mode() == ChaseDragonHandle.Mode.CHASE_FIREBALL,
                    "fireFireballAt enters CHASE_FIREBALL, got " + dragon.mode());
            helper.assertFalse(dragon.breatheOnto(
                            new Vec3(RETREAT_X - 64.0D, 65.0D, 0.0D),
                            new Vec3(RETREAT_X - 24.0D, 65.0D, 0.0D)),
                    "an in-flight retreat rejects an overlapping breath so the threshold stays queued");

            // P1-1: simulate a world reload where Entity#tick runs before ChaseDirector's Post tick.
            CompoundTag saved = new CompoundTag();
            dragon.addAdditionalSaveData(saved);
            ChaseDragon reloaded = new ChaseDragon(DragonChaseRegistries.CHASE_DRAGON.get(), level);
            reloaded.setPos(dragon.getX(), dragon.getY(), dragon.getZ());
            reloaded.readAdditionalSaveData(saved);
            reloaded.aiStep();
            helper.assertTrue(reloaded.mode() == ChaseDragonHandle.Mode.CHASE_FIREBALL,
                    "reload tick without anchors must preserve CHASE_FIREBALL (P1-1), got " + reloaded.mode());

            helper.runAfterDelay(48, () -> {
                helper.assertTrue(Math.abs(Mth.wrapDegrees(dragon.getYRot() - 90.0F)) < 35.0F,
                        "the retreating dragon keeps facing +X instead of turning round, yaw " + dragon.getYRot());
                double shotX = dragon.getX();
                helper.assertTrue(shotX < RETREAT_X - 60.0D && shotX > RETREAT_X - 104.0D,
                        "the dragon pulled back to the train-front reference without overshooting behind the cab, x " + shotX);
                helper.assertTrue(dragon.mode() == ChaseDragonHandle.Mode.CHASE_CATCH_UP,
                        "after firing the dragon switches to CHASE_CATCH_UP, got " + dragon.mode());
                List<ChaseFireball> shots = level.getEntitiesOfClass(ChaseFireball.class,
                        new AABB(RETREAT_X - 128.0D, 50.0D, -16.0D, RETREAT_X + 16.0D, 120.0D, 16.0D));
                helper.assertTrue(!shots.isEmpty(), "the forward fireball was spawned toward the track");

                helper.runAfterDelay(35, () -> {
                    helper.assertTrue(dragon.getX() > shotX + 15.0D,
                            "CHASE_CATCH_UP gradually closes back toward the nest, x "
                                    + dragon.getX() + " vs shotX " + shotX);
                    helper.assertTrue(Math.abs(Mth.wrapDegrees(dragon.getYRot() - 90.0F)) < 35.0F,
                            "catch-up keeps facing +X smoothly, yaw " + dragon.getYRot());
                    dragon.discardSilently();
                    for (ChaseFireball fireball : level.getEntitiesOfClass(ChaseFireball.class,
                            new AABB(RETREAT_X - 128.0D, 50.0D, -16.0D, RETREAT_X + 16.0D, 120.0D, 16.0D))) {
                        fireball.discard();
                    }
                    for (int site = RETREAT_X - 128; site <= RETREAT_X; site += 32) {
                        forceSite(level, site, false);
                    }
                    helper.succeed();
                });
            });
        });
    }

    private DragonChaseGameTests() {
    }
}
