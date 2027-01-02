package dimblend.compat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.serialization.MapCodec;
import dimblend.TestSourceTree;
import dimblend.worldgen.BandIndex;
import dimblend.worldgen.BandLayout;
import dimblend.worldgen.OakTrackCorridor;
import dimblend.worldgen.OverworldSlice;
import dimblend.worldgen.RegionBoundaryNoStructureZone;
import dimblend.worldgen.RegionBoundaryWall;
import dimblend.worldgen.RotatingChunkGenerator;
import dimblend.worldgen.SlicedOverworldChunkGenerator;
import dimblend.worldgen.YShiftedBiomeSource;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.IntPredicate;
import java.util.function.IntUnaryOperator;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.annotation.Nullable;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import net.minecraft.util.Mth;
import net.neoforged.fml.loading.LoadingModList;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Twilight landmark icons must agree with the rotating dimension's no-structure zones: the rail
 * corridor ({@code |z| <= 271} for every X) and every cross-lane partition wall
 * ({@code |x - wallX| <= 271}). Same-lane region boundaries are not walls and must stay open.
 * The pure rules live in {@link MagicMapChartingRules}; this test pins them to the real
 * {@code BandLayout} (fixed script: region 16 AETHER, 17 TWILIGHT, 18 STARLIGHT) and to the
 * worldgen predicates they mirror.
 */
class MagicMapLandmarkBlockingTest {
    private static final int BAND = BandIndex.DEFAULT_BAND_SIZE;
    private static final long SEED = 1234567L;
    /** Region 17 (TWILIGHT in the fixed script) spans X = 34816..36863. */
    private static final int REGION17_WEST_WALL_X = 17 * BAND;
    private static final int REGION17_EAST_WALL_X = 18 * BAND;
    /** A real magic-map centre (1024 + 17 * 2048); its +/-1008 clip reaches the west wall at 34816. */
    private static final int MAP_CENTER_X = 35840;
    private static final int MAP_CENTER_Z = 1024;
    private static final byte MAP_SCALE = 4;

    /**
     * Same bootstrap shim as {@code BandSeamTest}: loading {@link ChunkGenerator} pulls
     * {@code ChunkGenerator.CODEC} into {@code BuiltInRegistries}, which only needs the flag.
     */
    @BeforeAll
    static void prepareMinecraftStatics() throws ReflectiveOperationException {
        LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        SharedConstants.tryDetectVersion();
        Field bootstrapped = Bootstrap.class.getDeclaredField("isBootstrapped");
        bootstrapped.setAccessible(true);
        bootstrapped.setBoolean(null, true);
    }

    private static List<ChunkGenerator> sevenLaneDelegates() {
        ChunkGenerator overworld = new StubGenerator("minecraft", "overworld");
        return List.of(
                SlicedOverworldChunkGenerator.parse(overworld, OverworldSlice.SURFACE),
                SlicedOverworldChunkGenerator.parse(overworld, OverworldSlice.UNDERGROUND),
                new StubGenerator("minecraft", "nether"),
                new StubGenerator("minecraft", "end"),
                new StubGenerator("aether", "levels"),
                new StubGenerator("dimblend", "twilight_stub"),
                new StubGenerator("eternal_starlight", "starlight_stub"));
    }

    private static BandLayout sevenLaneLayout() {
        return new BandLayout(sevenLaneDelegates(), SEED);
    }

    private static IntPredicate wallColumns(BandLayout layout) {
        return wallX -> RegionBoundaryWall.ownsBoundaryColumn(layout, BAND, wallX);
    }

    private static IntUnaryOperator wallHalfWidths(BandLayout layout) {
        return region -> RegionBoundaryNoStructureZone.halfWidthForRegion(layout, region);
    }

    @Test
    void noStructureConstantsMatchWorldgen() {
        assertEquals(271, MagicMapChartingRules.NO_STRUCTURE_HALF_WIDTH);
        assertEquals(OakTrackCorridor.noStructureZoneHalfWidth(), MagicMapChartingRules.NO_STRUCTURE_HALF_WIDTH);
        assertEquals(OakTrackCorridor.CORRIDOR_Z, MagicMapChartingRules.RAIL_CORRIDOR_Z);
        assertEquals(RegionBoundaryNoStructureZone.halfWidth(), MagicMapChartingRules.NO_STRUCTURE_HALF_WIDTH);
        assertEquals(64, MagicMapChartingRules.TWILIGHT_WALL_NO_STRUCTURE_HALF_WIDTH);
        assertEquals(RegionBoundaryNoStructureZone.twilightHalfWidth(),
                MagicMapChartingRules.TWILIGHT_WALL_NO_STRUCTURE_HALF_WIDTH);
    }

    @Test
    void railCorridorBlocksExactlyZWithin271() {
        IntPredicate noWalls = wallX -> false;
        for (int z = -400; z <= 400; z++) {
            boolean expected = Math.abs(z) <= 271;
            assertEquals(expected, MagicMapChartingRules.isBlockedLandmarkOrigin(35740, z, BAND, noWalls), "z=" + z);
            assertEquals(OakTrackCorridor.originInsideNoStructureZone(z),
                    MagicMapChartingRules.isBlockedLandmarkOrigin(35740, z, BAND, noWalls),
                    "corridor disagreement at z=" + z);
        }
        assertTrue(MagicMapChartingRules.isBlockedLandmarkOrigin(-500000, 271, BAND, noWalls));
        assertTrue(MagicMapChartingRules.isBlockedLandmarkOrigin(123456789, -271, BAND, noWalls));
        assertFalse(MagicMapChartingRules.isBlockedLandmarkOrigin(35740, 272, BAND, noWalls));
        assertFalse(MagicMapChartingRules.isBlockedLandmarkOrigin(35740, -272, BAND, noWalls));
        // The corridor blocks for every X and needs no wall data at all.
        assertTrue(MagicMapChartingRules.isBlockedLandmarkOrigin(0, 0, 0, null));
        assertTrue(MagicMapChartingRules.isBlockedLandmarkOrigin(34816, 200, BAND, null));
        assertFalse(MagicMapChartingRules.isBlockedLandmarkOrigin(34816, 2000, BAND, null));
        assertFalse(MagicMapChartingRules.isBlockedLandmarkOrigin(34816, 2000, 0, null));
    }

    @Test
    void region17TwilightWallBandsBlockExactly271BlocksFromEachCrossLaneWall() {
        BandLayout layout = sevenLaneLayout();
        IntPredicate walls = wallColumns(layout);

        assertTrue(walls.test(REGION17_WEST_WALL_X), "region 16 (aether) -> 17 (twilight) must be a wall");
        assertTrue(walls.test(REGION17_EAST_WALL_X), "region 17 (twilight) -> 18 (starlight) must be a wall");
        assertFalse(walls.test(12288), "regions 5 and 6 are both underground: same-lane boundary, no wall");
        assertFalse(walls.test(2048), "regions 0 and 1 are both surface: same-lane boundary, no wall");

        // Every X from one band outside region 17 to one band outside the next, away from the corridor.
        for (int x = REGION17_WEST_WALL_X - 400; x <= REGION17_EAST_WALL_X + 400; x++) {
            boolean insideWallBand = (x >= REGION17_WEST_WALL_X - 271 && x <= REGION17_WEST_WALL_X + 271)
                    || (x >= REGION17_EAST_WALL_X - 271 && x <= REGION17_EAST_WALL_X + 271);
            assertEquals(insideWallBand, MagicMapChartingRules.isBlockedLandmarkOrigin(x, 1000, BAND, walls),
                    "x=" + x);
        }

        // West wall band: X = 34545..35087 inclusive.
        assertTrue(MagicMapChartingRules.isBlockedLandmarkOrigin(34816, 1000, BAND, walls), "wall column");
        assertTrue(MagicMapChartingRules.isBlockedLandmarkOrigin(35087, 1000, BAND, walls), "last blocked X");
        assertFalse(MagicMapChartingRules.isBlockedLandmarkOrigin(35088, 1000, BAND, walls), "first allowed X");
        assertTrue(MagicMapChartingRules.isBlockedLandmarkOrigin(34545, 1000, BAND, walls), "34816 - 271");
        assertFalse(MagicMapChartingRules.isBlockedLandmarkOrigin(34544, 1000, BAND, walls), "34816 - 272");

        // East wall band: X = 36593..37135 inclusive; region 17's side is 36593..36863.
        assertTrue(MagicMapChartingRules.isBlockedLandmarkOrigin(36593, 1000, BAND, walls), "36864 - 271");
        assertFalse(MagicMapChartingRules.isBlockedLandmarkOrigin(36592, 1000, BAND, walls), "last allowed X");
        assertTrue(MagicMapChartingRules.isBlockedLandmarkOrigin(36863, 1000, BAND, walls), "region 17 east edge");
        assertTrue(MagicMapChartingRules.isBlockedLandmarkOrigin(36864, 1000, BAND, walls), "wall column");
        assertTrue(MagicMapChartingRules.isBlockedLandmarkOrigin(37135, 1000, BAND, walls), "36864 + 271");
        assertFalse(MagicMapChartingRules.isBlockedLandmarkOrigin(37136, 1000, BAND, walls), "36864 + 272");

        // Allowed middle of region 17: X = 35088..36592.
        for (int x = 35088; x <= 36592; x++) {
            assertFalse(MagicMapChartingRules.isBlockedLandmarkOrigin(x, 1000, BAND, walls), "allowed x=" + x);
        }

        // Same-lane seams block nothing, even within 271 blocks of the boundary.
        for (int x : new int[] {12288, 12288 - 271, 12288 + 271, 2048, 2048 - 271, 2048 + 271}) {
            assertFalse(MagicMapChartingRules.isBlockedLandmarkOrigin(x, 1000, BAND, walls), "same-lane x=" + x);
        }

        // The rail corridor still applies inside the allowed middle, and only within 271.
        assertTrue(MagicMapChartingRules.isBlockedLandmarkOrigin(35740, 271, BAND, walls));
        assertTrue(MagicMapChartingRules.isBlockedLandmarkOrigin(35740, -271, BAND, walls));
        assertFalse(MagicMapChartingRules.isBlockedLandmarkOrigin(35740, 272, BAND, walls));
        assertFalse(MagicMapChartingRules.isBlockedLandmarkOrigin(35740, -272, BAND, walls));
    }

    @Test
    void pureWallRuleAgreesWithRegionBoundaryNoStructureZone() {
        RotatingChunkGenerator rotating = new RotatingChunkGenerator(sevenLaneDelegates(), BAND);
        rotating.createState(null, null, SEED);
        BandLayout layout = rotating.layoutOrNull();
        assertNotNull(layout, "createState without a server should install the BandLayout");
        IntPredicate walls = wallColumns(layout);
        IntUnaryOperator halfWidths = wallHalfWidths(layout);
        assertTrue(layout.isTwilightRegion(17), "region 17 must be Twilight");
        assertTrue(layout.isTwilightRegion(-17), "region -17 must be Twilight");
        assertFalse(layout.isTwilightRegion(16), "region 16 is Aether");
        assertFalse(layout.isTwilightRegion(18), "region 18 is Starlight");
        for (int x = 34000; x <= 37800; x++) {
            assertEquals(RegionBoundaryNoStructureZone.originInside(rotating, x),
                    MagicMapChartingRules.isBlockedLandmarkOrigin(x, 1000, BAND, walls, halfWidths),
                    "wall disagreement at x=" + x);
        }
        for (int x = -37800; x <= -34000; x++) {
            assertEquals(RegionBoundaryNoStructureZone.originInside(rotating, x),
                    MagicMapChartingRules.isBlockedLandmarkOrigin(x, 1000, BAND, walls, halfWidths),
                    "wall disagreement at x=" + x);
        }
    }

    @Test
    void region17TwilightSideUses64BlockWallClearanceAndTighterUncertaintyBand() {
        BandLayout layout = sevenLaneLayout();
        IntPredicate walls = wallColumns(layout);
        IntUnaryOperator halfWidths = wallHalfWidths(layout);

        // Region 16 (Aether, west of 34816) keeps 271; Region 17 (Twilight) shrinks to 64 on both walls;
        // Region 18 (Starlight, east of 36864) keeps 271.
        for (int x = REGION17_WEST_WALL_X - 400; x <= REGION17_EAST_WALL_X + 400; x++) {
            boolean expectedBlocked = (x >= REGION17_WEST_WALL_X - 271 && x <= REGION17_WEST_WALL_X + 64)
                    || (x >= REGION17_EAST_WALL_X - 64 && x <= REGION17_EAST_WALL_X + 271);
            assertEquals(expectedBlocked,
                    MagicMapChartingRules.isBlockedLandmarkOrigin(x, 1000, BAND, walls, halfWidths),
                    "x=" + x);
        }
        // Rail corridor Z stays 271 even inside Twilight.
        assertTrue(MagicMapChartingRules.isBlockedLandmarkOrigin(35740, 271, BAND, walls, halfWidths));
        assertFalse(MagicMapChartingRules.isBlockedLandmarkOrigin(35740, 272, BAND, walls, halfWidths));

        // Uncertainty band on the Twilight side uses 64 + structureHalfWidth (not 271 + structureHalfWidth).
        int yetiHalfWidth = MagicMapChartingRules.rotatingLandmarkConservativeHalfWidth(structureKey("yeti_cave"));
        assertEquals(64, yetiHalfWidth);
        assertTrue(MagicMapChartingRules.withinNoStructureUncertaintyBand(
                REGION17_WEST_WALL_X + 64 + yetiHalfWidth, 1000, BAND, walls, halfWidths, yetiHalfWidth));
        assertFalse(MagicMapChartingRules.withinNoStructureUncertaintyBand(
                REGION17_WEST_WALL_X + 64 + yetiHalfWidth + 1, 1000, BAND, walls, halfWidths, yetiHalfWidth));
        assertTrue(MagicMapChartingRules.withinNoStructureUncertaintyBand(
                REGION17_EAST_WALL_X - 64 - yetiHalfWidth, 1000, BAND, walls, halfWidths, yetiHalfWidth));
        assertFalse(MagicMapChartingRules.withinNoStructureUncertaintyBand(
                REGION17_EAST_WALL_X - 64 - yetiHalfWidth - 1, 1000, BAND, walls, halfWidths, yetiHalfWidth));

        // Landmark at x=35088 (272 blocks from west wall) now resolves directly with Twilight 64-block zones!
        MagicMapCharting.LandmarkZones twilightZones =
                new MagicMapCharting.LandmarkZones(BAND, walls, halfWidths);
        FakeRotatingProbe probe = new FakeRotatingProbe();
        probe.defaultBiome = "twilightforest:snowy_forest";
        MagicMapCharting.RotatingLandmarkResolution resolved =
                MagicMapCharting.resolveRotatingLandmarkKey(35088, -528, twilightZones, probe);
        assertEquals(MagicMapCharting.RotatingLandmarkStatus.RESOLVED, resolved.status());
        assertEquals(structureKey("yeti_cave"), resolved.structureKey());
    }

    @Test
    void unloadedPredictionCacheEliminatesRepeatQueriesHonorsBudgetAndYieldsToLoadedChunk() {
        BandLayout layout = sevenLaneLayout();
        MagicMapCharting.LandmarkZones zones =
                new MagicMapCharting.LandmarkZones(BAND, wallColumns(layout), wallHalfWidths(layout));
        // Pick a real landmark centre chunk in region 17 well beyond both wall (64+512) and rail (271+512) bands.
        ChunkPos center = MagicMapChartingRules.landmarkConqueredStructureChunk(35840, 1024);
        int hydraX = center.x << 4;
        int hydraZ = center.z << 4;
        assertTrue(MagicMapChartingRules.isLandmarkCenterChunk(center.x, center.z));

        Map<ChunkPos, Optional<ResourceKey<Structure>>> store = new HashMap<>();
        AtomicInteger remainingBudget = new AtomicInteger(0);
        MagicMapCharting.UnloadedPredictionCache cache = new MagicMapCharting.UnloadedPredictionCache() {
            @Override
            @Nullable
            public Optional<ResourceKey<Structure>> get(int startChunkX, int startChunkZ) {
                return store.get(new ChunkPos(startChunkX, startChunkZ));
            }

            @Override
            public boolean tryConsumeBudget() {
                if (remainingBudget.get() <= 0) {
                    return false;
                }
                remainingBudget.decrementAndGet();
                return true;
            }

            @Override
            public void put(int startChunkX, int startChunkZ, @Nullable ResourceKey<Structure> predicted) {
                store.put(new ChunkPos(startChunkX, startChunkZ), Optional.ofNullable(predicted));
            }
        };

        // 1) Budget == 0 on cache miss -> deferred as UNKNOWN_UNLOADED, zero noise queries, cache not poisoned.
        FakeRotatingProbe probe = new FakeRotatingProbe();
        probe.defaultBiome = "twilightforest:forest";
        probe.variety = null; // forces walking all 10 Boss candidates + null variety
        MagicMapCharting.RotatingLandmarkResolution deferred =
                MagicMapCharting.resolveRotatingLandmarkKey(hydraX, hydraZ, zones, probe, cache);
        assertEquals(MagicMapCharting.RotatingLandmarkStatus.UNKNOWN_UNLOADED, deferred.status());
        assertTrue(probe.heightQueries.isEmpty(), "budget-deferred miss must not run height queries");
        assertTrue(probe.quartQueries.isEmpty(), "budget-deferred miss must not run biome queries");
        assertTrue(store.isEmpty(), "budget-deferred miss must not poison prediction cache");

        // 2) Grant 1 prediction budget: resolves to NONE (and caches negative result!) while intra-call
        //    memoization collapses duplicate same-coordinate height & biome queries across all 10 Bosses.
        remainingBudget.set(1);
        MagicMapCharting.RotatingLandmarkResolution predictedNone =
                MagicMapCharting.resolveRotatingLandmarkKey(hydraX, hydraZ, zones, probe, cache);
        assertEquals(MagicMapCharting.RotatingLandmarkStatus.NONE, predictedNone.status());
        assertEquals(0, remainingBudget.get());
        assertEquals(1, probe.heightQueries.size(),
                "quest_grove + dark_tower share one (+7,+7) stub column and must query height only once");
        assertTrue(probe.quartQueries.size() <= 3,
                "10 Bosses share at most 3 distinct stub coordinates; got " + probe.quartQueries.size());

        // 3) Repeated unloaded lookup even with budget == 0 hits negative cache with ZERO noise queries.
        int heightsAfterWarm = probe.heightQueries.size();
        int biomesAfterWarm = probe.quartQueries.size();
        MagicMapCharting.RotatingLandmarkResolution cachedNone =
                MagicMapCharting.resolveRotatingLandmarkKey(hydraX, hydraZ, zones, probe, cache);
        assertEquals(MagicMapCharting.RotatingLandmarkStatus.NONE, cachedNone.status());
        assertEquals(heightsAfterWarm, probe.heightQueries.size(), "cache hit must not query height");
        assertEquals(biomesAfterWarm, probe.quartQueries.size(), "cache hit must not query biome");

        // 4) Once the chunk actually loads, loadedStart overrides the cached negative prediction immediately.
        probe.loadedStarts.put(center,
                new MagicMapCharting.LoadedTwilightLandmarkStart(structureKey("hydra_lair")));
        MagicMapCharting.RotatingLandmarkResolution loadedOverride =
                MagicMapCharting.resolveRotatingLandmarkKey(hydraX, hydraZ, zones, probe, cache);
        assertEquals(MagicMapCharting.RotatingLandmarkStatus.RESOLVED, loadedOverride.status());
        assertEquals(structureKey("hydra_lair"), loadedOverride.structureKey());
        assertEquals(heightsAfterWarm, probe.heightQueries.size(), "loaded override must not run prediction");
    }

    @Test
    void parsesTwilightLandmarkIdsWithNegativeCoordinatesAndUnderscoredIcons() {
        MagicMapChartingRules.LandmarkDecoration hill =
                MagicMapChartingRules.parseTwilightLandmarkDecoration("twilightforest:hollow_hill_small_35864_-231");
        assertNotNull(hill);
        assertEquals("twilightforest:hollow_hill_small", hill.assetId());
        assertEquals(35864, hill.blockX());
        assertEquals(-231, hill.blockZ());

        MagicMapChartingRules.LandmarkDecoration maze =
                MagicMapChartingRules.parseTwilightLandmarkDecoration("twilightforest:hedge_maze_-35088_36864");
        assertNotNull(maze);
        assertEquals("twilightforest:hedge_maze", maze.assetId());
        assertEquals(-35088, maze.blockX());
        assertEquals(36864, maze.blockZ());

        MagicMapChartingRules.LandmarkDecoration zero =
                MagicMapChartingRules.parseTwilightLandmarkDecoration("twilightforest:final_castle_0_0");
        assertNotNull(zero);
        assertEquals("twilightforest:final_castle", zero.assetId());
        assertEquals(0, zero.blockX());
        assertEquals(0, zero.blockZ());

        MagicMapChartingRules.LandmarkDecoration extremes =
                MagicMapChartingRules.parseTwilightLandmarkDecoration("twilightforest:lich_tower_-2147483648_2147483647");
        assertNotNull(extremes);
        assertEquals(Integer.MIN_VALUE, extremes.blockX());
        assertEquals(Integer.MAX_VALUE, extremes.blockZ());

        for (String icon : List.of("hedge_maze", "small_hollow_hill", "medium_hollow_hill", "large_hollow_hill",
                "quest_grove", "naga_courtyard", "lich_tower", "labyrinth", "hydra_lair", "knight_stronghold",
                "dark_tower", "yeti_lair", "aurora_palace", "troll_caves", "final_castle")) {
            MagicMapChartingRules.LandmarkDecoration decoded =
                    MagicMapChartingRules.parseTwilightLandmarkDecoration("twilightforest:" + icon + "_-123_456");
            assertNotNull(decoded, icon);
            assertEquals("twilightforest:" + icon, decoded.assetId());
            assertEquals(-123, decoded.blockX());
            assertEquals(456, decoded.blockZ());
        }
    }

    @Test
    void ignoresNonTwilightAndMalformedDecorationIds() {
        List<String> notTwilightLandmarks = List.of(
                "",
                "player",
                "Steve",
                "frame-12,-3",
                "banner-12345",
                "minecraft:frame_-5_7",
                "minecraft:banner_-5_7",
                "minecraft:player_1_2",
                "othermod:hedge_maze_35864_-231",
                "dimblend_spyglass_minecraft:village@12,-3",
                "dimblend_spyglass_twilightforest:hedge_maze_35000_1000",
                "twilightforest_hedge_maze_1_2",
                "TWILIGHTFOREST:hedge_maze_1_2");
        for (String id : notTwilightLandmarks) {
            assertNull(MagicMapChartingRules.parseTwilightLandmarkDecoration(id), id);
        }

        List<String> malformed = List.of(
                "twilightforest:",
                "twilightforest:hedge_maze",
                "twilightforest:hedge_maze_",
                "twilightforest:hedge_maze_1",
                "twilightforest:hedge_maze_1_",
                "twilightforest:hedge_maze__1_2",
                "twilightforest:hedge_maze_1__2",
                "twilightforest:hedge_maze_1_2_3",
                "twilightforest:hedge_maze_a_2",
                "twilightforest:hedge_maze_1_b",
                "twilightforest:hedge_maze_1.5_2",
                "twilightforest:hedge_maze_+1_2",
                "twilightforest:hedge_maze_ 1_2",
                "twilightforest:hedge_maze_1_2 ",
                "twilightforest:hedge_maze_-_2",
                "twilightforest:hedge_maze_2147483648_0",
                "twilightforest:hedge_maze_0_-2147483649",
                "twilightforest:hedge_maze_99999999999999999999_0",
                "twilightforest:_1_2",
                "twilightforest:__1_2",
                "twilightforest:hedge__maze_1_2",
                "twilightforest:hedge_maze_1_x_2");
        for (String id : malformed) {
            assertNull(MagicMapChartingRules.parseTwilightLandmarkDecoration(id), id);
        }
        assertNull(MagicMapChartingRules.parseTwilightLandmarkDecoration(null));
    }

    @Test
    void conqueredStructureKeyUsesDecorationPixelOffsets() {
        assertEquals("twilightforest:hedge_maze_12_-3",
                MagicMapChartingRules.conqueredStructureId("twilightforest:hedge_maze", 12, -3));
        assertEquals("twilightforest:small_hollow_hill_0_0",
                MagicMapChartingRules.conqueredStructureId("twilightforest:small_hollow_hill", 0, 0));
    }

    @Test
    void decorationByteToBlockMatchesVanillaAddDecorationInverse() {
        // Exact round trip for every magic-map landmark origin (multiples of 16 blocks) at the
        // scales a magic map can carry, including the biased negative byte side.
        for (byte scale : new byte[] {3, 4}) {
            int blocksPerPixel = MagicMapChartingRules.blocksPerPixel(scale);
            for (int center : new int[] {-1024, 1024, 35840}) {
                for (int pixel = 0; pixel < 128; pixel++) {
                    int world = center + (pixel - 64) * 16;
                    float f = (float) (world - center) / (float) blocksPerPixel;
                    if (f < -63.0F || f > 63.0F) {
                        continue; // MapItemSavedData#addDecoration clips decorations beyond +/-63 px
                    }
                    int stored = (int) ((double) (f * 2.0F) + 0.5);
                    assertEquals(world, MagicMapChartingRules.decorationByteToBlock(stored, center, scale),
                            "scale=" + scale + " center=" + center + " world=" + world + " stored=" + stored);
                }
            }
        }
        // Vanilla truncates towards zero, so negative bytes sit one half-pixel towards zero.
        assertEquals(208, MagicMapChartingRules.decorationByteToBlock(-101, 1024, (byte) 4));
        assertEquals(272, MagicMapChartingRules.decorationByteToBlock(-93, 1024, (byte) 4));
        assertEquals(0, MagicMapChartingRules.decorationByteToBlock(-127, 1024, (byte) 4));
        assertEquals(1008, MagicMapChartingRules.decorationByteToBlock(-1, 1024, (byte) 4));
        assertEquals(1024, MagicMapChartingRules.decorationByteToBlock(0, 1024, (byte) 4));
        assertEquals(1824, MagicMapChartingRules.decorationByteToBlock(100, 1024, (byte) 4));
        assertEquals(34816, MagicMapChartingRules.decorationByteToBlock(-127, 35840, (byte) 4));
        assertEquals(36848, MagicMapChartingRules.decorationByteToBlock(126, 35840, (byte) 4));
    }

    @Test
    void landmarkConqueredStructureChunkIsTheExactChunkTwilightForestReads() {
        // LandmarkUtil.isConquered(worldX, worldZ) (TF 4.8.3345, javap -p -c) resolves
        // LegacyLandmarkPlacements.getNearestCenterXZ(worldX >> 4, worldZ >> 4) and reads that
        // centre chunk's STRUCTURE_STARTS data. Expected chunk coordinates below were computed
        // with the TF source formula (LegacyLandmarkPlacements.java:152-185).
        Map<ChunkPos, ChunkPos> expectedByBlockChunk = Map.ofEntries(
                Map.entry(new ChunkPos(0, 0), new ChunkPos(0, 0)),
                Map.entry(new ChunkPos(1, 0), new ChunkPos(0, 0)),
                Map.entry(new ChunkPos(0, 1), new ChunkPos(0, 0)),
                Map.entry(new ChunkPos(-1, -1), new ChunkPos(0, 0)),
                Map.entry(new ChunkPos(16, 16), new ChunkPos(16, 16)),
                Map.entry(new ChunkPos(2240, 64), new ChunkPos(2240, 62)),
                Map.entry(new ChunkPos(2240, 1), new ChunkPos(2241, 3)),
                Map.entry(new ChunkPos(-40, -40), new ChunkPos(-32, -31)),
                Map.entry(new ChunkPos(17, -17), new ChunkPos(18, -17)),
                Map.entry(new ChunkPos(100, 200), new ChunkPos(94, 208)),
                Map.entry(new ChunkPos(8, 8), new ChunkPos(16, 16)),
                Map.entry(new ChunkPos(7, 7), new ChunkPos(0, 0)),
                Map.entry(new ChunkPos(-9, 9), new ChunkPos(-18, 17)));
        for (Map.Entry<ChunkPos, ChunkPos> entry : expectedByBlockChunk.entrySet()) {
            int blockX = entry.getKey().x * 16 + 5;
            int blockZ = entry.getKey().z * 16 + 11;
            assertEquals(entry.getValue(), MagicMapChartingRules.landmarkConqueredStructureChunk(blockX, blockZ),
                    "chunk " + entry.getKey());
        }

        // Every 16x16-chunk region has exactly one landmark-centre chunk (the chunk that TF's
        // chunkHasLandmarkCenter reports as a centre), and for it TF reads the block's own chunk.
        for (int regionX = -2; regionX <= 2; regionX++) {
            for (int regionZ = -2; regionZ <= 2; regionZ++) {
                List<ChunkPos> centers = new ArrayList<>();
                for (int chunkX = regionX * 16 - 8; chunkX < regionX * 16 + 8; chunkX++) {
                    for (int chunkZ = regionZ * 16 - 8; chunkZ < regionZ * 16 + 8; chunkZ++) {
                        ChunkPos self = new ChunkPos(chunkX, chunkZ);
                        ChunkPos resolved = MagicMapChartingRules.landmarkConqueredStructureChunk(
                                chunkX << 4, chunkZ << 4);
                        // blockIsInLandmarkCenter(block) == chunkHasLandmarkCenter(block >> 4)
                        if (resolved.equals(self)) {
                            centers.add(self);
                        } else {
                            // A non-centre chunk resolves to some centre chunk of the same region.
                            assertTrue(Math.floorDiv(resolved.x + 8, 16) == regionX
                                    && Math.floorDiv(resolved.z + 8, 16) == regionZ,
                                    "nearest centre must stay in region " + regionX + "," + regionZ
                                            + " but " + self + " -> " + resolved);
                        }
                    }
                }
                assertEquals(1, centers.size(), "region " + regionX + "," + regionZ + " centers " + centers);
                ChunkPos center = centers.get(0);
                // At a landmark centre block (the only case addLandmarkIfAny reaches) the exact
                // chunk is the block's own chunk.
                assertEquals(center, MagicMapChartingRules.landmarkConqueredStructureChunk(center.x << 4, center.z << 4));
            }
        }
    }

    @Test
    void rotatingLandmarkPlanAndConquestKeyFollowVanillaDecorationBytes() {
        // Vanilla MapItemSavedData#addDecoration byte offsets: f = (block - center) / (1 << scale),
        // byte = (byte)(int)(f * 2.0F + 0.5). TFMagicMapData#addTFDecoration builds the
        // conqueredStructures key from those stored bytes (MagicMapItem#makeName).
        assertEquals(0, MagicMapChartingRules.decorationPixelByte(0, 0, MAP_SCALE));
        assertEquals(2, MagicMapChartingRules.decorationPixelByte(16, 0, MAP_SCALE));
        assertEquals(-1, MagicMapChartingRules.decorationPixelByte(-16, 0, MAP_SCALE));
        assertEquals(-101, MagicMapChartingRules.decorationPixelByte(208, 1024, MAP_SCALE));
        assertEquals("twilightforest:hedge_maze_0_0",
                MagicMapChartingRules.landmarkConqueredKey(
                        "twilightforest:hedge_maze", 0, 0, 0, 0, MAP_SCALE));
        assertEquals("twilightforest:hedge_maze_2_-1",
                MagicMapChartingRules.landmarkConqueredKey(
                        "twilightforest:hedge_maze", 16, -16, 0, 0, MAP_SCALE));
        assertEquals("twilightforest:hedge_maze_0_-101",
                MagicMapChartingRules.landmarkConqueredKey(
                        "twilightforest:hedge_maze", MAP_CENTER_X, 208, MAP_CENTER_X, MAP_CENTER_Z, MAP_SCALE));

        // Loaded centre chunk: the direct structure-start read is authoritative either way.
        assertEquals(MagicMapChartingRules.RotatingLandmarkAction.ADD_CONQUERED,
                MagicMapChartingRules.planRotatingLandmarkUpdate(Boolean.TRUE, true, false));
        assertEquals(MagicMapChartingRules.RotatingLandmarkAction.ADD_UNCONQUERED,
                MagicMapChartingRules.planRotatingLandmarkUpdate(Boolean.FALSE, true, true));
        assertTrue(MagicMapChartingRules.RotatingLandmarkAction.ADD_UNCONQUERED.updatesDecoration());
        assertFalse(MagicMapChartingRules.RotatingLandmarkAction.ADD_UNCONQUERED.conquered());

        // Unloaded centre chunk: an existing decoration is left untouched...
        assertEquals(MagicMapChartingRules.RotatingLandmarkAction.KEEP_EXISTING,
                MagicMapChartingRules.planRotatingLandmarkUpdate(null, true, false));
        assertEquals(MagicMapChartingRules.RotatingLandmarkAction.KEEP_EXISTING,
                MagicMapChartingRules.planRotatingLandmarkUpdate(null, true, true));
        assertFalse(MagicMapChartingRules.RotatingLandmarkAction.KEEP_EXISTING.updatesDecoration());
        // ...and a missing one keeps a saved conquest flag (allowed orphan) or starts unconquered.
        assertEquals(MagicMapChartingRules.RotatingLandmarkAction.ADD_CONQUERED,
                MagicMapChartingRules.planRotatingLandmarkUpdate(null, false, true));
        assertEquals(MagicMapChartingRules.RotatingLandmarkAction.ADD_UNCONQUERED,
                MagicMapChartingRules.planRotatingLandmarkUpdate(null, false, false));
        assertTrue(MagicMapChartingRules.RotatingLandmarkAction.ADD_CONQUERED.conquered());
    }

    @Test
    void rotatingConquestReadsLoadedStructureStartOnlyAndNeverCallsGetChunk() throws Exception {
        String name = "twilightforest:hedge_maze_0_0";
        String key = MagicMapChartingRules.landmarkConqueredKey(
                "twilightforest:hedge_maze", 0, 0, 0, 0, MAP_SCALE);
        assertEquals(name, key);
        Set<String> savedDecorations = new HashSet<>();
        List<String> conqueredStructures = new ArrayList<>();
        List<Boolean> appliedFlags = new ArrayList<>();

        // Simulated chunk cache keyed by chunk pos: get(...) == null means the chunk is not
        // loaded (cold cache). Only the chunk TF's isConquered would read may be asked for.
        Map<ChunkPos, Boolean> loadedStarts = new HashMap<>();
        List<ChunkPos> lookups = new ArrayList<>();
        BiFunction<Integer, Integer, Boolean> loadedConquest = (chunkX, chunkZ) -> {
            ChunkPos pos = new ChunkPos(chunkX, chunkZ);
            lookups.add(pos);
            return loadedStarts.get(pos);
        };

        // Cold cache (centre chunk unloaded): a new icon is still placed unconquered and the
        // lookup asks only the TF-derived centre chunk (0, 0). Vanilla addDecoration already
        // marks/syncs a new icon, so no extra bookkeeping dirty is needed.
        assertEquals(new ChunkPos(0, 0), MagicMapChartingRules.landmarkConqueredStructureChunk(0, 0));
        Boolean loaded = loadedConquest.apply(0, 0);
        assertNull(loaded);
        assertFalse(MagicMapChartingRules.applyRotatingLandmarkUpdate(
                loaded, savedDecorations.contains(name), key, conqueredStructures,
                tfAddDecoration(savedDecorations, conqueredStructures, name, key, appliedFlags)));
        assertEquals(List.of(new ChunkPos(0, 0)), lookups);
        assertEquals(List.of(Boolean.FALSE), appliedFlags);
        assertTrue(savedDecorations.contains(name));
        assertTrue(conqueredStructures.isEmpty());

        // Loaded, unconquered structure start: authoritative false, still clean.
        loadedStarts.put(new ChunkPos(0, 0), false);
        appliedFlags.clear();
        lookups.clear();
        loaded = loadedConquest.apply(0, 0);
        assertFalse(MagicMapChartingRules.applyRotatingLandmarkUpdate(
                loaded, savedDecorations.contains(name), key, conqueredStructures,
                tfAddDecoration(savedDecorations, conqueredStructures, name, key, appliedFlags)));
        assertEquals(List.of(new ChunkPos(0, 0)), lookups);
        assertEquals(List.of(Boolean.FALSE), appliedFlags);
        assertTrue(conqueredStructures.isEmpty());

        // Loaded, conquered structure start: the direct read (getChunkNow ->
        // getStartForStructure, never level.getChunk) says true, so the icon flips and
        // conqueredStructures changes -> caller must setDirty + sync decorations.
        loadedStarts.put(new ChunkPos(0, 0), true);
        appliedFlags.clear();
        loaded = loadedConquest.apply(0, 0);
        assertTrue(MagicMapChartingRules.applyRotatingLandmarkUpdate(
                loaded, savedDecorations.contains(name), key, conqueredStructures,
                tfAddDecoration(savedDecorations, conqueredStructures, name, key, appliedFlags)));
        assertEquals(List.of(Boolean.TRUE), appliedFlags);
        assertEquals(List.of("twilightforest:hedge_maze_0_0"), conqueredStructures);

        // A block in chunk (1, 0) resolves to the nearest landmark-centre chunk (0, 0), not its
        // raw chunk: the lookup never touches the block's own chunk.
        String edgeName = "twilightforest:hedge_maze_2_0";
        String edgeKey = MagicMapChartingRules.landmarkConqueredKey(
                "twilightforest:hedge_maze", 16, 0, 0, 0, MAP_SCALE);
        assertEquals(new ChunkPos(0, 0), MagicMapChartingRules.landmarkConqueredStructureChunk(16, 0));
        assertEquals(edgeName, edgeKey);
        lookups.clear();
        loaded = loadedConquest.apply(0, 0);
        assertTrue(loaded);
        assertEquals(List.of(new ChunkPos(0, 0)), lookups);
        assertTrue(MagicMapChartingRules.applyRotatingLandmarkUpdate(
                loaded, savedDecorations.contains(edgeName), edgeKey, conqueredStructures,
                tfAddDecoration(savedDecorations, conqueredStructures, edgeName, edgeKey, appliedFlags)));
        assertTrue(savedDecorations.contains(edgeName));
        assertEquals(List.of("twilightforest:hedge_maze_0_0", "twilightforest:hedge_maze_2_0"),
                conqueredStructures);

        // Source contract: the charting loop never calls a loading getChunk(...), reads the
        // structure start directly from the getChunkNow LevelChunk, only calls TF's
        // LandmarkUtil.isConquered on the native-dimension branch, and wires the returned
        // bookkeeping flag to setDirty + decoration sync.
        String source = Files.readString(TestSourceTree.mainFile("java/dimblend/compat/MagicMapCharting.java"));
        String code = source.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("(?m)//.*$", "");
        assertFalse(Pattern.compile("\\bgetChunk\\s*\\(").matcher(code).find(),
                "MagicMapCharting must never call getChunk(...)");
        assertTrue(code.contains("getChunkNow(chunkX, chunkZ)"));
        assertTrue(code.contains("getStartForStructure(structure)"));
        int isConqueredCalls = code.split("LandmarkUtil\\.isConquered\\(", -1).length - 1;
        assertEquals(1, isConqueredCalls, "only the native-dimension branch may call LandmarkUtil.isConquered");
        assertTrue(code.indexOf("LandmarkUtil.isConquered(") < code.indexOf("addRotatingLandmarkDecoration("),
                "LandmarkUtil.isConquered must sit in the non-rotating branch before the rotating helper");
        assertTrue(Pattern.compile("if \\(conquestBookkeepingChanged\\) \\{\\s*map\\.markDirty\\(\\);\\s*decorationsSync\\.run\\(\\);")
                        .matcher(code).find(),
                "conquest-only bookkeeping change must mark the map dirty and run the decoration sync hook");
        assertTrue(code.contains("data.setDirty()"), "production markDirty must call MapItemSavedData#setDirty");
        assertTrue(code.contains("dimblend$setDecorationsDirty()"),
                "production sync hook must call the setDecorationsDirty invoker");
        // Terrain color sampling keeps the seeded 8-corner BiomeManager zoom backed by getChunkNow
        // + getUncachedNoiseBiome (never LevelReader#getBiome on the rotating path).
        assertTrue(code.contains("sampleBiomeNonBlocking("),
                "rotating terrain biome read must use non-blocking getChunkNow + getUncachedNoiseBiome");
        assertTrue(code.contains("withDifferentSource("),
                "terrain color sampling must preserve BiomeManager 8-corner Voronoi zoom via withDifferentSource");
        assertTrue(code.contains("getUncachedNoiseBiome("),
                "unloaded terrain biome fallback must use getUncachedNoiseBiome without awaiting chunk BIOMES future");
        assertTrue(code.contains("TwilightBand.sampleY(level)"),
                "terrain colors must still sample the lifted surface Y, not Y=0");
        assertFalse(Pattern.compile("sampleBiomeNonBlocking\\([^)]*,\\s*0\\s*,").matcher(code).find(),
                "terrain biome sampling must never read block Y 0 (twilightforest:underground)");
        // Rotating landmark add + prune share one resolver aligned with real structure generation:
        // loaded real StructureStart first (getAllStarts), otherwise direct quart biome lookup at
        // the exact TF structure stub (never BiomeManager's 8-corner zoom).
        assertTrue(code.contains("resolveRotatingLandmarkKey("),
                "rotating landmark add and prune must share resolveRotatingLandmarkKey");
        assertTrue(code.contains("getAllStarts()"),
                "loaded landmark-centre chunks must read their real StructureStart map");
        assertTrue(code.contains("getNoiseBiome("),
                "unloaded landmark prediction must use direct BiomeSource#getNoiseBiome quart lookup");
        assertTrue(code.contains("QuartPos.fromBlock("),
                "unloaded landmark prediction must convert exact stub block coordinates to quart positions");
        assertTrue(code.contains("rotatingStubSpec(") && code.contains("rotatingStubBlockY("),
                "unloaded landmark prediction must use the TF 4.8.3345 structure stub coordinates and Y rule");
        assertFalse(code.contains("pickRotatingLandmarkAtBlock"),
                "the old region-grid 8-corner landmark rule must be gone");
        assertFalse(code.contains("LandmarkBiomeSampler"),
                "the old BiomeManager-backed landmark sampler must be gone");
        assertFalse(code.contains("TFStructures."),
                "rotating icon keys come from registry paths; no TF static registry class in this headless-loadable class");
        assertTrue(Pattern.compile("planBlockedLandmarkPrune\\(\\s*snapshots,[\\s\\S]*?expectedIcons\\)").matcher(code).find(),
                "pruning must pass the shared expected-icon lookup so stale non-Boss icons are dropped");
        int addLandmarkStart = code.indexOf("private static void addLandmarkIfAny(");
        int addLandmarkEnd = code.indexOf("static boolean isConqueredStructureStart(", addLandmarkStart);
        assertTrue(addLandmarkStart >= 0 && addLandmarkEnd > addLandmarkStart,
                "addLandmarkIfAny must precede the structure-start reader");
        String addLandmarkBody = code.substring(addLandmarkStart, addLandmarkEnd);
        assertTrue(addLandmarkBody.contains("rotatingLandmarkKeyAt(level, worldX, worldZ, landmarkZones)"),
                "addLandmarkIfAny must select the rotating icon through the shared zone-gated resolver");
        assertTrue(addLandmarkBody.contains("landmark.getMapIcon()"),
                "the placed icon must come from LandmarkStructure#getMapIcon");
        int expectedStart = code.indexOf(
                "private static MagicMapChartingRules.ExpectedLandmarkIcon expectedRotatingLandmarkIcon(");
        int expectedEnd = code.indexOf("private static void syncSpyglassBanners(", expectedStart);
        assertTrue(expectedStart >= 0 && expectedEnd > expectedStart,
                "expectedRotatingLandmarkIcon must precede the spyglass section");
        String expectedBody = code.substring(expectedStart, expectedEnd);
        assertTrue(expectedBody.contains("rotatingLandmarkKeyAt(level, worldX, worldZ, zones)"),
                "prune expected-icon lookup must reuse the same rotating landmark resolver as add");
        assertTrue(code.contains("icon.value().assetId().toString()"),
                "expected icon asset ids must compare against MapDecorationType#assetId like the saved decoration type");
    }

    // ------------------------------------------------------------------ rotating Boss icons (surface-biome rule)

    /** TwilightBand.DEFAULT_Y_OFFSET: the +64 lift of the rotating Twilight band. */
    private static final int BOSS_SAMPLE_Y = TwilightBand.DEFAULT_Y_OFFSET;

    /** One real region-17 landmark centre and the structure its real biome tag selects. */
    private record LandmarkSite(int blockX, int blockZ, String surfaceBiome, String structure) {
    }

    /**
     * Fake {@link MagicMapCharting.RotatingLandmarkProbe} mirroring TF 4.8.3345 structure biome
     * tags ({@code valid_*_biomes}) and recording every lookup, so tests can assert exact stub
     * coordinates, Y rules, variety calls and loaded-start priority without a server.
     */
    private static class FakeRotatingProbe implements MagicMapCharting.RotatingLandmarkProbe {
        static final Map<String, Set<String>> STRUCTURE_BIOMES = Map.ofEntries(
                Map.entry("quest_grove", Set.of("twilightforest:enchanted_forest")),
                Map.entry("labyrinth", Set.of("twilightforest:swamp")),
                Map.entry("hydra_lair", Set.of("twilightforest:fire_swamp")),
                Map.entry("knight_stronghold", Set.of("twilightforest:dark_forest")),
                Map.entry("dark_tower", Set.of("twilightforest:dark_forest_center")),
                Map.entry("yeti_cave", Set.of("twilightforest:snowy_forest")),
                Map.entry("aurora_palace", Set.of("twilightforest:glacier")),
                Map.entry("troll_cave", Set.of("twilightforest:highlands")),
                Map.entry("final_castle", Set.of("twilightforest:final_plateau")),
                Map.entry("hedge_maze", Set.of(
                        "twilightforest:forest", "twilightforest:dense_forest", "twilightforest:firefly_forest",
                        "twilightforest:clearing", "twilightforest:oak_savannah", "twilightforest:mushroom_forest",
                        "twilightforest:dense_mushroom_forest", "twilightforest:spooky_forest")));

        final List<String> quartQueries = new ArrayList<>();
        final List<String> heightQueries = new ArrayList<>();
        final List<ChunkPos> loadedCalls = new ArrayList<>();
        final List<ChunkPos> varietyCalls = new ArrayList<>();
        final Map<ChunkPos, MagicMapCharting.LoadedTwilightLandmarkStart> loadedStarts = new HashMap<>();
        final Map<String, String> biomeAtStub = new HashMap<>();
        String defaultBiome = "twilightforest:forest";
        int seaLevel = BOSS_SAMPLE_Y;
        int surfaceHeight = 90;
        ResourceKey<Structure> variety = structureKey("hedge_maze");
        boolean failOnBiomeQuery = false;

        @Override
        @Nullable
        public MagicMapCharting.LoadedTwilightLandmarkStart loadedStart(int startChunkX, int startChunkZ) {
            loadedCalls.add(new ChunkPos(startChunkX, startChunkZ));
            return loadedStarts.get(new ChunkPos(startChunkX, startChunkZ));
        }

        @Override
        public int seaLevel() {
            return seaLevel;
        }

        @Override
        public int firstOccupiedHeight(int blockX, int blockZ) {
            heightQueries.add(blockX + "," + blockZ);
            return surfaceHeight;
        }

        @Override
        @Nullable
        public ResourceKey<Biome> directQuartBiome(int blockX, int blockY, int blockZ) {
            if (failOnBiomeQuery) {
                throw new AssertionError("loaded StructureStart must be authoritative; no biome query expected");
            }
            String query = blockX + "," + blockY + "," + blockZ;
            quartQueries.add(query);
            return biomeKey(biomeAtStub.getOrDefault(query, defaultBiome));
        }

        @Override
        @Nullable
        public ResourceKey<Structure> varietyLandmark(int centerChunkX, int centerChunkZ) {
            varietyCalls.add(new ChunkPos(centerChunkX, centerChunkZ));
            return variety;
        }

        @Override
        public boolean landmarkAcceptsBiome(ResourceKey<Structure> structure, @Nullable ResourceKey<Biome> biome) {
            if (biome == null || !"twilightforest".equals(structure.location().getNamespace())) {
                return false;
            }
            Set<String> accepted = STRUCTURE_BIOMES.get(structure.location().getPath());
            return accepted != null && accepted.contains(biome.location().toString());
        }
    }

    private static ResourceKey<Biome> biomeKey(String id) {
        return ResourceKey.create(Registries.BIOME, ResourceLocation.parse(id));
    }

    private static ResourceKey<Structure> structureKey(String path) {
        return ResourceKey.create(Registries.STRUCTURE, ResourceLocation.fromNamespaceAndPath("twilightforest", path));
    }

    @Test
    void rotatingBossBiomeTableMirrorsTwilightForestBiome2Structures() {
        Map<String, String> expected = Map.ofEntries(
                Map.entry("enchanted_forest", "quest_grove"),
                Map.entry("lake", "quest_island"),
                Map.entry("swamp", "labyrinth"),
                Map.entry("fire_swamp", "hydra_lair"),
                Map.entry("dark_forest", "knight_stronghold"),
                Map.entry("dark_forest_center", "dark_tower"),
                Map.entry("snowy_forest", "yeti_cave"),
                Map.entry("glacier", "aurora_palace"),
                Map.entry("highlands", "troll_cave"),
                Map.entry("final_plateau", "final_castle"));
        assertEquals(10, expected.size());
        for (Map.Entry<String, String> entry : expected.entrySet()) {
            ResourceKey<Biome> biome = ResourceKey.create(
                    Registries.BIOME, ResourceLocation.fromNamespaceAndPath("twilightforest", entry.getKey()));
            assertEquals(entry.getValue(),
                    MagicMapChartingRules.rotatingBossStructurePath(biome), entry.getKey());
            ResourceKey<Structure> landmark = MagicMapChartingRules.rotatingBossLandmark(biome);
            assertEquals(structureKey(entry.getValue()), landmark, entry.getKey());
            assertNotNull(landmark);
        }
        // Normal Twilight forest biomes are not in BIOME_2_STRUCTURES -> variety landmark fallback.
        for (String variety : List.of("forest", "dense_forest", "firefly_forest", "clearing", "oak_savannah",
                "stream", "mushroom_forest", "dense_mushroom_forest", "spooky_forest", "thornlands",
                "highlands_underground", "underground")) {
            ResourceKey<Biome> biome = ResourceKey.create(
                    Registries.BIOME, ResourceLocation.fromNamespaceAndPath("twilightforest", variety));
            assertNull(MagicMapChartingRules.rotatingBossStructurePath(biome), variety);
            assertNull(MagicMapChartingRules.rotatingBossLandmark(biome), variety);
        }
        // The biome the old Y=0 sample actually read is not a Boss biome; non-TF biomes neither.
        assertNull(MagicMapChartingRules.rotatingBossLandmark(biomeKey("twilightforest:underground")));
        assertNull(MagicMapChartingRules.rotatingBossLandmark(biomeKey("minecraft:plains")));
        assertNull(MagicMapChartingRules.rotatingBossLandmark(null));
    }

    @Test
    void rotatingUnloadedLandmarkPredictionUsesExactStructureStubsAndVarietyFallback() {
        // Real region-17 landmark centres. Block coords are where TF's decoration id puts the
        // icon; the real start chunk is the block's own chunk (the jittered
        // LegacyLandmarkPlacements centre chunk, NOT a rounded multiple-of-16 grid chunk).
        List<LandmarkSite> centres = List.of(
                new LandmarkSite(35088, -528, "snowy_forest", "yeti_cave"),
                new LandmarkSite(35296, 496, "dark_forest_center", "dark_tower"),
                new LandmarkSite(35328, -512, "swamp", "labyrinth"),
                new LandmarkSite(35584, -512, "highlands", "troll_cave"),
                new LandmarkSite(35600, 544, "final_plateau", "final_castle"),
                new LandmarkSite(35824, -768, "enchanted_forest", "quest_grove"),
                new LandmarkSite(35840, 512, "fire_swamp", "hydra_lair"),
                new LandmarkSite(36064, 512, "glacier", "aurora_palace"),
                new LandmarkSite(36368, 544, "dark_forest", "knight_stronghold"));

        for (LandmarkSite centre : centres) {
            ChunkPos centerChunk = new ChunkPos(centre.blockX() >> 4, centre.blockZ() >> 4);
            assertEquals(centerChunk, MagicMapChartingRules.landmarkConqueredStructureChunk(
                    centre.blockX(), centre.blockZ()), "test site must be a real landmark-centre chunk: " + centre);
            assertTrue(MagicMapChartingRules.isLandmarkCenterChunk(centerChunk.x, centerChunk.z), centre.toString());

            ResourceKey<Structure> expected = structureKey(centre.structure());
            MagicMapChartingRules.RotatingStubSpec spec = MagicMapChartingRules.rotatingStubSpec(expected);
            int stubX = MagicMapChartingRules.rotatingStubBlockCoordinate(centerChunk.x, spec);
            int stubZ = MagicMapChartingRules.rotatingStubBlockCoordinate(centerChunk.z, spec);
            int stubY = spec.elevation() == MagicMapChartingRules.RotatingStubElevation.SURFACE_FLOOR
                    ? 90
                    : BOSS_SAMPLE_Y;

            FakeRotatingProbe probe = new FakeRotatingProbe();
            probe.biomeAtStub.put(stubX + "," + stubY + "," + stubZ, "twilightforest:" + centre.surfaceBiome());

            MagicMapCharting.RotatingLandmarkResolution picked = MagicMapCharting.resolveRotatingLandmarkKey(
                    centre.blockX(), centre.blockZ(), null, probe);
            assertEquals(MagicMapCharting.RotatingLandmarkStatus.RESOLVED, picked.status(), centre.surfaceBiome());
            assertEquals(expected, picked.structureKey(), centre.surfaceBiome());
            String stubQuery = stubX + "," + stubY + "," + stubZ;
            assertTrue(probe.quartQueries.contains(stubQuery),
                    "biome must be sampled at the structure's exact generation stub " + stubQuery
                            + "; queries were " + probe.quartQueries);
            assertEquals(List.of(centerChunk), probe.loadedCalls,
                    "the real centre chunk must be probed once with getChunkNow-style loadedStart");
            assertTrue(probe.varietyCalls.isEmpty(), "a Boss biome must not consult the variety fallback");
            if (spec.elevation() == MagicMapChartingRules.RotatingStubElevation.SURFACE_FLOOR) {
                assertTrue(probe.heightQueries.contains(stubX + "," + stubZ),
                        "SURFACE_FLOOR structures must read getFirstOccupiedHeight at the stub column");
                assertTrue(probe.quartQueries.contains(stubQuery),
                        "SURFACE_FLOOR Y is max(surface, sea+1), here 90");
            } else {
                assertTrue(probe.quartQueries.contains(stubQuery),
                        "SEA_LEVEL structures must sample at y=64: " + stubQuery);
                assertTrue(probe.quartQueries.stream().noneMatch(query -> query.split(",")[1].equals("0")),
                        "no stub query may sample block Y 0 (twilightforest:underground): " + probe.quartQueries);
            }
        }

        // Normal Twilight surface biome: no Boss structure accepts it at its stub, so the variety
        // landmark is picked using the actual centre chunk (what LandmarkGridPlacement checks).
        ChunkPos hydraChunk = new ChunkPos(35840 >> 4, 512 >> 4);
        FakeRotatingProbe forestProbe = new FakeRotatingProbe();
        assertEquals(structureKey("hedge_maze"),
                MagicMapCharting.resolveRotatingLandmarkKey(35840, 512, null, forestProbe).structureKey());
        assertEquals(List.of(hydraChunk), forestProbe.varietyCalls,
                "pickVarietyLandmark must receive the real centre chunk, not a rounded grid chunk");

        // lake maps to twilightforest:quest_island, which has no registered structure in TF
        // 4.8.3345, and lake is not in any variety structure's biomes -> no icon at all.
        FakeRotatingProbe lakeProbe = new FakeRotatingProbe();
        lakeProbe.defaultBiome = "twilightforest:lake";
        MagicMapCharting.RotatingLandmarkResolution lakeResolution =
                MagicMapCharting.resolveRotatingLandmarkKey(35840, 512, null, lakeProbe);
        assertEquals(MagicMapCharting.RotatingLandmarkStatus.NONE, lakeResolution.status());
        assertNull(lakeResolution.structureKey());
        assertEquals(List.of(hydraChunk), lakeProbe.varietyCalls);
    }

    @Test
    void rotatingBossIconsInRailCorridorOrWallZonesAreStillSuppressed() {
        BandLayout layout = sevenLaneLayout();
        IntPredicate walls = wallColumns(layout);
        MagicMapCharting.LandmarkZones zones = new MagicMapCharting.LandmarkZones(BAND, walls);

        // Real landmark-centre chunks inside a no-structure zone: corridor (z=48, 240, -240),
        // west wall band (x=34800, region 17), east wall band (x=36832). All are valid Boss
        // biome columns at their generation stub.
        List<LandmarkSite> blocked = List.of(
                new LandmarkSite(35856, 48, "fire_swamp", "hydra_lair"),
                new LandmarkSite(35808, 240, "fire_swamp", "hydra_lair"),
                new LandmarkSite(35808, -240, "fire_swamp", "hydra_lair"),
                new LandmarkSite(34800, 512, "dark_forest", "knight_stronghold"),
                new LandmarkSite(36832, 480, "glacier", "aurora_palace"));

        for (LandmarkSite site : blocked) {
            assertTrue(MagicMapChartingRules.isBlockedLandmarkOrigin(site.blockX(), site.blockZ(), BAND, walls),
                    "site must be inside a no-structure zone: " + site);
            assertTrue(MagicMapChartingRules.isLandmarkCenterChunk(site.blockX() >> 4, site.blockZ() >> 4),
                    "test site must be a real landmark-centre chunk: " + site);
            FakeRotatingProbe bossProbe = new FakeRotatingProbe();
            bossProbe.defaultBiome = "twilightforest:" + site.surfaceBiome();

            assertEquals(MagicMapCharting.RotatingLandmarkStatus.NONE,
                    MagicMapCharting.resolveRotatingLandmarkKey(site.blockX(), site.blockZ(), zones, bossProbe).status(),
                    "Boss icon must be suppressed inside a no-structure zone: " + site);
            assertTrue(bossProbe.loadedCalls.isEmpty(), "blocked columns must not even check the start chunk");
            assertTrue(bossProbe.quartQueries.isEmpty(), "blocked columns must not even sample the biome");
            assertTrue(bossProbe.varietyCalls.isEmpty());

            // Same column with no zone gate resolves the Boss icon: the zone is the only cause.
            assertEquals(structureKey(site.structure()),
                    MagicMapCharting.resolveRotatingLandmarkKey(site.blockX(), site.blockZ(), null, bossProbe)
                            .structureKey(),
                    "open column picks the Boss icon: " + site);

            // Variety icons are gated by the very same zone check.
            FakeRotatingProbe forestProbe = new FakeRotatingProbe();
            assertEquals(MagicMapCharting.RotatingLandmarkStatus.NONE,
                    MagicMapCharting.resolveRotatingLandmarkKey(site.blockX(), site.blockZ(), zones, forestProbe).status(),
                    "variety icon must be suppressed in the same zone: " + site);
            assertEquals(structureKey("hedge_maze"),
                    MagicMapCharting.resolveRotatingLandmarkKey(site.blockX(), site.blockZ(), null, forestProbe)
                            .structureKey());
        }

        // Allowed region-17 centres with the real wall predicate: a far valid Boss stays resolved,
        // while the wall-edge Yeti centre (only 1 block outside the west wall band) has a
        // conservative AABB that can reach into the wall zone, so an unloaded prediction is UNKNOWN.
        LandmarkSite hydra = new LandmarkSite(35840, 512, "fire_swamp", "hydra_lair");
        LandmarkSite yeti = new LandmarkSite(35088, -528, "snowy_forest", "yeti_cave");
        for (LandmarkSite site : List.of(hydra, yeti)) {
            assertFalse(MagicMapChartingRules.isBlockedLandmarkOrigin(site.blockX(), site.blockZ(), BAND, walls));
        }
        FakeRotatingProbe hydraProbe = new FakeRotatingProbe();
        hydraProbe.defaultBiome = "twilightforest:fire_swamp";
        MagicMapCharting.RotatingLandmarkResolution hydraResolution =
                MagicMapCharting.resolveRotatingLandmarkKey(hydra.blockX(), hydra.blockZ(), zones, hydraProbe);
        assertEquals(MagicMapCharting.RotatingLandmarkStatus.RESOLVED, hydraResolution.status());
        assertEquals(structureKey("hydra_lair"), hydraResolution.structureKey());

        FakeRotatingProbe yetiProbe = new FakeRotatingProbe();
        yetiProbe.defaultBiome = "twilightforest:snowy_forest";
        MagicMapCharting.RotatingLandmarkResolution yetiResolution =
                MagicMapCharting.resolveRotatingLandmarkKey(yeti.blockX(), yeti.blockZ(), zones, yetiProbe);
        assertEquals(MagicMapCharting.RotatingLandmarkStatus.UNKNOWN_UNLOADED, yetiResolution.status(),
                "unloaded wall-edge Yeti AABB may cross the wall band and must be deferred as UNKNOWN");
        assertNull(yetiResolution.structureKey());

        // Persisted Boss icons inside the zones are pruned by the blocked-zone rule even though
        // their surface biome would expect exactly that Boss icon at the open column.
        MagicMapChartingRules.DecorationSnapshot hydraInCorridor =
                tfDecorationAt("twilightforest:hydra_lair", 35856, 48);
        MagicMapChartingRules.DecorationSnapshot knightInWall =
                tfDecorationAt("twilightforest:knight_stronghold", 34800, 512);
        List<String> conquered = new ArrayList<>(List.of(
                conqueredAt("twilightforest:hydra_lair", 35856, 48),
                conqueredAt("twilightforest:knight_stronghold", 34800, 512)));
        MagicMapChartingRules.ExpectedLandmarkIcons mustNotBeConsulted = (blockX, blockZ) -> {
            throw new AssertionError("blocked landmark " + blockX + "," + blockZ + " must not consult expected icons");
        };
        MagicMapChartingRules.LandmarkPruneResult bossPlan = MagicMapChartingRules.planBlockedLandmarkPrune(
                List.of(hydraInCorridor, knightInWall), conquered,
                MAP_CENTER_X, MAP_CENTER_Z, MAP_SCALE, BAND, walls, mustNotBeConsulted);
        assertEquals(List.of("twilightforest:hydra_lair_35856_48", "twilightforest:knight_stronghold_34800_512"),
                bossPlan.removedDecorationIds());
        assertEquals(List.of(
                conqueredAt("twilightforest:hydra_lair", 35856, 48),
                conqueredAt("twilightforest:knight_stronghold", 34800, 512)), bossPlan.removedConqueredEntries());
    }

    @Test
    void rotatingStubGeometryMatchesTwilightForestSpecs() {
        // center_in_chunk=false structures sample the chunk minimum block (+0), not +7.
        for (String path : List.of("yeti_cave", "troll_cave")) {
            MagicMapChartingRules.RotatingStubSpec spec = MagicMapChartingRules.rotatingStubSpec(structureKey(path));
            assertEquals(0, spec.centerOffset(), path);
            assertEquals(MagicMapChartingRules.RotatingStubElevation.SEA_LEVEL, spec.elevation(), path);
            assertEquals(35088, MagicMapChartingRules.rotatingStubBlockCoordinate(2193, spec));
            assertEquals(-528, MagicMapChartingRules.rotatingStubBlockCoordinate(-33, spec));
        }
        // adjust_structure_elevation=true with the default DecorationClearance path:
        // dimblend's unclamped mixin -> max(getFirstOccupiedHeight, seaLevel + 1).
        for (String path : List.of("dark_tower", "quest_grove", "mushroom_tower")) {
            MagicMapChartingRules.RotatingStubSpec spec = MagicMapChartingRules.rotatingStubSpec(structureKey(path));
            assertEquals(7, spec.centerOffset(), path);
            assertEquals(MagicMapChartingRules.RotatingStubElevation.SURFACE_FLOOR, spec.elevation(), path);
        }
        MagicMapChartingRules.RotatingStubSpec surfaceFloor =
                MagicMapChartingRules.rotatingStubSpec(structureKey("dark_tower"));
        assertEquals(80, MagicMapChartingRules.rotatingStubBlockY(surfaceFloor, 35303, 503, 64, (x, z) -> 80));
        assertEquals(65, MagicMapChartingRules.rotatingStubBlockY(surfaceFloor, 35303, 503, 64, (x, z) -> 40),
                "surface below sea + 1 must be lifted to the sea + 1 floor");
        // Variety overrides: WorldUtil.adjustForTerrain max heights 32 / 24 / 40 and the Naga +2.
        assertEquals(new MagicMapChartingRules.RotatingStubSpec(
                        7, MagicMapChartingRules.RotatingStubElevation.TERRAIN_AVERAGE, 32, 0),
                MagicMapChartingRules.rotatingStubSpec(structureKey("lich_tower")));
        assertEquals(new MagicMapChartingRules.RotatingStubSpec(
                        7, MagicMapChartingRules.RotatingStubElevation.TERRAIN_AVERAGE, 24, 0),
                MagicMapChartingRules.rotatingStubSpec(structureKey("hedge_maze")));
        assertEquals(new MagicMapChartingRules.RotatingStubSpec(
                        7, MagicMapChartingRules.RotatingStubElevation.TERRAIN_AVERAGE, 40, 2),
                MagicMapChartingRules.rotatingStubSpec(structureKey("naga_courtyard")));
        // Bosses / hollow hills use the common +7 sea-level stub.
        for (String path : List.of("hydra_lair", "labyrinth", "knight_stronghold", "aurora_palace",
                "final_castle", "small_hollow_hill", "medium_hollow_hill", "large_hollow_hill")) {
            assertEquals(MagicMapChartingRules.RotatingStubSpec.DEFAULT,
                    MagicMapChartingRules.rotatingStubSpec(structureKey(path)), path);
        }
        assertEquals(MagicMapChartingRules.RotatingStubSpec.DEFAULT,
                MagicMapChartingRules.rotatingStubSpec(biomeStructureKey("minecraft", "village")));
        assertEquals(MagicMapChartingRules.RotatingStubSpec.DEFAULT, MagicMapChartingRules.rotatingStubSpec(null));

        // WorldUtil.adjustForTerrain: 4x4 Mth.lerpDiscrete samples over chunk +/- maxHeight,
        // sorted high-to-low, weights 1..16, rounded, then + extraY.
        assertEquals(72, MagicMapChartingRules.worldUtilTerrainAverage(0, 0, 32, 2, (x, z) -> 70),
                "constant surface height keeps the value, then adds extraY");
        // Chunk 0, maxHeight 32: sample axes are lerpDiscrete({0,1/3,2/3,1}, -32, 47) = {-32,-5,21,47}.
        // Heights z+100 produce {68,95,121,147} each x4: (10*147 + 26*121 + 42*95 + 58*68)/136 = 92.28 -> 92, +2 = 94.
        List<String> sampled = new ArrayList<>();
        int averaged = MagicMapChartingRules.worldUtilTerrainAverage(0, 0, 32, 2, (x, z) -> {
            sampled.add(x + "," + z);
            return z + 100;
        });
        assertEquals(94, averaged);
        assertEquals(16, sampled.size(), "4x4 surface samples");
        for (String sample : sampled) {
            String[] parts = sample.split(",");
            int x = Integer.parseInt(parts[0]);
            int z = Integer.parseInt(parts[1]);
            assertTrue(Set.of(-32, -5, 21, 47).contains(x), sample);
            assertTrue(Set.of(-32, -5, 21, 47).contains(z), sample);
        }

        // Centre-chunk gate is the same arithmetic as landmarkConqueredStructureChunk.
        for (int chunkX = -18; chunkX <= 18; chunkX += 3) {
            for (int chunkZ = -18; chunkZ <= 18; chunkZ += 3) {
                assertEquals(
                        new ChunkPos(chunkX, chunkZ).equals(
                                MagicMapChartingRules.landmarkConqueredStructureChunk(chunkX << 4, chunkZ << 4)),
                        MagicMapChartingRules.isLandmarkCenterChunk(chunkX, chunkZ),
                        "chunk " + chunkX + "," + chunkZ);
            }
        }
        assertTrue(MagicMapChartingRules.isLandmarkCenterChunk(2240, 32));
        assertTrue(MagicMapChartingRules.isLandmarkCenterChunk(2193, -33));
        assertFalse(MagicMapChartingRules.isLandmarkCenterChunk(2241, 32));
    }

    private static ResourceKey<Structure> biomeStructureKey(String namespace, String path) {
        return ResourceKey.create(Registries.STRUCTURE, ResourceLocation.fromNamespaceAndPath(namespace, path));
    }

    @Test
    void loadedStructureStartIsAuthoritativeForRotatingLandmarks() {
        ChunkPos hydraChunk = new ChunkPos(35840 >> 4, 512 >> 4);

        // Loaded centre chunk with a real valid landmark start: no biome query is allowed at all.
        FakeRotatingProbe loadedHydra = new FakeRotatingProbe();
        loadedHydra.loadedStarts.put(hydraChunk,
                new MagicMapCharting.LoadedTwilightLandmarkStart(structureKey("hydra_lair")));
        loadedHydra.failOnBiomeQuery = true;
        MagicMapCharting.RotatingLandmarkResolution hydraResolution =
                MagicMapCharting.resolveRotatingLandmarkKey(35840, 512, null, loadedHydra);
        assertEquals(MagicMapCharting.RotatingLandmarkStatus.RESOLVED, hydraResolution.status());
        assertEquals(structureKey("hydra_lair"), hydraResolution.structureKey());
        assertEquals(List.of(hydraChunk), loadedHydra.loadedCalls);
        assertTrue(loadedHydra.varietyCalls.isEmpty());

        // The loaded real start wins even when the unloaded biome rule would predict a different Boss.
        FakeRotatingProbe loadedKnight = new FakeRotatingProbe();
        loadedKnight.defaultBiome = "twilightforest:fire_swamp";
        loadedKnight.loadedStarts.put(hydraChunk,
                new MagicMapCharting.LoadedTwilightLandmarkStart(structureKey("knight_stronghold")));
        loadedKnight.failOnBiomeQuery = true;
        assertEquals(structureKey("knight_stronghold"),
                MagicMapCharting.resolveRotatingLandmarkKey(35840, 512, null, loadedKnight).structureKey());

        // Loaded chunk without any valid TF landmark start: NONE is authoritative, despite a Boss biome stub.
        FakeRotatingProbe loadedNone = new FakeRotatingProbe();
        loadedNone.defaultBiome = "twilightforest:fire_swamp";
        loadedNone.loadedStarts.put(hydraChunk, new MagicMapCharting.LoadedTwilightLandmarkStart(null));
        loadedNone.failOnBiomeQuery = true;
        MagicMapCharting.RotatingLandmarkResolution noneResolution =
                MagicMapCharting.resolveRotatingLandmarkKey(35840, 512, null, loadedNone);
        assertEquals(MagicMapCharting.RotatingLandmarkStatus.NONE, noneResolution.status());
        assertNull(noneResolution.structureKey());
        assertTrue(loadedNone.varietyCalls.isEmpty());

        // Unloaded chunk but not a landmark-centre chunk: never predicted.
        FakeRotatingProbe nonCenter = new FakeRotatingProbe();
        nonCenter.defaultBiome = "twilightforest:fire_swamp";
        assertFalse(MagicMapChartingRules.isLandmarkCenterChunk(2241, 32));
        assertEquals(MagicMapCharting.RotatingLandmarkStatus.NONE,
                MagicMapCharting.resolveRotatingLandmarkKey(35856, 512, null, nonCenter).status());
        assertTrue(nonCenter.loadedCalls.isEmpty());
        assertTrue(nonCenter.quartQueries.isEmpty());
        assertTrue(nonCenter.varietyCalls.isEmpty());

        // A loaded real start is still suppressed inside a no-structure zone, before touching the chunk.
        BandLayout layout = sevenLaneLayout();
        IntPredicate walls = wallColumns(layout);
        MagicMapCharting.LandmarkZones zones = new MagicMapCharting.LandmarkZones(BAND, walls);
        FakeRotatingProbe blocked = new FakeRotatingProbe();
        blocked.loadedStarts.put(new ChunkPos(35856 >> 4, 48 >> 4),
                new MagicMapCharting.LoadedTwilightLandmarkStart(structureKey("hydra_lair")));
        blocked.failOnBiomeQuery = true;
        MagicMapCharting.RotatingLandmarkResolution blockedResolution =
                MagicMapCharting.resolveRotatingLandmarkKey(35856, 48, zones, blocked);
        assertEquals(MagicMapCharting.RotatingLandmarkStatus.NONE, blockedResolution.status());
        assertNull(blockedResolution.structureKey());
        assertTrue(blocked.loadedCalls.isEmpty());
    }

    /**
     * Deterministic inner quart-grid source: a biome boundary at quart X 8961 | 8962 and the
     * underground layer only below inner quart Y -2 (TF TerrainColumn picks the closest layer key
     * to the quart Y, so -1 still reads the surface layer and -3 switches to underground).
     */
    private static final class BoundaryBiomeSource extends BiomeSource {
        static final Holder<Biome> FIRE_SWAMP = Holder.direct(null);
        static final Holder<Biome> FOREST = Holder.direct(null);
        static final Holder<Biome> UNDERGROUND = Holder.direct(null);
        final List<String> queries = new ArrayList<>();

        @Override
        protected MapCodec<? extends BiomeSource> codec() {
            return null;
        }

        @Override
        protected Stream<Holder<Biome>> collectPossibleBiomes() {
            return Stream.of(FIRE_SWAMP, FOREST, UNDERGROUND);
        }

        @Override
        public Holder<Biome> getNoiseBiome(int x, int y, int z, Climate.Sampler sampler) {
            queries.add(x + "," + y + "," + z);
            if (y <= -3) {
                return UNDERGROUND;
            }
            return x <= 8961 ? FIRE_SWAMP : FOREST;
        }
    }

    @Nullable
    private static ResourceKey<Biome> shiftedBiomeKey(BiomeSource source, int blockX, int blockY, int blockZ) {
        Holder<Biome> holder = source.getNoiseBiome(
                QuartPos.fromBlock(blockX), QuartPos.fromBlock(blockY), QuartPos.fromBlock(blockZ), null);
        if (holder == BoundaryBiomeSource.FIRE_SWAMP) {
            return biomeKey("twilightforest:fire_swamp");
        }
        if (holder == BoundaryBiomeSource.FOREST) {
            return biomeKey("twilightforest:forest");
        }
        if (holder == BoundaryBiomeSource.UNDERGROUND) {
            return biomeKey("twilightforest:underground");
        }
        return null;
    }

    @Test
    void fixedSeedBiomeManagerZoomDivergesFromGenerationStubQuartAndAddPruneAgree() {
        int hydraX = 35840;
        int hydraZ = 512;
        BoundaryBiomeSource inner = new BoundaryBiomeSource();
        BiomeSource shifted = new YShiftedBiomeSource(inner, TwilightBand.DEFAULT_Y_OFFSET);

        // YShiftedBiomeSource subtracts quart(64) = 16: block Y 64 reads inner quart Y 0 (surface),
        // block Y 0 reads inner quart Y -16 (twilightforest:underground).
        assertEquals(biomeKey("twilightforest:fire_swamp"), shiftedBiomeKey(shifted, 35847, BOSS_SAMPLE_Y, 519));
        assertEquals(biomeKey("twilightforest:underground"), shiftedBiomeKey(shifted, 35847, 0, 519));

        // Real seeded BiomeManager 8-corner zoom at the old region-centre sample block
        // (35848, 64, 520 = quart 8962,16,130) with zoom seed 2 picks quart X 8962 -> biome A (forest).
        BiomeManager zoom = new BiomeManager(
                (qx, qy, qz) -> shifted.getNoiseBiome(qx, qy, qz, null), 2L);
        inner.queries.clear();
        Holder<Biome> zoomed = zoom.getBiome(new BlockPos(35848, BOSS_SAMPLE_Y, 520));
        assertTrue(zoomed == BoundaryBiomeSource.FOREST,
                "the 8-corner zoom sample (biome A) must be forest at the old region-centre block");
        assertTrue(inner.queries.contains("8962,-1,129"),
                "BiomeManager must have selected outer quart (8962, 15, 129) -> inner (8962, -1, 129): "
                        + inner.queries);

        // Real structure generation for hydra_lair (center_in_chunk=true, sea level 64) samples the
        // exact stub block (35847, 64, 519) -> outer quart 8961/16 -> inner (8961,0,129) -> biome B
        // (fire_swamp), a different biome from the 8-corner zoom's forest.
        FakeRotatingProbe probe = new FakeRotatingProbe() {
            @Override
            @Nullable
            public ResourceKey<Biome> directQuartBiome(int blockX, int blockY, int blockZ) {
                if (failOnBiomeQuery) {
                    throw new AssertionError("loaded StructureStart must be authoritative; no biome query expected");
                }
                quartQueries.add(blockX + "," + blockY + "," + blockZ);
                return shiftedBiomeKey(shifted, blockX, blockY, blockZ);
            }
        };
        inner.queries.clear();
        MagicMapCharting.RotatingLandmarkResolution resolution =
                MagicMapCharting.resolveRotatingLandmarkKey(hydraX, hydraZ, null, probe);
        assertEquals(MagicMapCharting.RotatingLandmarkStatus.RESOLVED, resolution.status());
        ResourceKey<Structure> resolved = resolution.structureKey();
        assertEquals(structureKey("hydra_lair"), resolved, "real generation determination gives biome B's Boss");
        assertTrue(probe.quartQueries.contains("35847,64,519"),
                "hydra_lair stub must be sampled at block (35847, 64, 519): " + probe.quartQueries);
        assertTrue(inner.queries.contains("8961,0,129"),
                "stub direct quart lookup must reach inner quart (8961,0,129): " + inner.queries);
        assertFalse(inner.queries.contains("8961,-16,129"), "must never sample the pre-lift Y 0 layer");
        assertTrue(probe.varietyCalls.isEmpty());

        // Add: using the shared resolver result produces biome B's Boss icon, not biome A's variety icon.
        BandLayout layout = sevenLaneLayout();
        IntPredicate walls = wallColumns(layout);
        MagicMapCharting.LandmarkZones zones = new MagicMapCharting.LandmarkZones(BAND, walls);
        String bossIcon = iconAssetIdForStructure(resolved.location().getPath());
        String bossDecoration = bossIcon + "_" + hydraX + "_" + hydraZ;
        String biomeAIcon = "twilightforest:hedge_maze";
        String staleBiomeADecoration = biomeAIcon + "_" + hydraX + "_" + hydraZ;
        FakeRotatingLandmarkMap fresh = new FakeRotatingLandmarkMap(MAP_CENTER_X, MAP_CENTER_Z);
        MagicMapCharting.updateRotatingLandmark(
                fresh, bossIcon, bossDecoration, fresh.savedDecorations::contains, hydraX, hydraZ,
                (chunkX, chunkZ) -> Boolean.TRUE, () -> {
                });
        assertEquals(Set.of(bossDecoration), fresh.savedDecorations,
                "add must produce biome B's Boss icon, not biome A's variety icon");
        assertFalse(fresh.savedDecorations.contains(staleBiomeADecoration));

        // Prune: an old save carries the mislabeled biome-A icon plus the valid Boss icon and its
        // conquest record. The expected-icon lookup reuses the same shared resolver, so prune drops
        // only the wrong biome-A icon + its conquest entry and keeps the real Boss icon and record.
        FakeRotatingLandmarkMap oldSave = new FakeRotatingLandmarkMap(MAP_CENTER_X, MAP_CENTER_Z);
        oldSave.savedDecorations.add(staleBiomeADecoration);
        oldSave.conqueredStructures.add(conqueredAt(biomeAIcon, hydraX, hydraZ));
        MagicMapCharting.updateRotatingLandmark(
                oldSave, bossIcon, bossDecoration, oldSave.savedDecorations::contains, hydraX, hydraZ,
                (chunkX, chunkZ) -> Boolean.TRUE, () -> {
                });
        List<MagicMapChartingRules.DecorationSnapshot> snapshots = new ArrayList<>();
        for (String id : oldSave.savedDecorations) {
            MagicMapChartingRules.LandmarkDecoration decoded = MagicMapChartingRules.parseTwilightLandmarkDecoration(id);
            assertNotNull(decoded, id);
            snapshots.add(new MagicMapChartingRules.DecorationSnapshot(
                    id,
                    decoded.assetId(),
                    MagicMapChartingRules.decorationPixelByte(decoded.blockX(), MAP_CENTER_X, MAP_SCALE),
                    MagicMapChartingRules.decorationPixelByte(decoded.blockZ(), MAP_CENTER_Z, MAP_SCALE)));
        }
        MagicMapChartingRules.ExpectedLandmarkIcons expected = (blockX, blockZ) -> {
            if (blockX != hydraX || blockZ != hydraZ) {
                return MagicMapChartingRules.ExpectedLandmarkIcon.notTwilight();
            }
            MagicMapCharting.RotatingLandmarkResolution landmarkResolution =
                    MagicMapCharting.resolveRotatingLandmarkKey(blockX, blockZ, zones, probe);
            if (landmarkResolution.isUnknownUnloaded()) {
                return MagicMapChartingRules.ExpectedLandmarkIcon.unknown();
            }
            ResourceKey<Structure> key = landmarkResolution.structureKey();
            return key == null
                    ? MagicMapChartingRules.ExpectedLandmarkIcon.noIcon()
                    : MagicMapChartingRules.ExpectedLandmarkIcon.of(
                            iconAssetIdForStructure(key.location().getPath()));
        };
        MagicMapChartingRules.LandmarkPruneResult plan = MagicMapChartingRules.planBlockedLandmarkPrune(
                snapshots, oldSave.conqueredStructures, MAP_CENTER_X, MAP_CENTER_Z, MAP_SCALE, BAND, walls, expected);
        assertEquals(List.of(staleBiomeADecoration), plan.removedDecorationIds(),
                "prune must remove only the mislabeled biome-A variety icon");
        assertEquals(List.of(conqueredAt(biomeAIcon, hydraX, hydraZ)), plan.removedConqueredEntries());
        assertTrue(MagicMapChartingRules.applyBlockedLandmarkPrune(plan, oldSave.conqueredStructures, id -> {
            oldSave.savedDecorations.remove(id);
        }));
        assertEquals(Set.of(bossDecoration), oldSave.savedDecorations,
                "prune must keep the valid Boss icon");
        assertEquals(List.of(conqueredAt(bossIcon, hydraX, hydraZ)), oldSave.conqueredStructures,
                "prune must keep the valid Boss conquest record and drop only the stale biome-A entry");
    }

    @Test
    void expectedLandmarkIconMismatchRules() {
        assertFalse(MagicMapChartingRules.ExpectedLandmarkIcon.notTwilight().mismatches("twilightforest:small_hollow_hill"));
        assertFalse(MagicMapChartingRules.ExpectedLandmarkIcon.notTwilight().mismatches(null),
                "non-Twilight columns are never judged by the icon-mismatch rule");
        assertTrue(MagicMapChartingRules.ExpectedLandmarkIcon.noIcon().mismatches("twilightforest:small_hollow_hill"));
        assertTrue(MagicMapChartingRules.ExpectedLandmarkIcon.noIcon().mismatches(null));
        assertFalse(MagicMapChartingRules.ExpectedLandmarkIcon.of("twilightforest:hydra_lair")
                .mismatches("twilightforest:hydra_lair"));
        assertTrue(MagicMapChartingRules.ExpectedLandmarkIcon.of("twilightforest:hydra_lair")
                .mismatches("twilightforest:small_hollow_hill"));
        assertTrue(MagicMapChartingRules.ExpectedLandmarkIcon.of("twilightforest:hydra_lair").mismatches(null));
        MagicMapChartingRules.ExpectedLandmarkIcon unknown = MagicMapChartingRules.ExpectedLandmarkIcon.unknown();
        assertTrue(unknown.unloadedUnknown());
        assertFalse(unknown.mismatches("twilightforest:small_hollow_hill"),
                "UNKNOWN_UNLOADED must defer pruning of any persisted landmark icon");
        assertFalse(unknown.mismatches("twilightforest:yeti_lair"));
        assertFalse(unknown.mismatches(null));
    }

    private static String conqueredAt(String assetId, int blockX, int blockZ) {
        return MagicMapChartingRules.landmarkConqueredKey(
                assetId, blockX, blockZ, MAP_CENTER_X, MAP_CENTER_Z, MAP_SCALE);
    }

    private static MagicMapChartingRules.DecorationSnapshot tfDecorationAt(String assetId, int blockX, int blockZ) {
        String id = assetId + "_" + blockX + "_" + blockZ;
        return new MagicMapChartingRules.DecorationSnapshot(
                id,
                assetId,
                MagicMapChartingRules.decorationPixelByte(blockX, MAP_CENTER_X, MAP_SCALE),
                MagicMapChartingRules.decorationPixelByte(blockZ, MAP_CENTER_Z, MAP_SCALE));
    }

    @Test
    void staleVarietyIconOnHydraCentreIsPrunedWhileRestoredBossIconAndSpyglassBannerSurvive() {
        BandLayout layout = sevenLaneLayout();
        IntPredicate walls = wallColumns(layout);
        int hydraX = 35840;
        int hydraZ = 512;
        // Old save: variety hill icon persisted on the real fire_swamp Boss centre.
        MagicMapChartingRules.DecorationSnapshot staleHill =
                tfDecorationAt("twilightforest:small_hollow_hill", hydraX, hydraZ);
        // Restored icon added by the corrected surface-biome rule (hydra_lair).
        MagicMapChartingRules.DecorationSnapshot restoredHydra =
                tfDecorationAt("twilightforest:hydra_lair", hydraX, hydraZ);
        // Spyglass banner sitting at the same centre and a TF-looking banner with a wrong type.
        MagicMapChartingRules.DecorationSnapshot spyglass = new MagicMapChartingRules.DecorationSnapshot(
                "dimblend_spyglass_minecraft:village@12,-3", "minecraft:white_banner", 0, -63);
        MagicMapChartingRules.DecorationSnapshot bannerWithTwilightKey = new MagicMapChartingRules.DecorationSnapshot(
                "twilightforest:hydra_lair_35840_512", "minecraft:white_banner", 0, -63);

        List<String> conquered = new ArrayList<>(List.of(
                conqueredAt("twilightforest:small_hollow_hill", hydraX, hydraZ),
                conqueredAt("twilightforest:hydra_lair", hydraX, hydraZ)));
        MagicMapChartingRules.ExpectedLandmarkIcons expected = (blockX, blockZ) ->
                blockX == hydraX && blockZ == hydraZ
                        ? MagicMapChartingRules.ExpectedLandmarkIcon.of("twilightforest:hydra_lair")
                        : MagicMapChartingRules.ExpectedLandmarkIcon.notTwilight();

        MagicMapChartingRules.LandmarkPruneResult plan = MagicMapChartingRules.planBlockedLandmarkPrune(
                List.of(staleHill, restoredHydra, spyglass, bannerWithTwilightKey),
                conquered, MAP_CENTER_X, MAP_CENTER_Z, MAP_SCALE, BAND, walls, expected);

        assertEquals(List.of("twilightforest:small_hollow_hill_35840_512"), plan.removedDecorationIds());
        assertEquals(List.of(conqueredAt("twilightforest:small_hollow_hill", hydraX, hydraZ)),
                plan.removedConqueredEntries());
        assertTrue(plan.changed());

        List<String> removed = new ArrayList<>();
        assertTrue(MagicMapChartingRules.applyBlockedLandmarkPrune(plan, conquered, removed::add));
        assertEquals(List.of("twilightforest:small_hollow_hill_35840_512"), removed);
        assertEquals(List.of(conqueredAt("twilightforest:hydra_lair", hydraX, hydraZ)), conquered,
                "the restored Boss conquest flag must survive; only the stale variety flag is dropped");
    }

    @Test
    void prunesStaleVarietyIconsOnBossCentresAndKeepsValidIconsAndSpyglassBanners() {
        BandLayout layout = sevenLaneLayout();
        IntPredicate walls = wallColumns(layout);

        // Real region-17 landmark centres (allowed columns, |z| > 271 and inside 35088..36592).
        Map<Long, MagicMapChartingRules.ExpectedLandmarkIcon> expectations = new HashMap<>();
        expectations.put(key(35840, 512), MagicMapChartingRules.ExpectedLandmarkIcon.of("twilightforest:hydra_lair"));
        expectations.put(key(35296, 496), MagicMapChartingRules.ExpectedLandmarkIcon.of("twilightforest:dark_tower"));
        expectations.put(key(35328, -512), MagicMapChartingRules.ExpectedLandmarkIcon.of("twilightforest:labyrinth"));
        expectations.put(key(36064, 512), MagicMapChartingRules.ExpectedLandmarkIcon.of("twilightforest:aurora_palace"));
        expectations.put(key(36368, 544), MagicMapChartingRules.ExpectedLandmarkIcon.of("twilightforest:knight_stronghold"));
        expectations.put(key(35600, 544), MagicMapChartingRules.ExpectedLandmarkIcon.of("twilightforest:final_castle"));
        expectations.put(key(35824, -768), MagicMapChartingRules.ExpectedLandmarkIcon.of("twilightforest:quest_grove"));
        expectations.put(key(35088, -528), MagicMapChartingRules.ExpectedLandmarkIcon.of("twilightforest:yeti_lair"));
        expectations.put(key(35584, -512), MagicMapChartingRules.ExpectedLandmarkIcon.of("twilightforest:troll_caves"));
        // lake -> quest_island is not registered in TF 4.8.3345: no icon is expected on that centre.
        expectations.put(key(35088, -800), MagicMapChartingRules.ExpectedLandmarkIcon.noIcon());
        // Ordinary variety centres.
        expectations.put(key(35312, 816), MagicMapChartingRules.ExpectedLandmarkIcon.of("twilightforest:lich_tower"));
        expectations.put(key(36080, 784), MagicMapChartingRules.ExpectedLandmarkIcon.of("twilightforest:small_hollow_hill"));
        MagicMapChartingRules.ExpectedLandmarkIcons expected = (blockX, blockZ) -> expectations.getOrDefault(
                key(blockX, blockZ), MagicMapChartingRules.ExpectedLandmarkIcon.notTwilight());

        List<MagicMapChartingRules.DecorationSnapshot> decorations = List.of(
                tfDecorationAt("twilightforest:small_hollow_hill", 35840, 512), // hydra centre -> stale
                tfDecorationAt("twilightforest:hydra_lair", 35840, 512), // restored Boss icon -> keep
                tfDecorationAt("twilightforest:hedge_maze", 35296, 496), // dark_tower centre -> stale
                tfDecorationAt("twilightforest:naga_courtyard", 36064, 512), // aurora_palace centre -> stale
                tfDecorationAt("twilightforest:lich_tower", 35312, 816), // variety centre -> keep
                tfDecorationAt("twilightforest:final_castle", 35600, 544), // final_castle centre -> keep
                tfDecorationAt("twilightforest:yeti_lair", 35088, -528), // yeti_cave icon yeti_lair -> keep
                tfDecorationAt("twilightforest:yeti_lair", 35584, -512), // troll_cave expects troll_caves -> stale
                tfDecorationAt("twilightforest:lich_tower", 35088, -800), // lake centre expects no icon -> stale
                tfDecorationAt("twilightforest:quest_grove", 35824, -768), // quest_grove centre -> keep
                tfDecorationAt("twilightforest:labyrinth", 35328, -512), // labyrinth centre -> keep
                tfDecorationAt("twilightforest:knight_stronghold", 36368, 544), // knight_stronghold centre -> keep
                tfDecorationAt("twilightforest:small_hollow_hill", 36080, 784), // variety centre -> keep
                tfDecorationAt("twilightforest:final_castle", 12288, 1000), // non-Twilight column -> not judged, keep
                new MagicMapChartingRules.DecorationSnapshot(
                        "dimblend_spyglass_minecraft:village@12,-3", "minecraft:white_banner", 0, -63),
                new MagicMapChartingRules.DecorationSnapshot(
                        "twilightforest:hedge_maze_35840_512", "minecraft:white_banner", 0, -63),
                new MagicMapChartingRules.DecorationSnapshot(
                        "twilightforest:hydra_lair_35840_512", "twilightforest:small_hollow_hill", 0, -63),
                new MagicMapChartingRules.DecorationSnapshot("player", "minecraft:player", 0, 0));

        List<String> conquered = new ArrayList<>(List.of(
                conqueredAt("twilightforest:small_hollow_hill", 35840, 512), // stale pair
                conqueredAt("twilightforest:small_hollow_hill", 35840, 512), // duplicate, removed once
                conqueredAt("twilightforest:hydra_lair", 35840, 512), // valid pair -> keep
                conqueredAt("twilightforest:hedge_maze", 35296, 496), // stale pair
                conqueredAt("twilightforest:naga_courtyard", 36064, 512), // stale pair
                conqueredAt("twilightforest:lich_tower", 35312, 816), // valid variety pair -> keep
                conqueredAt("twilightforest:yeti_lair", 35088, -528), // valid Boss pair -> keep
                conqueredAt("twilightforest:yeti_lair", 35584, -512), // stale pair
                conqueredAt("twilightforest:lich_tower", 35088, -800), // stale pair (lake centre)
                // Orphans (no live decoration):
                conqueredAt("twilightforest:hedge_maze", 35600, 544), // final_castle centre -> stale orphan
                conqueredAt("twilightforest:final_castle", 35600, 544), // expected final_castle -> allowed orphan, keep
                conqueredAt("twilightforest:small_hollow_hill", 36080, 784), // expected small_hollow_hill -> keep
                conqueredAt("twilightforest:final_castle", 12288, 1000), // non-Twilight column -> keep
                "minecraft:frame_0_-101",
                "twilightforest:final_castle_0_"));

        MagicMapChartingRules.LandmarkPruneResult plan = MagicMapChartingRules.planBlockedLandmarkPrune(
                decorations, conquered, MAP_CENTER_X, MAP_CENTER_Z, MAP_SCALE, BAND, walls, expected);

        assertEquals(List.of(
                "twilightforest:small_hollow_hill_35840_512",
                "twilightforest:hedge_maze_35296_496",
                "twilightforest:naga_courtyard_36064_512",
                "twilightforest:yeti_lair_35584_-512",
                "twilightforest:lich_tower_35088_-800"), plan.removedDecorationIds());
        assertEquals(List.of(
                conqueredAt("twilightforest:small_hollow_hill", 35840, 512),
                conqueredAt("twilightforest:hedge_maze", 35296, 496),
                conqueredAt("twilightforest:naga_courtyard", 36064, 512),
                conqueredAt("twilightforest:yeti_lair", 35584, -512),
                conqueredAt("twilightforest:lich_tower", 35088, -800),
                conqueredAt("twilightforest:hedge_maze", 35600, 544)), plan.removedConqueredEntries());
        assertTrue(plan.changed());

        List<String> removed = new ArrayList<>();
        assertTrue(MagicMapChartingRules.applyBlockedLandmarkPrune(plan, conquered, removed::add));
        assertEquals(plan.removedDecorationIds(), removed);
        assertEquals(List.of(
                conqueredAt("twilightforest:hydra_lair", 35840, 512),
                conqueredAt("twilightforest:lich_tower", 35312, 816),
                conqueredAt("twilightforest:yeti_lair", 35088, -528),
                conqueredAt("twilightforest:final_castle", 35600, 544),
                conqueredAt("twilightforest:small_hollow_hill", 36080, 784),
                conqueredAt("twilightforest:final_castle", 12288, 1000),
                "minecraft:frame_0_-101",
                "twilightforest:final_castle_0_"), conquered);
    }

    /** Twilight Forest 4.8.3345 map icon asset id for a landmark structure path (TFMapDecorations). */
    private static String iconAssetIdForStructure(String structurePath) {
        return switch (structurePath) {
            case "yeti_cave" -> "twilightforest:yeti_lair";
            case "troll_cave" -> "twilightforest:troll_caves";
            default -> "twilightforest:" + structurePath;
        };
    }

    /**
     * Mirrors the rotating branch of {@code MagicMapCharting#addLandmarkIfAny}: UNKNOWN_UNLOADED
     * returns before touching the map, otherwise the resolved structure's map icon is added via
     * the same update path production uses.
     */
    private static MagicMapCharting.RotatingLandmarkResolution runRotatingAdd(
            FakeRotatingLandmarkMap map,
            MagicMapCharting.LandmarkZones zones,
            FakeRotatingProbe probe,
            int worldX,
            int worldZ,
            @Nullable Boolean loadedConquered) {
        MagicMapCharting.RotatingLandmarkResolution resolution =
                MagicMapCharting.resolveRotatingLandmarkKey(worldX, worldZ, zones, probe);
        if (resolution.isUnknownUnloaded()) {
            return resolution;
        }
        ResourceKey<Structure> key = resolution.structureKey();
        if (key == null) {
            return resolution;
        }
        String icon = iconAssetIdForStructure(key.location().getPath());
        String decorationName = icon + "_" + worldX + "_" + worldZ;
        MagicMapCharting.updateRotatingLandmark(
                map, icon, decorationName, map.savedDecorations::contains, worldX, worldZ,
                (chunkX, chunkZ) -> loadedConquered, () -> {});
        return resolution;
    }

    /**
     * Mirrors the rotating expected-icon prune path ({@code expectedRotatingLandmarkIcon} +
     * {@code planBlockedLandmarkPrune}) for one landmark centre: UNKNOWN_UNLOADED becomes
     * {@code ExpectedLandmarkIcon.unknown()} and therefore never prunes a persisted icon or its
     * conquest record.
     */
    private static MagicMapCharting.RotatingLandmarkResolution runRotatingPrune(
            FakeRotatingLandmarkMap map,
            MagicMapCharting.LandmarkZones zones,
            FakeRotatingProbe probe,
            int worldX,
            int worldZ,
            IntPredicate walls) {
        MagicMapCharting.RotatingLandmarkResolution resolution =
                MagicMapCharting.resolveRotatingLandmarkKey(worldX, worldZ, zones, probe);
        MagicMapChartingRules.ExpectedLandmarkIcons expected = (blockX, blockZ) -> {
            if (blockX != worldX || blockZ != worldZ) {
                return MagicMapChartingRules.ExpectedLandmarkIcon.notTwilight();
            }
            if (resolution.isUnknownUnloaded()) {
                return MagicMapChartingRules.ExpectedLandmarkIcon.unknown();
            }
            ResourceKey<Structure> key = resolution.structureKey();
            return key == null
                    ? MagicMapChartingRules.ExpectedLandmarkIcon.noIcon()
                    : MagicMapChartingRules.ExpectedLandmarkIcon.of(
                            iconAssetIdForStructure(key.location().getPath()));
        };
        List<MagicMapChartingRules.DecorationSnapshot> snapshots = new ArrayList<>();
        for (String id : map.savedDecorations) {
            MagicMapChartingRules.LandmarkDecoration decoded =
                    MagicMapChartingRules.parseTwilightLandmarkDecoration(id);
            assertNotNull(decoded, id);
            snapshots.add(new MagicMapChartingRules.DecorationSnapshot(
                    id,
                    decoded.assetId(),
                    MagicMapChartingRules.decorationPixelByte(decoded.blockX(), MAP_CENTER_X, MAP_SCALE),
                    MagicMapChartingRules.decorationPixelByte(decoded.blockZ(), MAP_CENTER_Z, MAP_SCALE)));
        }
        MagicMapChartingRules.LandmarkPruneResult plan = MagicMapChartingRules.planBlockedLandmarkPrune(
                snapshots, map.conqueredStructures, MAP_CENTER_X, MAP_CENTER_Z, MAP_SCALE, BAND, walls, expected);
        MagicMapChartingRules.applyBlockedLandmarkPrune(
                plan, map.conqueredStructures, map.savedDecorations::remove);
        return resolution;
    }

    @Test
    void wallEdgeUnloadedYetiIsUnknownLoadedNonePrunesStaleThenUnknownAgain() {
        BandLayout layout = sevenLaneLayout();
        IntPredicate walls = wallColumns(layout);
        MagicMapCharting.LandmarkZones zones = new MagicMapCharting.LandmarkZones(BAND, walls);
        int yetiX = 35088;
        int yetiZ = -528;
        ChunkPos center = new ChunkPos(yetiX >> 4, yetiZ >> 4);
        assertTrue(MagicMapChartingRules.isLandmarkCenterChunk(center.x, center.z));
        assertFalse(MagicMapChartingRules.isBlockedLandmarkOrigin(yetiX, yetiZ, BAND, walls),
                "Yeti origin itself is 1 block outside the west wall band");
        String yetiIcon = "twilightforest:yeti_lair";
        String yetiDecoration = yetiIcon + "_" + yetiX + "_" + yetiZ;
        String yetiConquest = conqueredAt(yetiIcon, yetiX, yetiZ);

        FakeRotatingProbe probe = new FakeRotatingProbe();
        probe.defaultBiome = "twilightforest:snowy_forest";

        // 1) Unloaded + near the wall band: prediction (yeti_cave) is deferred as UNKNOWN, so a
        // clean map gains no icon at all and an old save's stale icon/conquest is not pruned yet.
        FakeRotatingLandmarkMap fresh = new FakeRotatingLandmarkMap(MAP_CENTER_X, MAP_CENTER_Z);
        MagicMapCharting.RotatingLandmarkResolution freshUnloaded =
                runRotatingAdd(fresh, zones, probe, yetiX, yetiZ, null);
        assertEquals(MagicMapCharting.RotatingLandmarkStatus.UNKNOWN_UNLOADED, freshUnloaded.status());
        assertNull(freshUnloaded.structureKey());
        assertTrue(fresh.savedDecorations.isEmpty(), "UNKNOWN_UNLOADED must defer icon add");
        assertTrue(fresh.conqueredStructures.isEmpty());
        assertTrue(fresh.addFlags.isEmpty());
        runRotatingPrune(fresh, zones, probe, yetiX, yetiZ, walls);
        assertTrue(fresh.savedDecorations.isEmpty());
        assertTrue(fresh.conqueredStructures.isEmpty());

        FakeRotatingLandmarkMap oldSave = new FakeRotatingLandmarkMap(MAP_CENTER_X, MAP_CENTER_Z);
        oldSave.savedDecorations.add(yetiDecoration);
        oldSave.conqueredStructures.add(yetiConquest);
        MagicMapCharting.RotatingLandmarkResolution unloadedPrune =
                runRotatingPrune(oldSave, zones, probe, yetiX, yetiZ, walls);
        assertEquals(MagicMapCharting.RotatingLandmarkStatus.UNKNOWN_UNLOADED, unloadedPrune.status());
        assertEquals(Set.of(yetiDecoration), oldSave.savedDecorations,
                "UNKNOWN_UNLOADED must defer prediction-based pruning of the stale Yeti icon");
        assertEquals(List.of(yetiConquest), oldSave.conqueredStructures);

        // 2) Loaded with LoadedTwilightLandmarkStart(null): real no-start is authoritative NONE.
        // Add places nothing, prune removes the old save's stale yeti_lair icon and conquest record.
        probe.loadedStarts.put(center, new MagicMapCharting.LoadedTwilightLandmarkStart(null));
        MagicMapCharting.RotatingLandmarkResolution loadedAdd =
                runRotatingAdd(oldSave, zones, probe, yetiX, yetiZ, null);
        assertEquals(MagicMapCharting.RotatingLandmarkStatus.NONE, loadedAdd.status());
        assertNull(loadedAdd.structureKey());
        assertEquals(Set.of(yetiDecoration), oldSave.savedDecorations,
                "add must not place yeti_lair for a loaded no-start chunk");
        MagicMapCharting.RotatingLandmarkResolution loadedPrune =
                runRotatingPrune(oldSave, zones, probe, yetiX, yetiZ, walls);
        assertEquals(MagicMapCharting.RotatingLandmarkStatus.NONE, loadedPrune.status());
        assertTrue(oldSave.savedDecorations.isEmpty(), "loaded NONE must prune stale yeti_lair icon");
        assertTrue(oldSave.conqueredStructures.isEmpty(), "loaded NONE must prune stale conquest record");

        // 3) Unloaded again: back to UNKNOWN; the now-clean map stays clean through add + prune.
        probe.loadedStarts.remove(center);
        MagicMapCharting.RotatingLandmarkResolution reUnloadedAdd =
                runRotatingAdd(oldSave, zones, probe, yetiX, yetiZ, null);
        assertEquals(MagicMapCharting.RotatingLandmarkStatus.UNKNOWN_UNLOADED, reUnloadedAdd.status());
        runRotatingPrune(oldSave, zones, probe, yetiX, yetiZ, walls);
        assertTrue(oldSave.savedDecorations.isEmpty());
        assertTrue(oldSave.conqueredStructures.isEmpty());
        assertEquals(MagicMapCharting.RotatingLandmarkStatus.UNKNOWN_UNLOADED,
                runRotatingAdd(fresh, zones, probe, yetiX, yetiZ, null).status());
        assertTrue(fresh.savedDecorations.isEmpty(), "clean map must never acquire yeti_lair at this site");
    }

    @Test
    void wallEdgeAliveBossSurvivesUnloadedLoadedUnloadedCycle() {
        BandLayout layout = sevenLaneLayout();
        IntPredicate walls = wallColumns(layout);
        MagicMapCharting.LandmarkZones zones = new MagicMapCharting.LandmarkZones(BAND, walls);
        int yetiX = 35088;
        int yetiZ = -528;
        ChunkPos center = new ChunkPos(yetiX >> 4, yetiZ >> 4);
        String yetiIcon = "twilightforest:yeti_lair";
        String yetiDecoration = yetiIcon + "_" + yetiX + "_" + yetiZ;
        String yetiConquest = conqueredAt(yetiIcon, yetiX, yetiZ);

        FakeRotatingProbe probe = new FakeRotatingProbe();
        probe.defaultBiome = "twilightforest:snowy_forest";
        FakeRotatingLandmarkMap map = new FakeRotatingLandmarkMap(MAP_CENTER_X, MAP_CENTER_Z);

        // Unloaded wall-edge site: UNKNOWN, deferred (no icon add, no prune).
        MagicMapCharting.RotatingLandmarkResolution unloaded =
                runRotatingAdd(map, zones, probe, yetiX, yetiZ, null);
        assertEquals(MagicMapCharting.RotatingLandmarkStatus.UNKNOWN_UNLOADED, unloaded.status());
        assertTrue(map.savedDecorations.isEmpty());
        assertTrue(map.addFlags.isEmpty());

        // Loaded with a real alive Boss start: RESOLVED(yeti_cave), add icon + sync conquest.
        probe.loadedStarts.put(center,
                new MagicMapCharting.LoadedTwilightLandmarkStart(structureKey("yeti_cave")));
        MagicMapCharting.RotatingLandmarkResolution loaded =
                runRotatingAdd(map, zones, probe, yetiX, yetiZ, Boolean.TRUE);
        assertEquals(MagicMapCharting.RotatingLandmarkStatus.RESOLVED, loaded.status());
        assertEquals(structureKey("yeti_cave"), loaded.structureKey());
        assertEquals(Set.of(yetiDecoration), map.savedDecorations);
        assertEquals(List.of(yetiConquest), map.conqueredStructures);
        assertEquals(List.of(Boolean.TRUE), map.addFlags);
        runRotatingPrune(map, zones, probe, yetiX, yetiZ, walls);
        assertEquals(Set.of(yetiDecoration), map.savedDecorations);
        assertEquals(List.of(yetiConquest), map.conqueredStructures);

        // Unloaded again: UNKNOWN defers both add and prune, so the Boss icon + conquest record stay.
        probe.loadedStarts.remove(center);
        int addFlagsBefore = map.addFlags.size();
        MagicMapCharting.RotatingLandmarkResolution reUnloaded =
                runRotatingAdd(map, zones, probe, yetiX, yetiZ, null);
        assertEquals(MagicMapCharting.RotatingLandmarkStatus.UNKNOWN_UNLOADED, reUnloaded.status());
        assertEquals(addFlagsBefore, map.addFlags.size(), "UNKNOWN_UNLOADED add must not touch the icon");
        MagicMapCharting.RotatingLandmarkResolution reUnloadedPrune =
                runRotatingPrune(map, zones, probe, yetiX, yetiZ, walls);
        assertEquals(MagicMapCharting.RotatingLandmarkStatus.UNKNOWN_UNLOADED, reUnloadedPrune.status());
        assertEquals(Set.of(yetiDecoration), map.savedDecorations,
                "UNKNOWN_UNLOADED prune must keep a real alive wall-edge Boss icon");
        assertEquals(List.of(yetiConquest), map.conqueredStructures,
                "UNKNOWN_UNLOADED prune must keep the Boss conquest record");
    }

    @Test
    void farValidHydraBossResolvedAcrossLoadUnloadAndStaleVarietyIsCleaned() {
        BandLayout layout = sevenLaneLayout();
        IntPredicate walls = wallColumns(layout);
        MagicMapCharting.LandmarkZones zones = new MagicMapCharting.LandmarkZones(BAND, walls);
        int hydraX = 35840;
        int hydraZ = 512;
        ChunkPos center = new ChunkPos(hydraX >> 4, hydraZ >> 4);
        String hydraIcon = "twilightforest:hydra_lair";
        String hydraDecoration = hydraIcon + "_" + hydraX + "_" + hydraZ;
        String hydraConquest = conqueredAt(hydraIcon, hydraX, hydraZ);
        String staleHillIcon = "twilightforest:small_hollow_hill";
        String staleHillDecoration = staleHillIcon + "_" + hydraX + "_" + hydraZ;
        String staleHillConquest = conqueredAt(staleHillIcon, hydraX, hydraZ);

        FakeRotatingProbe probe = new FakeRotatingProbe();
        probe.defaultBiome = "twilightforest:fire_swamp";
        FakeRotatingLandmarkMap map = new FakeRotatingLandmarkMap(MAP_CENTER_X, MAP_CENTER_Z);
        map.savedDecorations.add(staleHillDecoration);
        map.conqueredStructures.add(staleHillConquest);

        // Unloaded far site (241 blocks from the rail band edge vs Hydra bound 64):
        // RESOLVED(hydra_lair), add Boss icon, prune stale variety icon + its conquest entry.
        MagicMapCharting.RotatingLandmarkResolution unloaded =
                runRotatingAdd(map, zones, probe, hydraX, hydraZ, null);
        assertEquals(MagicMapCharting.RotatingLandmarkStatus.RESOLVED, unloaded.status());
        assertEquals(structureKey("hydra_lair"), unloaded.structureKey());
        assertTrue(map.savedDecorations.contains(hydraDecoration));
        MagicMapCharting.RotatingLandmarkResolution unloadedPrune =
                runRotatingPrune(map, zones, probe, hydraX, hydraZ, walls);
        assertEquals(MagicMapCharting.RotatingLandmarkStatus.RESOLVED, unloadedPrune.status());
        assertEquals(Set.of(hydraDecoration), map.savedDecorations);
        assertTrue(map.conqueredStructures.isEmpty(),
                "stale variety conquest must be pruned; unloaded add did not yet sync Hydra conquest");

        // Loaded: still RESOLVED(hydra_lair), conquest syncs from the loaded start.
        probe.loadedStarts.put(center,
                new MagicMapCharting.LoadedTwilightLandmarkStart(structureKey("hydra_lair")));
        MagicMapCharting.RotatingLandmarkResolution loaded =
                runRotatingAdd(map, zones, probe, hydraX, hydraZ, Boolean.TRUE);
        assertEquals(MagicMapCharting.RotatingLandmarkStatus.RESOLVED, loaded.status());
        assertEquals(structureKey("hydra_lair"), loaded.structureKey());
        assertEquals(List.of(hydraConquest), map.conqueredStructures);
        runRotatingPrune(map, zones, probe, hydraX, hydraZ, walls);
        assertEquals(Set.of(hydraDecoration), map.savedDecorations);
        assertEquals(List.of(hydraConquest), map.conqueredStructures);

        // Unloaded again: still RESOLVED(hydra_lair), keeps icon and conquest record.
        probe.loadedStarts.remove(center);
        MagicMapCharting.RotatingLandmarkResolution reUnloaded =
                runRotatingAdd(map, zones, probe, hydraX, hydraZ, null);
        assertEquals(MagicMapCharting.RotatingLandmarkStatus.RESOLVED, reUnloaded.status());
        assertEquals(structureKey("hydra_lair"), reUnloaded.structureKey());
        MagicMapCharting.RotatingLandmarkResolution reUnloadedPrune =
                runRotatingPrune(map, zones, probe, hydraX, hydraZ, walls);
        assertEquals(MagicMapCharting.RotatingLandmarkStatus.RESOLVED, reUnloadedPrune.status());
        assertEquals(Set.of(hydraDecoration), map.savedDecorations);
        assertEquals(List.of(hydraConquest), map.conqueredStructures);
    }

    @Test
    void railCorridorEdgeUsesUnloadedUncertaintyGuardAndLoadedStartRemainsAuthoritative() {
        BandLayout layout = sevenLaneLayout();
        IntPredicate walls = wallColumns(layout);
        MagicMapCharting.LandmarkZones zones = new MagicMapCharting.LandmarkZones(BAND, walls);
        // Real landmark-centre chunk one block outside the rail Z corridor (|z| <= 271).
        int edgeX = 35328;
        int edgeZ = 272;
        ChunkPos center = new ChunkPos(edgeX >> 4, edgeZ >> 4);
        assertTrue(MagicMapChartingRules.isLandmarkCenterChunk(center.x, center.z));
        assertFalse(MagicMapChartingRules.isBlockedLandmarkOrigin(edgeX, edgeZ, BAND, walls));
        String hydraIcon = "twilightforest:hydra_lair";
        String hydraDecoration = hydraIcon + "_" + edgeX + "_" + edgeZ;
        String hydraConquest = conqueredAt(hydraIcon, edgeX, edgeZ);
        String staleHillIcon = "twilightforest:small_hollow_hill";
        String staleHillDecoration = staleHillIcon + "_" + edgeX + "_" + edgeZ;

        FakeRotatingProbe probe = new FakeRotatingProbe();
        probe.defaultBiome = "twilightforest:fire_swamp";

        // Unloaded at the Z edge: Hydra's AABB (bounds 64) is 241 blocks from the west wall but
        // only 1 block from the corridor, so the corridor guard alone makes it UNKNOWN.
        FakeRotatingLandmarkMap map = new FakeRotatingLandmarkMap(MAP_CENTER_X, MAP_CENTER_Z);
        map.savedDecorations.add(staleHillDecoration);
        map.conqueredStructures.add(conqueredAt(staleHillIcon, edgeX, edgeZ));
        MagicMapCharting.RotatingLandmarkResolution unloaded =
                runRotatingAdd(map, zones, probe, edgeX, edgeZ, null);
        assertEquals(MagicMapCharting.RotatingLandmarkStatus.UNKNOWN_UNLOADED, unloaded.status());
        assertFalse(map.savedDecorations.contains(hydraDecoration),
                "UNKNOWN_UNLOADED at the Z corridor edge must defer icon add");
        MagicMapCharting.RotatingLandmarkResolution unloadedPrune =
                runRotatingPrune(map, zones, probe, edgeX, edgeZ, walls);
        assertEquals(MagicMapCharting.RotatingLandmarkStatus.UNKNOWN_UNLOADED, unloadedPrune.status());
        assertEquals(Set.of(staleHillDecoration), map.savedDecorations,
                "UNKNOWN_UNLOADED at the Z edge must defer pruning too");

        // Removing the zone gate resolves the very same unloaded site: corridor guard is the cause.
        MagicMapCharting.RotatingLandmarkResolution noZones =
                MagicMapCharting.resolveRotatingLandmarkKey(edgeX, edgeZ, null, probe);
        assertEquals(MagicMapCharting.RotatingLandmarkStatus.RESOLVED, noZones.status());
        assertEquals(structureKey("hydra_lair"), noZones.structureKey());

        // Loaded no-start is authoritative NONE even inside the uncertainty band: prune stale icon.
        probe.loadedStarts.put(center, new MagicMapCharting.LoadedTwilightLandmarkStart(null));
        MagicMapCharting.RotatingLandmarkResolution loadedNone =
                runRotatingAdd(map, zones, probe, edgeX, edgeZ, null);
        assertEquals(MagicMapCharting.RotatingLandmarkStatus.NONE, loadedNone.status());
        assertFalse(map.savedDecorations.contains(hydraDecoration));
        runRotatingPrune(map, zones, probe, edgeX, edgeZ, walls);
        assertTrue(map.savedDecorations.isEmpty());
        assertTrue(map.conqueredStructures.isEmpty());

        // Loaded alive Hydra start resolves directly at the same edge site.
        probe.loadedStarts.put(center,
                new MagicMapCharting.LoadedTwilightLandmarkStart(structureKey("hydra_lair")));
        MagicMapCharting.RotatingLandmarkResolution loadedHydra =
                runRotatingAdd(map, zones, probe, edgeX, edgeZ, Boolean.TRUE);
        assertEquals(MagicMapCharting.RotatingLandmarkStatus.RESOLVED, loadedHydra.status());
        assertEquals(structureKey("hydra_lair"), loadedHydra.structureKey());
        assertEquals(Set.of(hydraDecoration), map.savedDecorations);
        assertEquals(List.of(hydraConquest), map.conqueredStructures);

        // Exact inclusive bounds of the uncertainty band mirror dropBlockedStarts:
        // |z| = 271 + halfWidth is uncertain, one block further is resolved; same for wall bands.
        assertEquals(64, MagicMapChartingRules.rotatingLandmarkConservativeHalfWidth(structureKey("hydra_lair")));
        assertEquals(64, MagicMapChartingRules.rotatingLandmarkConservativeHalfWidth(structureKey("yeti_cave")));
        assertEquals(512, MagicMapChartingRules.rotatingLandmarkConservativeHalfWidth(null));
        assertEquals(512, MagicMapChartingRules.rotatingLandmarkConservativeHalfWidth(structureKey("quest_island")));
        int hydraHalfWidth = 64;
        assertTrue(MagicMapChartingRules.withinNoStructureUncertaintyBand(
                35840, 271 + hydraHalfWidth, BAND, walls, hydraHalfWidth));
        assertFalse(MagicMapChartingRules.withinNoStructureUncertaintyBand(
                35840, 271 + hydraHalfWidth + 1, BAND, walls, hydraHalfWidth));
        assertTrue(MagicMapChartingRules.withinNoStructureUncertaintyBand(
                35840, -(271 + hydraHalfWidth), BAND, walls, hydraHalfWidth));
        assertFalse(MagicMapChartingRules.withinNoStructureUncertaintyBand(
                35840, -(271 + hydraHalfWidth + 1), BAND, walls, hydraHalfWidth));
        int westWallBandMaxX = REGION17_WEST_WALL_X + 271;
        assertTrue(MagicMapChartingRules.withinNoStructureUncertaintyBand(
                westWallBandMaxX + hydraHalfWidth, 1000, BAND, walls, hydraHalfWidth));
        assertFalse(MagicMapChartingRules.withinNoStructureUncertaintyBand(
                westWallBandMaxX + hydraHalfWidth + 1, 1000, BAND, walls, hydraHalfWidth));
        assertFalse(MagicMapChartingRules.withinNoStructureUncertaintyBand(12288, 1000, BAND, walls, hydraHalfWidth),
                "a same-lane non-wall boundary is not a no-structure zone");
        assertTrue(MagicMapChartingRules.withinNoStructureUncertaintyBand(
                35840, 271 + 512, BAND, walls, 512));
        assertFalse(MagicMapChartingRules.withinNoStructureUncertaintyBand(
                35840, 271 + 512 + 1, BAND, walls, 512));
    }

    @Test
    void tickOnStaleBossCentreAddsBossIconThenPruneLeavesSingleBossIcon() {
        BandLayout layout = sevenLaneLayout();
        IntPredicate walls = wallColumns(layout);
        MagicMapCharting.LandmarkZones zones = new MagicMapCharting.LandmarkZones(BAND, walls);
        int hydraX = 35840;
        int hydraZ = 512;
        String staleHillId = "twilightforest:small_hollow_hill_" + hydraX + "_" + hydraZ;

        // Old save: variety hill charted on the real fire_swamp Boss centre (Y=0 sample bug).
        FakeRotatingLandmarkMap map = new FakeRotatingLandmarkMap(MAP_CENTER_X, MAP_CENTER_Z);
        map.savedDecorations.add(staleHillId);
        map.conqueredStructures.add(conqueredAt("twilightforest:small_hollow_hill", hydraX, hydraZ));
        AtomicInteger syncs = new AtomicInteger();

        // 1) addLandmarkIfAny: the landmark comes from the shared resolver's exact stub rule.
        ResourceKey<Structure> hydraKey = structureKey("hydra_lair");
        MagicMapChartingRules.RotatingStubSpec hydraSpec = MagicMapChartingRules.rotatingStubSpec(hydraKey);
        int hydraStubX = MagicMapChartingRules.rotatingStubBlockCoordinate(hydraX >> 4, hydraSpec);
        int hydraStubZ = MagicMapChartingRules.rotatingStubBlockCoordinate(hydraZ >> 4, hydraSpec);
        FakeRotatingProbe probe = new FakeRotatingProbe();
        probe.biomeAtStub.put(hydraStubX + "," + BOSS_SAMPLE_Y + "," + hydraStubZ, "twilightforest:fire_swamp");
        MagicMapCharting.RotatingLandmarkResolution hydraResolution =
                MagicMapCharting.resolveRotatingLandmarkKey(hydraX, hydraZ, zones, probe);
        assertEquals(MagicMapCharting.RotatingLandmarkStatus.RESOLVED, hydraResolution.status());
        ResourceKey<Structure> picked = hydraResolution.structureKey();
        assertEquals(hydraKey, picked);
        String bossIcon = iconAssetIdForStructure(picked.location().getPath());
        String bossDecoration = bossIcon + "_" + hydraX + "_" + hydraZ;
        List<ChunkPos> conquestLookups = new ArrayList<>();
        MagicMapCharting.updateRotatingLandmark(
                map, bossIcon, bossDecoration, map.savedDecorations::contains, hydraX, hydraZ,
                (chunkX, chunkZ) -> {
                    conquestLookups.add(new ChunkPos(chunkX, chunkZ));
                    return Boolean.TRUE;
                }, syncs::incrementAndGet);
        assertEquals(List.of(MagicMapChartingRules.landmarkConqueredStructureChunk(hydraX, hydraZ)),
                conquestLookups);
        // Mid-tick the old save briefly carries both the stale variety icon and the restored Boss icon.
        assertEquals(Set.of(staleHillId, bossDecoration), map.savedDecorations);
        assertEquals(List.of(
                conqueredAt("twilightforest:small_hollow_hill", hydraX, hydraZ),
                conqueredAt(bossIcon, hydraX, hydraZ)), map.conqueredStructures);

        // 2) pruneBlockedLandmarks: same tick, the expected-icon lookup reuses the very same
        // shared resolver as add (as production expectedRotatingLandmarkIcon does).
        List<MagicMapChartingRules.DecorationSnapshot> snapshots = new ArrayList<>();
        for (String id : map.savedDecorations) {
            MagicMapChartingRules.LandmarkDecoration decoded = MagicMapChartingRules.parseTwilightLandmarkDecoration(id);
            assertNotNull(decoded, id);
            snapshots.add(new MagicMapChartingRules.DecorationSnapshot(
                    id,
                    decoded.assetId(),
                    MagicMapChartingRules.decorationPixelByte(decoded.blockX(), MAP_CENTER_X, MAP_SCALE),
                    MagicMapChartingRules.decorationPixelByte(decoded.blockZ(), MAP_CENTER_Z, MAP_SCALE)));
        }
        MagicMapChartingRules.ExpectedLandmarkIcons expected = (blockX, blockZ) -> {
            if (blockX != hydraX || blockZ != hydraZ) {
                return MagicMapChartingRules.ExpectedLandmarkIcon.notTwilight();
            }
            MagicMapCharting.RotatingLandmarkResolution resolution =
                    MagicMapCharting.resolveRotatingLandmarkKey(blockX, blockZ, zones, probe);
            if (resolution.isUnknownUnloaded()) {
                return MagicMapChartingRules.ExpectedLandmarkIcon.unknown();
            }
            ResourceKey<Structure> resolved = resolution.structureKey();
            return resolved == null
                    ? MagicMapChartingRules.ExpectedLandmarkIcon.noIcon()
                    : MagicMapChartingRules.ExpectedLandmarkIcon.of(
                            iconAssetIdForStructure(resolved.location().getPath()));
        };
        MagicMapChartingRules.LandmarkPruneResult plan = MagicMapChartingRules.planBlockedLandmarkPrune(
                snapshots, map.conqueredStructures, MAP_CENTER_X, MAP_CENTER_Z, MAP_SCALE, BAND, walls, expected);
        assertEquals(List.of(staleHillId), plan.removedDecorationIds());
        assertEquals(List.of(conqueredAt("twilightforest:small_hollow_hill", hydraX, hydraZ)),
                plan.removedConqueredEntries());
        List<String> removed = new ArrayList<>();
        assertTrue(MagicMapChartingRules.applyBlockedLandmarkPrune(plan, map.conqueredStructures, id -> {
            removed.add(id);
            map.savedDecorations.remove(id);
        }));
        assertEquals(List.of(staleHillId), removed);
        assertEquals(Set.of(bossDecoration), map.savedDecorations,
                "exactly one Boss icon must remain, with no overlapping stale variety icon");
        assertEquals(List.of(conqueredAt(bossIcon, hydraX, hydraZ)), map.conqueredStructures);
    }

    @Test
    void orphanConqueredEntryAtNoIconCentreIsPrunedWhileUntouchedColumnsKeepOrphans() {
        BandLayout layout = sevenLaneLayout();
        IntPredicate walls = wallColumns(layout);
        int lakeX = 35088;
        int lakeZ = 512; // on-map (offset -512, byte -63) so the orphan key round-trips
        // A lake-sampled column maps to twilightforest:quest_island, which has no registered
        // structure in TF 4.8.3345: the planned rule expects no icon on that centre at all.
        MagicMapChartingRules.ExpectedLandmarkIcons expected = (blockX, blockZ) ->
                blockX == lakeX && blockZ == lakeZ
                        ? MagicMapChartingRules.ExpectedLandmarkIcon.noIcon()
                        : MagicMapChartingRules.ExpectedLandmarkIcon.notTwilight();
        List<String> conquered = new ArrayList<>(List.of(
                conqueredAt("twilightforest:lich_tower", lakeX, lakeZ), // stale orphan at the lake centre
                conqueredAt("twilightforest:final_castle", 35312, 816))); // column not judged -> keep

        MagicMapChartingRules.LandmarkPruneResult plan = MagicMapChartingRules.planBlockedLandmarkPrune(
                List.of(), conquered, MAP_CENTER_X, MAP_CENTER_Z, MAP_SCALE, BAND, walls, expected);

        assertTrue(plan.removedDecorationIds().isEmpty());
        assertEquals(List.of(conqueredAt("twilightforest:lich_tower", lakeX, lakeZ)),
                plan.removedConqueredEntries());
        assertTrue(plan.changed());
        List<String> removed = new ArrayList<>();
        assertTrue(MagicMapChartingRules.applyBlockedLandmarkPrune(plan, conquered, removed::add));
        assertTrue(removed.isEmpty());
        assertEquals(List.of(conqueredAt("twilightforest:final_castle", 35312, 816)), conquered);
    }

    @Test
    void sevenArgPrunePlanDelegatesWithNoExpectedIconCheck() {
        BandLayout layout = sevenLaneLayout();
        IntPredicate walls = wallColumns(layout);
        List<MagicMapChartingRules.DecorationSnapshot> decorations = List.of(
                // Would mismatch under a surface-biome lookup (hydra centre), but the 7-arg plan
                // only enforces the blocked-zone rule.
                tfDecorationAt("twilightforest:small_hollow_hill", 35840, 512),
                tfDecoration("twilightforest:hedge_maze_34816_1000", -127, -2)); // west wall -> blocked
        List<String> conquered = new ArrayList<>(List.of(
                conqueredAt("twilightforest:small_hollow_hill", 35840, 512),
                conqueredAt("twilightforest:hedge_maze", 34816, 1000)));

        MagicMapChartingRules.LandmarkPruneResult implicit = MagicMapChartingRules.planBlockedLandmarkPrune(
                decorations, conquered, MAP_CENTER_X, MAP_CENTER_Z, MAP_SCALE, BAND, walls);
        MagicMapChartingRules.LandmarkPruneResult explicitNull = MagicMapChartingRules.planBlockedLandmarkPrune(
                decorations, conquered, MAP_CENTER_X, MAP_CENTER_Z, MAP_SCALE, BAND, walls, null);

        assertEquals(explicitNull.removedDecorationIds(), implicit.removedDecorationIds());
        assertEquals(explicitNull.removedConqueredEntries(), implicit.removedConqueredEntries());
        assertEquals(List.of("twilightforest:hedge_maze_34816_1000"), implicit.removedDecorationIds());
        assertEquals(List.of(conqueredAt("twilightforest:hedge_maze", 34816, 1000)),
                implicit.removedConqueredEntries());
    }

    private static long key(int blockX, int blockZ) {
        return ((long) blockX << 32) ^ (blockZ & 0xffffffffL);
    }

    @Test
    void nonBlockingBiomeManagerPreservesSeededEightCornerZoomForLandmarkAndTerrain() {
        // With biome zoom seed 42 at block (8, 0, 8), Minecraft's BiomeManager selects quart (1, 0, 1),
        // whereas naive direct quart lookup QuartPos.fromBlock(8) would read quart (2, 0, 2).
        net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome> quart11 =
                net.minecraft.core.Holder.direct(null);
        net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome> quart22 =
                net.minecraft.core.Holder.direct(null);
        java.util.List<String> queriedQuarts = new ArrayList<>();
        net.minecraft.world.level.biome.BiomeManager manager = new net.minecraft.world.level.biome.BiomeManager(
                (qx, qy, qz) -> {
                    queriedQuarts.add(qx + "," + qy + "," + qz);
                    return (qx == 1 && qy == 0 && qz == 1) ? quart11 : quart22;
                },
                42L);
        net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome> sampled =
                manager.getBiome(new net.minecraft.core.BlockPos(8, 0, 8));
        assertTrue(sampled == quart11,
                "BiomeManager with zoom seed 42 at (8,0,8) must resolve quart (1,0,1), not containing quart (2,0,2)");
        assertEquals(List.of("1,0,1"), queriedQuarts,
                "withDifferentSource queries only the single Voronoi-winning quart");
    }

    @Test
    void deferredConquestOnlyUpdateMarksMapDirtyAndSyncs() {
        String name = "twilightforest:hedge_maze_0_0";
        String key = MagicMapChartingRules.landmarkConqueredKey(
                "twilightforest:hedge_maze", 0, 0, 0, 0, MAP_SCALE);
        // Decoration already persisted with the same icon and pixel, saved as unconquered.
        Set<String> savedDecorations = new HashSet<>(Set.of(name));
        List<String> conqueredStructures = new ArrayList<>();
        List<Boolean> appliedFlags = new ArrayList<>();

        // Unloaded: existing icon and conquered state stay untouched; TF is not called at all.
        assertFalse(MagicMapChartingRules.applyRotatingLandmarkUpdate(
                null, savedDecorations.contains(name), key, conqueredStructures,
                tfAddDecoration(savedDecorations, conqueredStructures, name, key, appliedFlags)));
        assertTrue(appliedFlags.isEmpty());
        assertTrue(conqueredStructures.isEmpty());

        // Centre chunk loads and its structure start is conquered. The decoration itself did
        // not change, so vanilla addDecoration does not mark the map dirty; only TF's
        // conqueredStructures edit happened. The returned flag must demand setDirty + sync.
        assertTrue(MagicMapChartingRules.applyRotatingLandmarkUpdate(
                Boolean.TRUE, savedDecorations.contains(name), key, conqueredStructures,
                tfAddDecoration(savedDecorations, conqueredStructures, name, key, appliedFlags)));
        assertEquals(List.of(Boolean.TRUE), appliedFlags);
        assertEquals(List.of("twilightforest:hedge_maze_0_0"), conqueredStructures);
        assertEquals(Set.of(name), savedDecorations);

        // Reverse direction (conquered -> unconquered) removes the key and demands dirty/sync.
        appliedFlags.clear();
        assertTrue(MagicMapChartingRules.applyRotatingLandmarkUpdate(
                Boolean.FALSE, savedDecorations.contains(name), key, conqueredStructures,
                tfAddDecoration(savedDecorations, conqueredStructures, name, key, appliedFlags)));
        assertEquals(List.of(Boolean.FALSE), appliedFlags);
        assertTrue(conqueredStructures.isEmpty());

        // No conquest change at all: already-unconquered icon stays clean, no dirty/sync needed.
        appliedFlags.clear();
        assertFalse(MagicMapChartingRules.applyRotatingLandmarkUpdate(
                Boolean.FALSE, savedDecorations.contains(name), key, conqueredStructures,
                tfAddDecoration(savedDecorations, conqueredStructures, name, key, appliedFlags)));
        assertEquals(List.of(Boolean.FALSE), appliedFlags);
        assertTrue(conqueredStructures.isEmpty());
    }

    @Test
    void allowedOrphanKeepsSavedConquestFlagWhenIconRecreatedWhileUnloaded() {
        String name = "twilightforest:hedge_maze_0_0";
        String key = MagicMapChartingRules.landmarkConqueredKey(
                "twilightforest:hedge_maze", 0, 0, 0, 0, MAP_SCALE);
        assertEquals(name, key);
        // Allowed orphan: conqueredStructures already holds the key for this icon and location
        // (computed from map centre and scale) without a live decoration.
        Set<String> savedDecorations = new HashSet<>();
        List<String> conqueredStructures = new ArrayList<>(List.of(name));
        List<Boolean> appliedFlags = new ArrayList<>();

        // Centre chunk unloaded (cold cache): recreating the icon must NOT reset it to
        // unconquered — a plain false would make addTFDecoration remove the saved key.
        assertFalse(MagicMapChartingRules.applyRotatingLandmarkUpdate(
                null, savedDecorations.contains(name), key, conqueredStructures,
                tfAddDecoration(savedDecorations, conqueredStructures, name, key, appliedFlags)));
        assertEquals(List.of(Boolean.TRUE), appliedFlags,
                "recreated orphan icon keeps its saved conquest flag while unloaded");
        assertTrue(savedDecorations.contains(name));
        assertEquals(List.of("twilightforest:hedge_maze_0_0"), conqueredStructures);
        // The flag was already saved, so conqueredStructures did not move: vanilla
        // addDecoration's dirty marking covers the recreated icon.
        assertFalse(MagicMapChartingRules.applyRotatingLandmarkUpdate(
                null, savedDecorations.contains(name), key, conqueredStructures, tfAddDecoration(
                        savedDecorations, conqueredStructures, name, key, appliedFlags)));

        // Contrast: without a saved conquest key the same unloaded recreation is unconquered.
        Set<String> otherDecorations = new HashSet<>();
        List<String> otherConquered = new ArrayList<>();
        List<Boolean> otherFlags = new ArrayList<>();
        String otherName = "twilightforest:lich_tower_0_0";
        MagicMapChartingRules.applyRotatingLandmarkUpdate(
                null, otherDecorations.contains(otherName), otherName, otherConquered,
                tfAddDecoration(otherDecorations, otherConquered, otherName, otherName, otherFlags));
        assertEquals(List.of(Boolean.FALSE), otherFlags);
        assertTrue(otherDecorations.contains(otherName));
        assertTrue(otherConquered.isEmpty());
    }

    /**
     * Mirrors TF 4.8.3345 {@code TFMagicMapData#addTFDecoration}: the decoration is added to
     * the decoration map first; then, when present, the conquest key (icon asset id plus the
     * stored pixel bytes from {@code MagicMapItem#makeName}) is added for conquered icons and
     * removed for unconquered ones.
     */
    @Test
    void updateRotatingLandmarkMarksDirtySyncsAndPreservesOrphanThroughRealWiring() {
        FakeRotatingLandmarkMap map = new FakeRotatingLandmarkMap();
        String name = "twilightforest:hedge_maze_0_0";
        String key = "twilightforest:hedge_maze_0_0";
        map.savedDecorations.add(name);
        AtomicInteger syncs = new AtomicInteger();
        Runnable sync = syncs::incrementAndGet;

        // Cold cache (centre chunk unloaded) + existing decoration: nothing happens, map stays
        // clean, TF decoration is not touched and no decoration sync is triggered.
        MagicMapCharting.updateRotatingLandmark(
                map, "twilightforest:hedge_maze", name, map.savedDecorations::contains,
                0, 0, (chunkX, chunkZ) -> null, sync);
        assertTrue(map.addFlags.isEmpty());
        assertTrue(map.conqueredStructures.isEmpty());
        assertFalse(map.dirty);
        assertEquals(0, syncs.get());

        // Centre chunk loaded with a conquered structure start: conquest-only change (icon and
        // pixel unchanged) must mark the map dirty and trigger the decoration sync.
        List<ChunkPos> lookups = new ArrayList<>();
        MagicMapCharting.updateRotatingLandmark(
                map, "twilightforest:hedge_maze", name, map.savedDecorations::contains,
                0, 0, (chunkX, chunkZ) -> {
                    lookups.add(new ChunkPos(chunkX, chunkZ));
                    return Boolean.TRUE;
                }, sync);
        assertEquals(List.of(new ChunkPos(0, 0)), lookups);
        assertEquals(List.of(Boolean.TRUE), map.addFlags);
        assertEquals(List.of(key), map.conqueredStructures);
        assertTrue(map.dirty, "conquest-only change must mark the saved map data dirty");
        assertEquals(1, syncs.get(), "conquest-only change must trigger the decoration sync");

        // Loaded + unconquered: key removed, dirty + sync again.
        map.dirty = false;
        map.addFlags.clear();
        MagicMapCharting.updateRotatingLandmark(
                map, "twilightforest:hedge_maze", name, map.savedDecorations::contains,
                0, 0, (chunkX, chunkZ) -> Boolean.FALSE, sync);
        assertEquals(List.of(Boolean.FALSE), map.addFlags);
        assertTrue(map.conqueredStructures.isEmpty());
        assertTrue(map.dirty);
        assertEquals(2, syncs.get());

        // Allowed orphan recreated while the centre chunk is unloaded keeps its saved flag.
        FakeRotatingLandmarkMap orphan = new FakeRotatingLandmarkMap();
        orphan.conqueredStructures.add(key);
        MagicMapCharting.updateRotatingLandmark(
                orphan, "twilightforest:hedge_maze", name, orphan.savedDecorations::contains,
                0, 0, (chunkX, chunkZ) -> null, sync);
        assertTrue(orphan.savedDecorations.contains(name), "orphan icon must be recreated");
        assertEquals(List.of(Boolean.TRUE), orphan.addFlags);
        assertEquals(List.of(key), orphan.conqueredStructures,
                "allowed orphan must keep its saved conquest flag while unloaded");
        assertFalse(orphan.dirty, "unchanged flag is covered by vanilla addDecoration dirty marking");
        assertEquals(2, syncs.get());
    }

    /**
     * Plain fake of {@link MagicMapCharting.RotatingLandmarkMap} mirroring TF 4.8.3345
     * {@code TFMagicMapData#addTFDecoration} bookkeeping: save the decoration, then add the
     * conquest key for conquered icons and remove it for unconquered ones.
     */
    private static final class FakeRotatingLandmarkMap implements MagicMapCharting.RotatingLandmarkMap {
        final Set<String> savedDecorations = new HashSet<>();
        final List<String> conqueredStructures = new ArrayList<>();
        final List<Boolean> addFlags = new ArrayList<>();
        final int centerX;
        final int centerZ;
        boolean dirty;

        FakeRotatingLandmarkMap() {
            this(0, 0);
        }

        FakeRotatingLandmarkMap(int centerX, int centerZ) {
            this.centerX = centerX;
            this.centerZ = centerZ;
        }

        @Override
        public int centerX() {
            return centerX;
        }

        @Override
        public int centerZ() {
            return centerZ;
        }

        @Override
        public byte scale() {
            return MAP_SCALE;
        }

        @Override
        public List<String> conqueredStructures() {
            return conqueredStructures;
        }

        @Override
        public void addTfDecoration(String decorationName, String conquestKey, boolean conquered) {
            addFlags.add(conquered);
            savedDecorations.add(decorationName);
            if (conquered && !conqueredStructures.contains(conquestKey)) {
                conqueredStructures.add(conquestKey);
            } else if (!conquered) {
                conqueredStructures.remove(conquestKey);
            }
        }

        @Override
        public void markDirty() {
            dirty = true;
        }
    }

    private static Consumer<Boolean> tfAddDecoration(
            Set<String> savedDecorations,
            List<String> conqueredStructures,
            String decorationName,
            String conquestKey,
            List<Boolean> appliedFlags) {
        return conquered -> {
            appliedFlags.add(conquered);
            savedDecorations.add(decorationName);
            if (conquered && !conqueredStructures.contains(conquestKey)) {
                conqueredStructures.add(conquestKey);
            } else if (!conquered) {
                conqueredStructures.remove(conquestKey);
            }
        };
    }
    @Test
    void prunesStaleBlockedDecorationsAndTheirConqueredEntries() {
        BandLayout layout = sevenLaneLayout();
        IntPredicate walls = wallColumns(layout);

        // Vanilla addDecoration byte offsets on this map (centre 35840/1024, scale 4: 8 blocks per
        // byte step). Every TF landmark origin is a multiple of 16 blocks from the map centre.
        List<MagicMapChartingRules.DecorationSnapshot> decorations = List.of(
                tfDecoration("twilightforest:small_hollow_hill_35840_208", 0, -101), // corridor (z=208) -> stale
                tfDecoration("twilightforest:hedge_maze_34816_1000", -127, -2), // west wall column -> stale
                tfDecoration("twilightforest:lich_tower_36616_1000", 97, -2), // inside the east wall band -> stale
                tfDecoration("twilightforest:dark_tower_36848_1000", 126, -2), // east wall band, clip edge -> stale
                tfDecoration("twilightforest:naga_courtyard_35728_1000", -13, -2), // allowed middle -> keep
                tfDecoration("twilightforest:yeti_lair_36000_272", 20, -93), // one block outside corridor -> keep
                tfDecoration("twilightforest:troll_caves_35088_1000", -93, -2), // first allowed X -> keep
                // Non-TF decoration whose key merely looks like a blocked TF landmark -> keep.
                new MagicMapChartingRules.DecorationSnapshot(
                        "twilightforest:hedge_maze_35840_208", "minecraft:white_banner", 0, -101),
                // TF type but a key naming a different TF icon (not what TF wrote) -> keep.
                new MagicMapChartingRules.DecorationSnapshot(
                        "twilightforest:lich_tower_35840_208", "twilightforest:hedge_maze", 0, -101),
                // Spyglass banners and a frame in the corridor -> keep.
                new MagicMapChartingRules.DecorationSnapshot(
                        "dimblend_spyglass_minecraft:village@12,-3", "minecraft:white_banner", 0, -101),
                new MagicMapChartingRules.DecorationSnapshot(
                        "dimblend_spyglass_twilightforest:hedge_maze_35000_1000", "minecraft:white_banner", 0, -101),
                new MagicMapChartingRules.DecorationSnapshot("frame-12,-3", "minecraft:frame", 0, -101),
                // Malformed TF-looking keys -> keep.
                new MagicMapChartingRules.DecorationSnapshot(
                        "twilightforest:hedge_maze_35000_", "twilightforest:hedge_maze", 0, -101),
                new MagicMapChartingRules.DecorationSnapshot(
                        "twilightforest:hedge_maze_35000_1000_1", "twilightforest:hedge_maze", 0, -101));

        List<String> conquered = new ArrayList<>(List.of(
                "twilightforest:small_hollow_hill_0_-101", // paired with the stale corridor hill -> remove
                "twilightforest:hedge_maze_-127_-2", // paired with the stale west-wall maze -> remove
                "twilightforest:small_hollow_hill_0_-101", // duplicate entry, all copies removed
                "twilightforest:lich_tower_97_-2", // paired with the stale east-band tower -> remove
                "twilightforest:naga_courtyard_-13_-2", // live allowed courtyard -> keep
                "twilightforest:yeti_lair_20_-93", // live allowed lair at z=272 -> keep
                "twilightforest:final_castle_0_-101", // orphan: (35840, 208) corridor -> remove
                "twilightforest:hydra_lair_-127_-2", // orphan: (34816, 1000) west wall -> remove
                "twilightforest:troll_caves_126_-2", // orphan: (36848, 1000) east wall band -> remove
                "twilightforest:quest_grove_0_-2", // orphan: (35840, 1000) allowed middle -> keep
                "twilightforest:quest_grove_20_-93", // orphan: (36000, 272) outside corridor -> keep
                "twilightforest:quest_grove_0_-94", // orphan: (35840, 264) inside corridor -> remove
                "minecraft:frame_0_-101", // non-TF entry -> keep
                "twilightforest:final_castle_0_")); // malformed -> keep

        MagicMapChartingRules.LandmarkPruneResult plan = MagicMapChartingRules.planBlockedLandmarkPrune(
                decorations, conquered, MAP_CENTER_X, MAP_CENTER_Z, MAP_SCALE, BAND, walls);

        List<String> expectedRemovedDecorations = List.of(
                "twilightforest:small_hollow_hill_35840_208",
                "twilightforest:hedge_maze_34816_1000",
                "twilightforest:lich_tower_36616_1000",
                "twilightforest:dark_tower_36848_1000");
        List<String> expectedRemovedConquered = List.of(
                "twilightforest:small_hollow_hill_0_-101",
                "twilightforest:hedge_maze_-127_-2",
                "twilightforest:lich_tower_97_-2",
                "twilightforest:final_castle_0_-101",
                "twilightforest:hydra_lair_-127_-2",
                "twilightforest:troll_caves_126_-2",
                "twilightforest:quest_grove_0_-94");
        assertEquals(expectedRemovedDecorations, plan.removedDecorationIds());
        assertEquals(expectedRemovedConquered, plan.removedConqueredEntries());
        assertTrue(plan.changed());

        List<String> removedDecorations = new ArrayList<>();
        assertTrue(MagicMapChartingRules.applyBlockedLandmarkPrune(plan, conquered, removedDecorations::add));
        assertEquals(expectedRemovedDecorations, removedDecorations);
        assertEquals(List.of(
                "twilightforest:naga_courtyard_-13_-2",
                "twilightforest:yeti_lair_20_-93",
                "twilightforest:quest_grove_0_-2",
                "twilightforest:quest_grove_20_-93",
                "minecraft:frame_0_-101",
                "twilightforest:final_castle_0_"), conquered);
    }

    @Test
    void blockedLandmarkWithTwilightTypeIsPruned() {
        BandLayout layout = sevenLaneLayout();
        IntPredicate walls = wallColumns(layout);
        MagicMapChartingRules.DecorationSnapshot blocked = tfDecoration("twilightforest:hedge_maze_34816_1000", -127, -2);
        List<String> conquered = new ArrayList<>(List.of(
                "twilightforest:hedge_maze_-127_-2", "twilightforest:naga_courtyard_-13_-2"));

        MagicMapChartingRules.LandmarkPruneResult plan = MagicMapChartingRules.planBlockedLandmarkPrune(
                List.of(blocked), conquered, MAP_CENTER_X, MAP_CENTER_Z, MAP_SCALE, BAND, walls);

        assertEquals(List.of("twilightforest:hedge_maze_34816_1000"), plan.removedDecorationIds());
        assertEquals(List.of("twilightforest:hedge_maze_-127_-2"), plan.removedConqueredEntries());
    }

    @Test
    void nonTwilightDecorationWithTwilightLookingKeyIsNeverRemoved() {
        BandLayout layout = sevenLaneLayout();
        IntPredicate walls = wallColumns(layout);
        // Every key matches a blocked TF landmark format (corridor z=208 / west wall x=34816 /
        // east wall band x=36848), but only the real MapDecorationType assetId proves it is a TF
        // landmark icon.
        List<MagicMapChartingRules.DecorationSnapshot> decorations = List.of(
                new MagicMapChartingRules.DecorationSnapshot(
                        "twilightforest:small_hollow_hill_35840_208", "minecraft:white_banner", 0, -101),
                new MagicMapChartingRules.DecorationSnapshot(
                        "twilightforest:hedge_maze_34816_1000", "minecraft:player", -127, -2),
                new MagicMapChartingRules.DecorationSnapshot(
                        "twilightforest:lich_tower_36848_1000", "othermod:lich_tower", 126, -2),
                new MagicMapChartingRules.DecorationSnapshot(
                        "twilightforest:dark_tower_35840_208", "twilightforest:small_hollow_hill", 0, -101));

        MagicMapChartingRules.LandmarkPruneResult plan = MagicMapChartingRules.planBlockedLandmarkPrune(
                decorations, List.of(), MAP_CENTER_X, MAP_CENTER_Z, MAP_SCALE, BAND, walls);

        assertFalse(plan.changed());
        assertTrue(plan.removedDecorationIds().isEmpty());
        assertTrue(plan.removedConqueredEntries().isEmpty());
    }

    @Test
    void spyglassBannerInBlockedZoneIsNeverRemoved() {
        BandLayout layout = sevenLaneLayout();
        IntPredicate walls = wallColumns(layout);
        List<MagicMapChartingRules.DecorationSnapshot> decorations = List.of(
                new MagicMapChartingRules.DecorationSnapshot(
                        "dimblend_spyglass_minecraft:village@0,-101", "minecraft:white_banner", 0, -101),
                new MagicMapChartingRules.DecorationSnapshot(
                        "dimblend_spyglass_twilightforest:hedge_maze_35000_1000", "minecraft:white_banner", 0, -101),
                new MagicMapChartingRules.DecorationSnapshot(
                        "dimblend_spyglass_twilightforest:lich_tower_35000_1000", "minecraft:white_banner", -127, -2));

        MagicMapChartingRules.LandmarkPruneResult plan = MagicMapChartingRules.planBlockedLandmarkPrune(
                decorations, List.of(), MAP_CENTER_X, MAP_CENTER_Z, MAP_SCALE, BAND, walls);

        assertFalse(plan.changed());
        assertTrue(plan.removedDecorationIds().isEmpty());
    }

    @Test
    void orphanedBlockedConqueredStructuresArePrunedWithMapGeometry() {
        BandLayout layout = sevenLaneLayout();
        IntPredicate walls = wallColumns(layout);
        // No decorations at all: only byte pixel offsets plus the map centre and scale remain.
        List<String> conquered = new ArrayList<>(List.of(
                "twilightforest:final_castle_0_-101", // -> (35840, 208), corridor -> remove
                "twilightforest:hydra_lair_-127_-2", // -> (34816, 1000), west wall -> remove
                "twilightforest:quest_grove_0_-2", // -> (35840, 1000), allowed middle -> keep
                "twilightforest:quest_grove_20_-93", // -> (36000, 272), outside corridor -> keep
                "twilightforest:quest_grove_20_-94", // -> (36000, 264), corridor -> remove
                "minecraft:frame_0_-101", // not a TF landmark key -> keep
                "twilightforest:final_castle_0_")); // malformed -> keep

        MagicMapChartingRules.LandmarkPruneResult plan = MagicMapChartingRules.planBlockedLandmarkPrune(
                List.of(), conquered, MAP_CENTER_X, MAP_CENTER_Z, MAP_SCALE, BAND, walls);

        assertTrue(plan.removedDecorationIds().isEmpty());
        assertEquals(List.of(
                "twilightforest:final_castle_0_-101",
                "twilightforest:hydra_lair_-127_-2",
                "twilightforest:quest_grove_20_-94"), plan.removedConqueredEntries());

        List<String> removedDecorations = new ArrayList<>();
        assertTrue(MagicMapChartingRules.applyBlockedLandmarkPrune(plan, conquered, removedDecorations::add));
        assertTrue(removedDecorations.isEmpty());
        assertEquals(List.of(
                "twilightforest:quest_grove_0_-2",
                "twilightforest:quest_grove_20_-93",
                "minecraft:frame_0_-101",
                "twilightforest:final_castle_0_"), conquered);
    }

    @Test
    void staleDecorationWithoutConqueredEntryIsStillPruned() {
        BandLayout layout = sevenLaneLayout();
        IntPredicate walls = wallColumns(layout);
        MagicMapChartingRules.DecorationSnapshot stale = tfDecoration("twilightforest:hedge_maze_34816_1000", -127, -2);
        List<String> conquered = new ArrayList<>(List.of("twilightforest:final_castle_0_0"));

        MagicMapChartingRules.LandmarkPruneResult plan = MagicMapChartingRules.planBlockedLandmarkPrune(
                List.of(stale), conquered, MAP_CENTER_X, MAP_CENTER_Z, MAP_SCALE, BAND, walls);

        assertEquals(List.of("twilightforest:hedge_maze_34816_1000"), plan.removedDecorationIds());
        assertTrue(plan.removedConqueredEntries().isEmpty());
        assertTrue(plan.changed());

        List<String> removedDecorations = new ArrayList<>();
        assertTrue(MagicMapChartingRules.applyBlockedLandmarkPrune(plan, conquered, removedDecorations::add));
        assertEquals(List.of("twilightforest:hedge_maze_34816_1000"), removedDecorations);
        assertEquals(List.of("twilightforest:final_castle_0_0"), conquered);
    }

    @Test
    void planWithoutStaleLandmarksDoesNotMarkChanged() {
        BandLayout layout = sevenLaneLayout();
        IntPredicate walls = wallColumns(layout);
        List<MagicMapChartingRules.DecorationSnapshot> decorations = List.of(
                tfDecoration("twilightforest:naga_courtyard_35728_1000", -13, -2),
                tfDecoration("twilightforest:yeti_lair_36000_272", 20, -93),
                new MagicMapChartingRules.DecorationSnapshot(
                        "dimblend_spyglass_minecraft:village@12,-3", "minecraft:white_banner", 12, -3),
                new MagicMapChartingRules.DecorationSnapshot("player", "minecraft:player", 0, 0));
        List<String> conquered = new ArrayList<>(List.of(
                "twilightforest:naga_courtyard_-13_-2",
                "twilightforest:quest_grove_0_-2"));

        MagicMapChartingRules.LandmarkPruneResult plan = MagicMapChartingRules.planBlockedLandmarkPrune(
                decorations, conquered, MAP_CENTER_X, MAP_CENTER_Z, MAP_SCALE, BAND, walls);

        assertFalse(plan.changed());
        assertTrue(plan.removedDecorationIds().isEmpty());
        assertTrue(plan.removedConqueredEntries().isEmpty());

        List<String> removedDecorations = new ArrayList<>();
        assertFalse(MagicMapChartingRules.applyBlockedLandmarkPrune(plan, conquered, removedDecorations::add));
        assertTrue(removedDecorations.isEmpty());
        assertEquals(List.of(
                "twilightforest:naga_courtyard_-13_-2",
                "twilightforest:quest_grove_0_-2"), conquered);
    }

    private static MagicMapChartingRules.DecorationSnapshot tfDecoration(String id, int pixelX, int pixelZ) {
        MagicMapChartingRules.LandmarkDecoration decoded = MagicMapChartingRules.parseTwilightLandmarkDecoration(id);
        assertNotNull(decoded, id);
        return new MagicMapChartingRules.DecorationSnapshot(id, decoded.assetId(), pixelX, pixelZ);
    }

    /**
     * Minimal generator used only for its data-fixer name: {@link BandLayout#laneName} maps
     * {@code minecraft:overworld/nether/end}, {@code dimblend} to twilight, the aether and
     * eternal_starlight namespaces to their lanes. Never queried for terrain.
     */
    private static final class StubGenerator extends ChunkGenerator {
        private final ResourceKey<MapCodec<? extends ChunkGenerator>> key;

        StubGenerator(String namespace, String path) {
            super(new StubBiomeSource());
            this.key = ResourceKey.create(Registries.CHUNK_GENERATOR,
                    ResourceLocation.fromNamespaceAndPath(namespace, path));
        }

        @Override
        protected MapCodec<? extends ChunkGenerator> codec() {
            return null;
        }

        @Override
        public Optional<ResourceKey<MapCodec<? extends ChunkGenerator>>> getTypeNameForDataFixer() {
            return Optional.of(this.key);
        }

        @Override
        public void applyCarvers(WorldGenRegion level, long seed, RandomState random,
                BiomeManager biomeManager, StructureManager structures, ChunkAccess chunk,
                GenerationStep.Carving step) {
        }

        @Override
        public void buildSurface(WorldGenRegion level, StructureManager structures,
                RandomState random, ChunkAccess chunk) {
        }

        @Override
        public void spawnOriginalMobs(WorldGenRegion level) {
        }

        @Override
        public int getGenDepth() {
            return 384;
        }

        @Override
        public CompletableFuture<ChunkAccess> fillFromNoise(Blender blender, RandomState random,
                StructureManager structures, ChunkAccess chunk) {
            return CompletableFuture.completedFuture(chunk);
        }

        @Override
        public int getSeaLevel() {
            return 63;
        }

        @Override
        public int getMinY() {
            return -64;
        }

        @Override
        public int getBaseHeight(int x, int z, Heightmap.Types type,
                LevelHeightAccessor level, RandomState random) {
            return 63;
        }

        @Override
        public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor level, RandomState random) {
            return new NoiseColumn(level.getMinBuildHeight(), new net.minecraft.world.level.block.state.BlockState[0]);
        }

        @Override
        public void addDebugScreenInfo(List<String> info, RandomState random, BlockPos pos) {
        }

        @Override
        public void createStructures(RegistryAccess access, ChunkGeneratorStructureState state,
                StructureManager structures, ChunkAccess chunk, StructureTemplateManager templates) {
        }

        @Override
        public void createReferences(WorldGenLevel level, StructureManager structures, ChunkAccess chunk) {
        }
    }

    /** Only needed so {@code RotatingBiomeSource} can copy a non-null list; never queried. */
    private static final class StubBiomeSource extends net.minecraft.world.level.biome.BiomeSource {
        @Override
        protected MapCodec<? extends net.minecraft.world.level.biome.BiomeSource> codec() {
            return null;
        }

        @Override
        protected Stream<net.minecraft.core.Holder<Biome>> collectPossibleBiomes() {
            return Stream.empty();
        }

        @Override
        public net.minecraft.core.Holder<Biome> getNoiseBiome(
                int x, int y, int z, Climate.Sampler sampler) {
            throw new UnsupportedOperationException("stub biome source");
        }
    }
}
