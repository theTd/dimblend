package dimblend.worldgen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.Lifecycle;
import dimblend.TestSourceTree;
import it.unimi.dsi.fastutil.shorts.ShortList;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.RegistrationInfo;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeGenerationSettings;
import net.minecraft.world.level.biome.BiomeSpecialEffects;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.MobSpawnSettings;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.neoforged.fml.loading.LoadingModList;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * 下界带顶层封盖（R1）与洞顶倒立冰柱（R2）的契约测试。
 *
 * <p>{@link NetherCeilingPlan} 是纯几何：这里把每个边界条件（119 立刻见空气、107 洞顶空腔、
 * 96 以下仍然实心、奇数长度向上取整、扫描带内的基岩被整段替换而不是截短冰尖）钉死。
 * {@link NetherCeiling} 的写块路径用真实 {@link ProtoChunk} 跑一遍，验证 y=128 源水（含
 * LEVEL 1..7 的流动水被改写成源水）、y=127 强制基岩、120..126 只换基岩、带墙区块的中心内缩，
 * 以及非下界 lane 一格都不改。</p>
 */
class NetherCeilingPlanTest {
    private static final long SEED = 0x1234_5678_9ABC_DEF0L;
    private static final int BAND_CHUNK_MIN_X = 3;
    private static final int BAND_CHUNK_MIN_Z = 7;
    private static final BlockPos.MutableBlockPos CURSOR = new BlockPos.MutableBlockPos();

    private static Registry<Biome> biomes;

    @BeforeAll
    static void bootstrapRegistries() throws ReflectiveOperationException {
        // Match MirageChunkScratchTest: bootstrap the vanilla block table only (no data pack).
        LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        SharedConstants.tryDetectVersion();
        Field bootstrapped = Bootstrap.class.getDeclaredField("isBootstrapped");
        bootstrapped.setAccessible(true);
        bootstrapped.setBoolean(null, true);

        // NeoForge fills this table in its registry callbacks, which plain JUnit skips.
        BlockState air = Blocks.AIR.defaultBlockState();
        if (Block.BLOCK_STATE_REGISTRY.getId(air) < 0) {
            for (Block block : BuiltInRegistries.BLOCK) {
                block.getStateDefinition().getPossibleStates().forEach(Block.BLOCK_STATE_REGISTRY::add);
            }
        }

        var registry = new MappedRegistry<Biome>(Registries.BIOME, Lifecycle.stable());
        var effects = new BiomeSpecialEffects.Builder()
                .fogColor(0).waterColor(0).waterFogColor(0).skyColor(0).build();
        registry.register(Biomes.PLAINS, new Biome.BiomeBuilder()
                .temperature(0.5F).downfall(0.5F).specialEffects(effects)
                .mobSpawnSettings(MobSpawnSettings.EMPTY).generationSettings(BiomeGenerationSettings.EMPTY)
                .build(), RegistrationInfo.BUILT_IN);
        biomes = registry.freeze();
    }

    // ------------------------------------------------------------------ R1 constants and blocks

    @Test
    void roofLayersMatchTheLockedDecision() {
        assertEquals(128, NetherCeilingPlan.WATER_Y);
        assertEquals(127, NetherCeilingPlan.BEDROCK_Y);
        assertEquals(126, NetherCeilingPlan.SHELL_TOP_Y);
        assertEquals(120, NetherCeilingPlan.SHELL_BOTTOM_Y);
        assertEquals(96, NetherCeilingPlan.ICICLE_MIN_SCAN_Y);
        assertEquals(2, NetherCeilingPlan.ICICLE_TIP_EXTENSION);
        assertEquals(
                ResourceLocation.fromNamespaceAndPath("dimblend_blocks", "fragile_ice"),
                NetherCeiling.FRAGILE_ICE_ID);
    }

    /** dimblend 的测试运行时没有 dimblend-blocks，覆盖块必须退化到浮冰而不是留洞。 */
    @Test
    void fragileIceFallsBackToPackedIceWithoutTheBlocksModule() {
        assertTrue(NetherCeiling.iceState().is(Blocks.PACKED_ICE),
                "standalone dimblend tests cannot resolve dimblend_blocks:fragile_ice");
    }

    @Test
    void scanPredicateTakesSolidTerrainOnly() {
        assertTrue(NetherCeiling.isIcicleReplaceable(Blocks.NETHERRACK.defaultBlockState()));
        assertTrue(NetherCeiling.isIcicleReplaceable(Blocks.BLACKSTONE.defaultBlockState()));
        assertTrue(NetherCeiling.isIcicleReplaceable(Blocks.GLOWSTONE.defaultBlockState()));
        // R2 no longer protects bedrock inside the scan band: the sealed ceiling row is y=127
        // (above SHELL_TOP_Y) and the vanilla bedrock floor is y=-64..4, far below y=94.
        assertTrue(NetherCeiling.isIcicleReplaceable(Blocks.BEDROCK.defaultBlockState()));
        assertFalse(NetherCeiling.isIcicleReplaceable(Blocks.AIR.defaultBlockState()));
        assertFalse(NetherCeiling.isIcicleReplaceable(Blocks.CAVE_AIR.defaultBlockState()));
        assertFalse(NetherCeiling.isIcicleReplaceable(Blocks.LAVA.defaultBlockState()), "流体必须终止扫描");
        assertFalse(NetherCeiling.isIcicleReplaceable(Blocks.WATER.defaultBlockState()));
        assertFalse(NetherCeiling.isIcicleReplaceable(null));
    }

    // ------------------------------------------------------------------ deterministic centre

    @Test
    void centreStaysInsideTheOneChunkSafeWindow() {
        Set<Long> distinct = new HashSet<>();
        for (int i = 0; i < 1000; i++) {
            int chunkX = i * 37 - 12345;
            int chunkZ = i * -91 + 54321;
            NetherCeilingPlan.Center center = NetherCeilingPlan.center(SEED, chunkX, chunkZ);
            assertTrue(center.lx() >= 1 && center.lx() <= 14, "lx=" + center.lx());
            assertTrue(center.lz() >= 1 && center.lz() <= 14, "lz=" + center.lz());
            for (int lx : new int[] {center.lx() - 1, center.lx(), center.lx() + 1}) {
                assertTrue(lx >= 0 && lx <= 15, "side column X must stay in this chunk: " + lx);
            }
            for (int lz : new int[] {center.lz() - 1, center.lz(), center.lz() + 1}) {
                assertTrue(lz >= 0 && lz <= 15, "side column Z must stay in this chunk: " + lz);
            }
            distinct.add(((long) center.lx() << 8) | center.lz());
        }
        assertTrue(distinct.size() >= 100, "mixer collapsed: only " + distinct.size() + " distinct centres");
    }

    @Test
    void wallOwningChunksDrawTheCentreOneColumnIn() {
        Set<Long> distinct = new HashSet<>();
        for (int i = 0; i < 1000; i++) {
            int chunkX = i * 53 - 777;
            int chunkZ = i * -29 + 4242;
            NetherCeilingPlan.Center center = NetherCeilingPlan.center(SEED, chunkX, chunkZ, true);
            assertTrue(center.lx() >= NetherCeilingPlan.CENTER_MIN_LOCAL_WITH_WALL,
                    "a wall-owning centre must stay off the wall column: lx=" + center.lx());
            assertTrue(center.lx() <= NetherCeilingPlan.CENTER_MAX_LOCAL, "lx=" + center.lx());
            assertTrue(center.lz() >= NetherCeilingPlan.CENTER_MIN_LOCAL
                            && center.lz() <= NetherCeilingPlan.CENTER_MAX_LOCAL,
                    "lz=" + center.lz());

            NetherCeilingPlan.Icicle icicle = NetherCeilingPlan.icicle(center, y -> true);
            assertEquals(4, icicle.sideColumns().size());
            for (NetherCeilingPlan.Center side : icicle.sideColumns()) {
                assertTrue(side.lx() >= 1, "no arm may land on the lx=0 wall column: " + side);
                assertTrue(side.lx() <= 15 && side.lz() >= 0 && side.lz() <= 15,
                        "arm must stay inside this chunk: " + side);
            }
            distinct.add(((long) center.lx() << 8) | center.lz());
        }
        assertTrue(distinct.size() >= 90, "wall draw collapsed: only " + distinct.size() + " distinct centres");
    }

    @Test
    void centreIsStableForOneChunkAndMovesAcrossChunksAndSeeds() {
        NetherCeilingPlan.Center first = NetherCeilingPlan.center(SEED, 12, -34);
        assertEquals(first, NetherCeilingPlan.center(SEED, 12, -34), "same chunk must re-select the same column");

        Set<NetherCeilingPlan.Center> cells = new HashSet<>();
        for (int dx = 0; dx < 8; dx++) {
            cells.add(NetherCeilingPlan.center(SEED, dx, 0));
        }
        assertTrue(cells.size() > 1, "neighbouring chunks must be able to grow different icicles");

        Set<NetherCeilingPlan.Center> seeds = new HashSet<>();
        for (long seed = 0; seed < 8; seed++) {
            seeds.add(NetherCeilingPlan.center(seed, 0, 0));
        }
        assertTrue(seeds.size() > 1, "the draw must depend on the world seed");
    }

    // ------------------------------------------------------------------ R2 scan and side math

    @Test
    void airRightUnderTheShellStartsAtTheShellBottom() {
        NetherCeilingPlan.Icicle icicle = NetherCeilingPlan.icicle(0, 0, 0, y -> false);
        assertEquals(120, icicle.yStop());
        assertEquals(118, icicle.yTip());
        assertEquals(8, icicle.distance());
        assertEquals(122, icicle.ySideStart());
    }

    @Test
    void midCeilingAirAt107StopsTheScan() {
        NetherCeilingPlan.Icicle icicle = NetherCeilingPlan.icicle(0, 0, 0, y -> y >= 108);
        assertEquals(108, icicle.yStop());
        assertEquals(106, icicle.yTip());
        assertEquals(20, icicle.distance());
        assertEquals(116, icicle.ySideStart());
    }

    @Test
    void aLavaPocketEndsTheScanLikeAir() {
        // Solid 119..105 with a lava cell at 104: the lava is not replaceable terrain, so the
        // spine stops at 105 and the two tip cells land on 104 and 103.
        NetherCeilingPlan.Icicle icicle = NetherCeilingPlan.icicle(0, 0, 0, y -> y >= 105);
        assertEquals(105, icicle.yStop());
        assertEquals(103, icicle.yTip());
        assertEquals(23, icicle.distance());
        assertEquals(115, icicle.ySideStart());
    }

    @Test
    void solidPastTheScanFloorClampsAt94() {
        NetherCeilingPlan.Icicle icicle = NetherCeilingPlan.icicle(0, 0, 0, y -> true);
        assertEquals(96, icicle.yStop());
        assertEquals(94, icicle.yTip());
        assertEquals(32, icicle.distance());
        assertEquals(110, icicle.ySideStart());
        assertTrue(icicle.yTip() >= 94, "the tip must stay far above the corridor roof at y=81");
    }

    @Test
    void oddLengthRoundsTheHalfHeightUp() {
        // yStop = 107 => the two tip cells are 106 and 105, so dist = 126 - 105 = 21.
        NetherCeilingPlan.Icicle icicle = NetherCeilingPlan.icicle(0, 0, 0, y -> y >= 107);
        assertEquals(107, icicle.yStop());
        assertEquals(105, icicle.yTip());
        assertEquals(21, icicle.distance());
        assertEquals((21 + 1) / 2, icicle.ySideStart() - icicle.yTip());
        assertEquals(116, icicle.ySideStart());

        assertEquals(116, NetherCeilingPlan.sideStart(105));
        assertEquals(110, NetherCeilingPlan.sideStart(94), "even length: exactly half");
        assertEquals(122, NetherCeilingPlan.sideStart(118));
    }

    @Test
    void bedrockInsideTheScanBandIsReplacedInsteadOfShorteningTheTip() {
        ProtoChunk chunk = netherChunk(0, 0);
        NetherCeilingPlan.Center center = NetherCeilingPlan.center(SEED, 0, 0);
        // No vanilla bedrock exists between the y=127 seal and the y=-64..4 floor, so a stray
        // bedrock cell here is ordinary terrain: it must neither stop the spine nor survive.
        chunk.setBlockState(cursor(center.lx(), 118, center.lz()), Blocks.BEDROCK.defaultBlockState(), false);

        NetherCeiling.placeInChunk(chunk, SEED, "nether", false, false);

        NetherCeilingPlan.Icicle expected = NetherCeilingPlan.icicle(center, y -> true);
        assertEquals(96, expected.yStop());
        assertEquals(94, expected.yTip(), "the spine must run through the bedrock cell to the scan floor");
        for (int y = expected.yTip(); y <= NetherCeilingPlan.SHELL_TOP_Y; y++) {
            assertTrue(chunk.getBlockState(cursor(center.lx(), y, center.lz())).is(Blocks.PACKED_ICE),
                    "centre column must be ice at y=" + y);
        }
    }

    @Test
    void sidesAreTheFourOrthogonalColumnsOnly() {
        for (int chunkX = -2; chunkX <= 2; chunkX++) {
            NetherCeilingPlan.Icicle icicle = NetherCeilingPlan.icicle(SEED, chunkX, 5, y -> true);
            int lx = icicle.lx();
            int lz = icicle.lz();
            Set<NetherCeilingPlan.Center> expected = Set.of(
                    new NetherCeilingPlan.Center(lx - 1, lz),
                    new NetherCeilingPlan.Center(lx + 1, lz),
                    new NetherCeilingPlan.Center(lx, lz - 1),
                    new NetherCeilingPlan.Center(lx, lz + 1));
            assertEquals(4, icicle.sideColumns().size());
            assertEquals(expected, new HashSet<>(icicle.sideColumns()));
            for (NetherCeilingPlan.Center side : icicle.sideColumns()) {
                assertTrue(side.lx() == lx || side.lz() == lz, "side columns are orthogonal only");
                assertFalse(side.lx() != lx && side.lz() != lz, "diagonals must stay terrain");
            }
        }
    }

    // ------------------------------------------------------------------ R1/R2 chunk writes

    @Test
    void roofWritesWaterBedrockAndOnlyConvertsBedrockInTheShell() {
        ProtoChunk chunk = netherChunk(0, 0);
        NetherCeilingPlan.Center center = NetherCeilingPlan.center(SEED, 0, 0);
        // Eight cells away on both axes: never the icicle centre (same column) and never one of the
        // four orthogonal arms (an arm differs by exactly one cell on exactly one axis), so the R2
        // pass cannot overwrite the cells asserted below.
        int ox = (center.lx() + 8) % 16;
        int oz = (center.lz() + 8) % 16;
        // A nether_cave carver punched the vanilla roof, and the bedrock band has a gap.
        chunk.setBlockState(cursor(ox, 127, oz), Blocks.CAVE_AIR.defaultBlockState(), false);
        chunk.setBlockState(cursor(ox, 124, oz), Blocks.CAVE_AIR.defaultBlockState(), false);

        NetherCeiling.placeInChunk(chunk, SEED, "nether", false, true);

        for (int lx = 0; lx < 16; lx++) {
            for (int lz = 0; lz < 16; lz++) {
                assertTrue(chunk.getBlockState(cursor(lx, 128, lz)).is(Blocks.WATER), "y=128 must be source water");
                assertTrue(chunk.getBlockState(cursor(lx, 127, lz)).is(Blocks.BEDROCK), "y=127 must be sealed");
            }
        }
        assertTrue(chunk.getBlockState(cursor(ox, 127, oz)).is(Blocks.BEDROCK), "the carver puncture is sealed");
        assertTrue(chunk.getBlockState(cursor(ox, 124, oz)).is(Blocks.CAVE_AIR),
                "the shell converts bedrock only, a pre-existing cave stays a cave");
        assertTrue(chunk.getBlockState(cursor(ox, 126, oz)).is(Blocks.PACKED_ICE));
        assertTrue(chunk.getBlockState(cursor(ox, 122, oz)).is(Blocks.PACKED_ICE));
        assertTrue(chunk.getBlockState(cursor(ox, 121, oz)).is(Blocks.NETHERRACK),
                "the shell must not convert netherrack");
        assertTrue(chunk.getBlockState(cursor(ox, 120, oz)).is(Blocks.NETHERRACK));

        ShortList[] postProcessing = chunk.getPostProcessing();
        assertNotNull(postProcessing[sectionIndex(128)], "water cells need a postprocess mark");
        assertEquals(256, postProcessing[sectionIndex(128)].size());
        assertNull(postProcessing[sectionIndex(127)], "bedrock needs no fluid tick");
    }

    @Test
    void icicleGrowsInsideOneChunkFromThePlan() {
        ProtoChunk chunk = netherChunk(BAND_CHUNK_MIN_X, BAND_CHUNK_MIN_Z);
        NetherCeilingPlan.Center center = NetherCeilingPlan.center(
                SEED, BAND_CHUNK_MIN_X, BAND_CHUNK_MIN_Z);
        int minX = BAND_CHUNK_MIN_X * 16;
        int minZ = BAND_CHUNK_MIN_Z * 16;
        int centerX = minX + center.lx();
        int centerZ = minZ + center.lz();
        // Pocket the ceiling below the cortex: solid 108..121, air 96..107.
        for (int y = 96; y <= 107; y++) {
            chunk.setBlockState(cursor(centerX, y, centerZ), Blocks.CAVE_AIR.defaultBlockState(), false);
        }

        NetherCeiling.placeInChunk(chunk, SEED, "nether", false, false);

        NetherCeilingPlan.Icicle expected = NetherCeilingPlan.icicle(center, y -> y >= 108);
        assertEquals(108, expected.yStop());
        assertEquals(106, expected.yTip());
        assertEquals(116, expected.ySideStart());
        for (int y = expected.yTip(); y <= NetherCeilingPlan.SHELL_TOP_Y; y++) {
            assertTrue(chunk.getBlockState(cursor(centerX, y, centerZ)).is(Blocks.PACKED_ICE),
                    "centre column must be ice at y=" + y);
        }
        assertTrue(chunk.getBlockState(cursor(centerX, 105, centerZ)).is(Blocks.CAVE_AIR),
                "the scan must stop at the pocket, not fill it");
        for (NetherCeilingPlan.Center side : expected.sideColumns()) {
            int x = minX + side.lx();
            int z = minZ + side.lz();
            for (int y = expected.ySideStart(); y <= NetherCeilingPlan.SHELL_TOP_Y; y++) {
                assertTrue(chunk.getBlockState(cursor(x, y, z)).is(Blocks.PACKED_ICE),
                        "side column ice at " + x + "," + y + "," + z);
            }
            assertTrue(chunk.getBlockState(cursor(x, expected.ySideStart() - 1, z)).is(Blocks.NETHERRACK),
                    "side columns start above the tip half-height");
        }
        // Diagonals keep the raw roof: the shell still converts their bedrock, but the icicle
        // must never reach them at the side-start row.
        assertTrue(chunk.getBlockState(cursor(centerX + 1, expected.ySideStart(), centerZ + 1)).is(Blocks.NETHERRACK),
                "diagonals must stay terrain");
        assertTrue(chunk.getBlockState(cursor(centerX + 1, 124, centerZ + 1)).is(Blocks.PACKED_ICE),
                "diagonals still get the R1 bedrock-only shell");
    }

    @Test
    void nonNetherLanesMakeZeroModifications() {
        for (String lane : List.of("surface", "underground", "end", "aether", "voidscape", "twilight", "starlight")) {
            ProtoChunk chunk = netherChunk(0, 0);
            NetherCeilingPlan.Center center = NetherCeilingPlan.center(SEED, 0, 0);
            NetherCeiling.placeInChunk(chunk, SEED, lane, false, true);

            assertTrue(chunk.getBlockState(cursor(3, 128, 3)).isAir(), lane + " must not add water");
            assertTrue(chunk.getBlockState(cursor(3, 126, 3)).is(Blocks.BEDROCK), lane + " must not touch the roof");
            assertTrue(chunk.getBlockState(cursor(center.lx(), 125, center.lz())).is(Blocks.BEDROCK),
                    lane + " must not grow an icicle");
            for (ShortList list : chunk.getPostProcessing()) {
                assertNull(list, lane + " must not schedule fluid ticks");
            }
        }
    }

    @Test
    void wallColumnIsLeftToRegionBoundaryWallAndAllFourArmsStillGrow() {
        ProtoChunk chunk = netherChunk(0, 0);
        NetherCeiling.placeInChunk(chunk, SEED, "nether", true, false);

        assertTrue(chunk.getBlockState(cursor(0, 128, 7)).isAir(), "the wall column must stay untouched");
        assertTrue(chunk.getBlockState(cursor(0, 125, 7)).is(Blocks.BEDROCK));
        assertTrue(chunk.getBlockState(cursor(1, 128, 7)).is(Blocks.WATER), "the next column is still sealed");

        NetherCeilingPlan.Center center = NetherCeilingPlan.center(SEED, 0, 0, true);
        NetherCeilingPlan.Icicle icicle = NetherCeilingPlan.icicle(center, y -> true);
        assertEquals(4, icicle.sideColumns().size());
        for (NetherCeilingPlan.Center side : icicle.sideColumns()) {
            assertTrue(side.lx() >= 1, "no arm may land on the wall column: " + side);
            assertTrue(chunk.getBlockState(cursor(side.lx(), icicle.ySideStart(), side.lz())).is(Blocks.PACKED_ICE),
                    "all four arms must be written, missing " + side);
        }
    }

    @Test
    void flowingWaterOnTheRoofIsRewrittenAsASource() {
        ProtoChunk chunk = netherChunk(0, 0);
        BlockState flowing = Blocks.WATER.defaultBlockState().setValue(LiquidBlock.LEVEL, 1);
        assertFalse(flowing.getFluidState().isSource(), "LEVEL=1 is flowing water, not a source");
        chunk.setBlockState(cursor(0, NetherCeilingPlan.WATER_Y, 0), flowing, false);
        chunk.setBlockState(cursor(7, NetherCeilingPlan.WATER_Y, 7), flowing, false);

        NetherCeiling.placeInChunk(chunk, SEED, "nether", false, true);

        assertTrue(chunk.getBlockState(cursor(0, NetherCeilingPlan.WATER_Y, 0)).getFluidState().isSource(),
                "flowing water must be rewritten as source water, not skipped as Blocks.WATER");
        assertTrue(chunk.getBlockState(cursor(7, NetherCeilingPlan.WATER_Y, 7)).getFluidState().isSource(),
                "flowing water must be rewritten as source water, not skipped as Blocks.WATER");
        ShortList marks = chunk.getPostProcessing()[sectionIndex(NetherCeilingPlan.WATER_Y)];
        assertNotNull(marks, "rewritten water needs a postprocess mark");
        assertEquals(256, marks.size(), "all 256 roof cells are non-source on the first pass");
    }

    @Test
    void resealRestoresASpilledRoof() {
        ProtoChunk chunk = netherChunk(0, 0);
        NetherCeiling.placeInChunk(chunk, SEED, "nether", false, true);
        // A later decorating neighbour spilled a glowstone blob through the seal, opened a water
        // cell and left a stray bedrock block in the ice band. Worldgen no longer re-seals
        // neighbours (the pass waits for the radius-2 FEATURES barrier instead), but the seal itself
        // must stay idempotent.
        chunk.setBlockState(cursor(4, 127, 4), Blocks.GLOWSTONE.defaultBlockState(), false);
        chunk.setBlockState(cursor(5, 128, 5), Blocks.AIR.defaultBlockState(), false);
        chunk.setBlockState(cursor(6, 124, 6), Blocks.BEDROCK.defaultBlockState(), false);

        NetherCeiling.sealRoof(chunk, x -> false, false);

        assertTrue(chunk.getBlockState(cursor(4, 127, 4)).is(Blocks.BEDROCK));
        assertTrue(chunk.getBlockState(cursor(5, 128, 5)).is(Blocks.WATER));
        assertTrue(chunk.getBlockState(cursor(6, 124, 6)).is(Blocks.PACKED_ICE));
        assertTrue(chunk.getBlockState(cursor(0, 121, 0)).is(Blocks.NETHERRACK),
                "re-seal keeps non-bedrock shell rows");
    }

    // ------------------------------------------------------------------ resources / version

    @Test
    void dimensionTypeStaysWaterFriendly() throws Exception {
        String json = Files.readString(
                TestSourceTree.mainFile("resources/data/dimblend/dimension_type/rotating.json"),
                StandardCharsets.UTF_8);
        JsonObject type = JsonParser.parseString(json).getAsJsonObject();
        assertFalse(type.get("ultrawarm").getAsBoolean(),
                "ultrawarm:true would evaporate the y=128 source water");
    }

    @Test
    void moduleVersionIsBumpedForTheNewWorldgenFeature() throws Exception {
        // gradle.properties holds GBK comments, so read bytes and match the ASCII key only.
        String props = new String(Files.readAllBytes(moduleRoot().resolve("gradle.properties")),
                StandardCharsets.ISO_8859_1);
        String version = props.lines()
                .map(String::trim)
                .filter(line -> line.startsWith("mod_version="))
                .map(line -> line.substring("mod_version=".length()).trim())
                .findFirst()
                .orElseThrow(() -> new AssertionError("mod_version missing from gradle.properties"));
        String[] parts = version.split("\\.");
        assertTrue(parts.length >= 3, "expected SemVer mod_version, got: " + version);
        int major = Integer.parseInt(parts[0]);
        int minor = Integer.parseInt(parts[1]);
        assertTrue(major > 0 || minor >= 2,
                "new worldgen feature requires mod_version >= 0.2.0, got: " + version);
    }

    // ------------------------------------------------------------------ helpers

    private static Path moduleRoot() {
        for (Path dir = TestSourceTree.mainFile("java"); dir != null; dir = dir.getParent()) {
            if (Files.isRegularFile(dir.resolve("gradle.properties"))) {
                return dir;
            }
        }
        throw new IllegalStateException("dimblend module root not found");
    }

    private static int sectionIndex(int y) {
        return (y - (-64)) >> 4;
    }

    private static BlockPos cursor(int x, int y, int z) {
        return CURSOR.set(x, y, z);
    }

    /**
     * Synthetic nether chunk: netherrack 90..121, the vanilla irregular bedrock roof band
     * 122..127, air above. Written with the same {@code setBlockState(..., false)} the worldgen
     * passes use.
     */
    private static ProtoChunk netherChunk(int chunkX, int chunkZ) {
        ProtoChunk chunk = new ProtoChunk(new ChunkPos(chunkX, chunkZ), UpgradeData.EMPTY,
                LevelHeightAccessor.create(-64, 384), biomes, null);
        int minX = chunkX * 16;
        int minZ = chunkZ * 16;
        for (int lx = 0; lx < 16; lx++) {
            for (int lz = 0; lz < 16; lz++) {
                for (int y = 90; y <= 121; y++) {
                    chunk.setBlockState(cursor(minX + lx, y, minZ + lz),
                            Blocks.NETHERRACK.defaultBlockState(), false);
                }
                for (int y = 122; y <= 127; y++) {
                    chunk.setBlockState(cursor(minX + lx, y, minZ + lz),
                            Blocks.BEDROCK.defaultBlockState(), false);
                }
            }
        }
        return chunk;
    }
}
