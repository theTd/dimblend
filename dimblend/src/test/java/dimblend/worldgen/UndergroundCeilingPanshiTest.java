package dimblend.worldgen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.TestSourceTree;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.fml.loading.LoadingModList;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Underground lane ceiling (sealY = 96): 100% panshi top seal plus vanilla nether-roof style
 * five-layer downward scatter (80/60/40/20%), pure coordinate SplitMix64, bottom seal untouched.
 */
class UndergroundCeilingPanshiTest {

    private static final int SEAL_Y = OverworldSlice.UNDERGROUND.sealY();

    /**
     * Same vanilla-block bootstrap as {@code WarpGateBlockTest}: {@code Blocks.*} triggers the
     * vanilla block registry, but {@code Bootstrap.bootStrap()} itself reads data files the test
     * classpath does not ship, so only the completion flag is set.
     */
    @BeforeAll
    static void prepareVanillaBlocks() throws ReflectiveOperationException {
        LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        SharedConstants.tryDetectVersion();
        Field bootstrapped = Bootstrap.class.getDeclaredField("isBootstrapped");
        bootstrapped.setAccessible(true);
        bootstrapped.setBoolean(null, true);
        assertNotNull(Blocks.AIR, "原版方块表应已注册");
    }

    @Test
    void sealAndDepthConstantsMatchTheSpec() {
        assertEquals(96, SEAL_Y, "underground top seal");
        assertEquals(-1, OverworldSlice.UNDERGROUND.targetMinY() - 1, "underground bottom seal");
        assertEquals(5, SlicedOverworldChunkGenerator.UNDERGROUND_CEILING_PANSHI_DEPTH);
    }

    @Test
    void chanceTableMatchesTheFiveLayerNetherRoofGradient() {
        assertEquals(1.0, SlicedOverworldChunkGenerator.undergroundCeilingPanshiChance(96, 96), 0.0);
        assertEquals(0.8, SlicedOverworldChunkGenerator.undergroundCeilingPanshiChance(95, 96), 0.0);
        assertEquals(0.6, SlicedOverworldChunkGenerator.undergroundCeilingPanshiChance(94, 96), 0.0);
        assertEquals(0.4, SlicedOverworldChunkGenerator.undergroundCeilingPanshiChance(93, 96), 0.0);
        assertEquals(0.2, SlicedOverworldChunkGenerator.undergroundCeilingPanshiChance(92, 96), 0.0);
        assertEquals(0.0, SlicedOverworldChunkGenerator.undergroundCeilingPanshiChance(91, 96), 0.0);
        assertEquals(0.0, SlicedOverworldChunkGenerator.undergroundCeilingPanshiChance(90, 96), 0.0);
        assertEquals(0.0, SlicedOverworldChunkGenerator.undergroundCeilingPanshiChance(0, 96), 0.0);
        assertEquals(0.0, SlicedOverworldChunkGenerator.undergroundCeilingPanshiChance(-1, 96), 0.0);
        assertEquals(0.0, SlicedOverworldChunkGenerator.undergroundCeilingPanshiChance(97, 96), 0.0);
    }

    @Test
    void topSealIsAlwaysPanshiAndNeverBedrock() {
        for (int x = -64; x < 64; x += 3) {
            for (int z = -64; z < 64; z += 5) {
                assertTrue(
                        SlicedOverworldChunkGenerator.isUndergroundCeilingPanshiAt(x, SEAL_Y, z, SEAL_Y),
                        "y=96 must be 100% panshi at " + x + "," + z);
            }
        }
        for (int i = 0; i < 10_000; i++) {
            int x = (i % 100) * 16 - 8000;
            int z = (i / 100) * 16 + 3000;
            assertTrue(SlicedOverworldChunkGenerator.isUndergroundCeilingPanshiAt(x, SEAL_Y, z, SEAL_Y));
        }
    }

    @Test
    void scatterRatesMatchTheFiveLayerGradientOverTenThousandCoordinates() {
        int samples = 10_000;
        double[] expected = {0.80, 0.60, 0.40, 0.20};
        for (int layer = 0; layer < expected.length; layer++) {
            int y = SEAL_Y - 1 - layer;
            int hits = 0;
            for (int i = 0; i < samples; i++) {
                int x = (i % 100) * 16 + 1234;
                int z = (i / 100) * 16 - 4321;
                if (SlicedOverworldChunkGenerator.isUndergroundCeilingPanshiAt(x, y, z, SEAL_Y)) {
                    hits++;
                }
            }
            double ratio = hits / (double) samples;
            assertTrue(
                    Math.abs(ratio - expected[layer]) <= 0.03,
                    "y=" + y + " panshi ratio " + ratio + " expected " + expected[layer] + " ±0.03");
            assertTrue(hits > 0 && hits < samples, "y=" + y + " must mix panshi and untouched blocks");
        }
    }

    @Test
    void belowTheBandAndTheBottomSealAreNeverPanshi() {
        for (int y : new int[] {SEAL_Y - 5, SEAL_Y - 6, 50, 0, -1, SEAL_Y + 1}) {
            for (int i = 0; i < 2_000; i++) {
                int x = (i % 50) * 31 - 1500;
                int z = (i / 50) * 29 + 700;
                assertFalse(
                        SlicedOverworldChunkGenerator.isUndergroundCeilingPanshiAt(x, y, z, SEAL_Y),
                        "y=" + y + " must stay untouched at " + x + "," + z);
            }
        }
    }

    @Test
    void isDeterministicForTheSameCoordinate() {
        for (int x = -40; x <= 40; x += 7) {
            for (int y = SEAL_Y - 6; y <= SEAL_Y + 1; y++) {
                for (int z = -40; z <= 40; z += 9) {
                    boolean first = SlicedOverworldChunkGenerator.isUndergroundCeilingPanshiAt(x, y, z, SEAL_Y);
                    boolean second = SlicedOverworldChunkGenerator.isUndergroundCeilingPanshiAt(x, y, z, SEAL_Y);
                    assertEquals(first, second, "roll changed for " + x + "," + y + "," + z);
                }
            }
        }
    }

    @Test
    void sealedStateRoutesTheUndergroundTopSealToPanshiAndKeepsTheBottomSealBedrock() throws Exception {
        String generator = Files.readString(
                TestSourceTree.mainFile("java/dimblend/worldgen/SlicedOverworldChunkGenerator.java"),
                StandardCharsets.UTF_8);

        assertTrue(generator.contains("static final int UNDERGROUND_CEILING_PANSHI_DEPTH = 5;"));
        assertTrue(generator.contains("static double undergroundCeilingPanshiChance(int y, int sealY)"));
        assertTrue(generator.contains("static boolean isUndergroundCeilingPanshiAt(int x, int y, int z, int sealY)"));

        // The forbidden-token guard of PanshiContractTest applies to the whole file.
        assertFalse(generator.contains("Blocks.ANDESITE"));
        assertFalse(generator.contains("Blocks.DIORITE"));
        assertFalse(generator.contains("Blocks.GRANITE"));
        assertFalse(generator.contains("Blocks.TUFF"));

        int sealedState = generator.indexOf("private BlockState sealedState(");
        int panshiState = generator.indexOf("private static BlockState panshiState()");
        assertTrue(sealedState > 0 && panshiState > sealedState, "sealedState overloads must exist");
        String body = generator.substring(sealedState, panshiState);

        int sealBranch = body.indexOf("if (this.slice.isSealY(targetY))");
        assertTrue(sealBranch >= 0, "the seal branch must exist");
        int undergroundTop = body.indexOf(
                "if (this.slice == OverworldSlice.UNDERGROUND && targetY == this.slice.sealY())", sealBranch);
        int topPanshi = body.indexOf("return panshiState();", undergroundTop);
        int bedrockFallback = body.indexOf("return bedrock;", sealBranch);
        assertTrue(undergroundTop > sealBranch, "the UNDERGROUND top seal must be special-cased");
        assertTrue(topPanshi > undergroundTop, "the UNDERGROUND top seal must return panshiState()");
        assertTrue(bedrockFallback > topPanshi,
                "every other seal (the y=-1 bottom seal) must still return bedrock");

        assertTrue(body.contains("this.slice == OverworldSlice.UNDERGROUND"), "scatter must be underground-only");
        assertTrue(body.contains(
                        "isUndergroundCeilingPanshiReplacement(worldX, targetY, worldZ, this.slice.sealY(), current)"),
                "scatter must route through the band + eligibility + coordinate predicate");

        int helpersStart = generator.indexOf("static boolean isUndergroundCeilingScatterEligible(");
        int helpersEnd = generator.indexOf("private static double splitMix64Roll(");
        assertTrue(helpersStart > 0 && helpersEnd > helpersStart, "scatter helpers must exist");
        String helpers = generator.substring(helpersStart, helpersEnd);
        assertTrue(helpers.contains("y < sealY"), "scatter starts below the top seal");
        assertTrue(helpers.contains("y > sealY - UNDERGROUND_CEILING_PANSHI_DEPTH"),
                "scatter spans exactly the five-layer band");
        assertTrue(helpers.contains("!current.isAir()"), "air must never be converted");
        assertTrue(helpers.contains("current.getFluidState().isEmpty()"), "fluids must never be converted");
        assertTrue(helpers.contains("!current.hasBlockEntity()"), "block entities must never be overwritten");
        assertTrue(helpers.contains("current.canOcclude()"), "non-occluding blocks must never be overwritten");
        assertTrue(helpers.contains("isUndergroundCeilingPanshiAt(x, y, z, sealY)"),
                "scatter must roll the pure coordinate predicate");
    }

    @Test
    void scatterEligibilityPreservesNonOccludingBlocksAndBlockEntities() {
        // Mineshaft lights / rails / cobwebs are non-occluding; chests / spawners carry block entities.
        for (BlockState preserved : List.of(
                Blocks.TORCH.defaultBlockState(),
                Blocks.RAIL.defaultBlockState(),
                Blocks.COBWEB.defaultBlockState(),
                Blocks.CHEST.defaultBlockState(),
                Blocks.SPAWNER.defaultBlockState())) {
            assertFalse(SlicedOverworldChunkGenerator.isUndergroundCeilingScatterEligible(preserved),
                    () -> "must be preserved: " + preserved);
        }
        for (BlockState eligible : List.of(
                Blocks.STONE.defaultBlockState(),
                Blocks.DEEPSLATE.defaultBlockState(),
                Blocks.DIRT.defaultBlockState())) {
            assertTrue(SlicedOverworldChunkGenerator.isUndergroundCeilingScatterEligible(eligible),
                    () -> "must stay eligible: " + eligible);
        }
        assertFalse(SlicedOverworldChunkGenerator.isUndergroundCeilingScatterEligible(Blocks.AIR.defaultBlockState()));
        assertFalse(SlicedOverworldChunkGenerator.isUndergroundCeilingScatterEligible(Blocks.WATER.defaultBlockState()));
    }

    @Test
    void scatterReplacementKeepsStructureBlocksAtY92To95AndOnlyRecastsEligibleBlocks() {
        int columns = 0;
        for (int x = 0; x < 8192 && columns < 4; x++) {
            int z = -x * 7 + 13;
            boolean allLayersHit = true;
            for (int y = SEAL_Y - 4; y < SEAL_Y; y++) {
                if (!SlicedOverworldChunkGenerator.isUndergroundCeilingPanshiAt(x, y, z, SEAL_Y)) {
                    allLayersHit = false;
                    break;
                }
            }
            if (!allLayersHit) {
                continue;
            }
            columns++;
            for (int y = SEAL_Y - 4; y < SEAL_Y; y++) {
                final int yy = y;
                assertTrue(SlicedOverworldChunkGenerator.isUndergroundCeilingPanshiReplacement(
                        x, y, z, SEAL_Y, Blocks.STONE.defaultBlockState()));
                for (BlockState preserved : List.of(
                        Blocks.TORCH.defaultBlockState(),
                        Blocks.RAIL.defaultBlockState(),
                        Blocks.COBWEB.defaultBlockState(),
                        Blocks.CHEST.defaultBlockState(),
                        Blocks.SPAWNER.defaultBlockState(),
                        Blocks.AIR.defaultBlockState(),
                        Blocks.WATER.defaultBlockState())) {
                    assertFalse(SlicedOverworldChunkGenerator.isUndergroundCeilingPanshiReplacement(
                                    x, y, z, SEAL_Y, preserved),
                            () -> "y=" + yy + " must preserve " + preserved);
                }
            }
            // The five-layer band is strictly y=92..95: y=96 is the separate 100% seal, y=91 is untouched.
            assertFalse(SlicedOverworldChunkGenerator.isUndergroundCeilingPanshiReplacement(
                    x, SEAL_Y, z, SEAL_Y, Blocks.STONE.defaultBlockState()));
            assertFalse(SlicedOverworldChunkGenerator.isUndergroundCeilingPanshiReplacement(
                    x, SEAL_Y - 5, z, SEAL_Y, Blocks.STONE.defaultBlockState()));
        }
        assertTrue(columns > 0, "expected coordinates where every scattered layer hits");
    }
}