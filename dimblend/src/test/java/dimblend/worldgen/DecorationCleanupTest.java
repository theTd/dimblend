package dimblend.worldgen;

import static net.minecraft.world.level.block.state.properties.BlockStateProperties.HANGING;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.serialization.Lifecycle;
import java.util.HashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.RegistrationInfo;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeGenerationSettings;
import net.minecraft.world.level.biome.BiomeSpecialEffects;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.MobSpawnSettings;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.MultifaceBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class DecorationCleanupTest {
    private static Registry<Biome> biomes;

    @BeforeAll
    static void bootstrap() throws ReflectiveOperationException {
        BandSeamTest.prepareMinecraftStatics();
        if (Block.BLOCK_STATE_REGISTRY.getId(Blocks.AIR.defaultBlockState()) < 0) {
            for (Block block : BuiltInRegistries.BLOCK) {
                block.getStateDefinition().getPossibleStates().forEach(Block.BLOCK_STATE_REGISTRY::add);
            }
        }
        var registry = new MappedRegistry<Biome>(Registries.BIOME, Lifecycle.stable());
        var effects = new BiomeSpecialEffects.Builder().fogColor(0).waterColor(0).waterFogColor(0).skyColor(0).build();
        registry.register(Biomes.PLAINS, new Biome.BiomeBuilder()
                .temperature(0.5F).downfall(0.5F).specialEffects(effects)
                .mobSpawnSettings(MobSpawnSettings.EMPTY).generationSettings(BiomeGenerationSettings.EMPTY)
                .build(), RegistrationInfo.BUILT_IN);
        biomes = registry.freeze();
    }

    private static ProtoChunk chunk(int z) {
        return new ProtoChunk(new ChunkPos(0, z), UpgradeData.EMPTY, LevelHeightAccessor.create(-64, 384), biomes, null);
    }

    private static BlockState lichen(Direction... faces) {
        BlockState state = Blocks.GLOW_LICHEN.defaultBlockState();
        for (Direction face : faces) {
            state = state.setValue(MultifaceBlock.getFaceProperty(face), true);
        }
        return state;
    }

    @Test
    void noGenerationReaderNeededForUnrelatedPalettes() {
        ProtoChunk chunk = chunk(0);
        chunk.setBlockState(new BlockPos(5, 31, 6), Blocks.COBWEB.defaultBlockState(), false);
        DecorationCleanup.cleanUnderground(chunk, () -> {
            throw new AssertionError("unexpected region access");
        });
    }

    @Test
    void sixUndergroundSectionsPruneIndividualFacesAndKeepUnknownEdgesAndWater() {
        ProtoChunk chunk = chunk(0);
        BlockPos partial = new BlockPos(7, 41, 3);
        chunk.setBlockState(partial.below(), Blocks.STONE.defaultBlockState(), false);
        chunk.setBlockState(partial, lichen(Direction.UP, Direction.DOWN), false);
        BlockPos edge = new BlockPos(0, 42, 7);
        chunk.setBlockState(edge, lichen(Direction.WEST, Direction.UP), false);
        BlockPos wet = new BlockPos(2, 33, 7);
        var waterlogged = lichen(Direction.NORTH).setValue(WATERLOGGED, true);
        chunk.setBlockState(wet, waterlogged, false);
        for (int y : new int[]{-1, 0, 16, 32, 48, 64, 80, 95, 96}) {
            chunk.setBlockState(new BlockPos(5, y, 5), lichen(Direction.NORTH), false);
        }
        DecorationCleanup.cleanUnderground(chunk, () -> chunk);
        assertSame(lichen(Direction.DOWN), chunk.getBlockState(partial));
        assertSame(lichen(Direction.WEST), chunk.getBlockState(edge));
        assertSame(waterlogged, chunk.getBlockState(wet));
        for (int y : new int[]{-1, 0, 16, 32, 48, 64, 80, 95, 96}) {
            assertEquals(y >= 0 && y < 96, chunk.getBlockState(new BlockPos(5, y, 5)).isAir(), "y=" + y);
        }
        assertEquals(0, chunk.getFluidTicks().count());
    }

    @Test
    void shellIsExactlyTheFourNeighborExpansionMinusVaultAndRoadbed() {
        assertTrue(CorridorAttachments.shell(-2).isEmpty());
        assertTrue(CorridorAttachments.shell(1).isEmpty());
        for (int row : new int[]{-1, 0}) {
            var expected = new HashSet<BlockPos>();
            for (int y = 64; y <= 81; y++) {
                for (int z = -9; z <= 9; z++) {
                    if (!OakTrackCorridor.inVault(z, y - 64)) {
                        continue;
                    }
                    for (Direction dir : new Direction[]{Direction.NORTH, Direction.SOUTH, Direction.DOWN, Direction.UP}) {
                        BlockPos n = new BlockPos(0, y, z).relative(dir);
                        if ((n.getZ() >> 4) == row && !OakTrackCorridor.inVault(n.getZ(), n.getY() - 64)) {
                            expected.add(n);
                        }
                    }
                }
            }
            var cells = CorridorAttachments.shell(row);
            assertEquals(row == -1 ? 24 : 25, cells.size());
            for (var cell : cells) {
                assertTrue(expected.remove(new BlockPos(0, cell.y(), cell.z())));
                for (Direction dir : Direction.values()) {
                    int dy = cell.y() + dir.getStepY() - 64;
                    assertEquals(dy >= 0 && OakTrackCorridor.inVault(cell.z() + dir.getStepZ(), dy), cell.touches(dir));
                }
            }
            assertTrue(expected.isEmpty());
        }
    }

    private static void chain(ProtoChunk chunk, BlockPos start, int step, int size, Block body, Block head) {
        for (int i = 0; i < size; i++) {
            chunk.setBlockState(start.above(i * step), (i == size - 1 ? head : body).defaultBlockState(), false);
        }
    }

    @Test
    void detachedChainsClearInGrowthDirectionOnlyAndEntireOverlongChainsSurvive() {
        ProtoChunk chunk = chunk(-1);
        BlockPos start = new BlockPos(1, 66, -8);
        chain(chunk, start, -1, 32, Blocks.CAVE_VINES_PLANT, Blocks.CAVE_VINES);
        chain(chunk, start.east(), -1, 33, Blocks.CAVE_VINES_PLANT, Blocks.CAVE_VINES);
        chain(chunk, start.east(2), -1, 5, Blocks.WEEPING_VINES_PLANT, Blocks.WEEPING_VINES);
        BlockPos upper = start.above(12);
        chain(chunk, upper, 1, 8, Blocks.TWISTING_VINES_PLANT, Blocks.TWISTING_VINES);
        chunk.setBlockState(upper.east(), Blocks.CAVE_VINES_PLANT.defaultBlockState(), false);
        chunk.setBlockState(upper.east().above(), Blocks.STONE.defaultBlockState(), false);
        chunk.setBlockState(start.east(3), Blocks.CAVE_VINES.defaultBlockState(), false);
        chunk.setBlockState(start.east(3).above(), Blocks.STONE.defaultBlockState(), false);
        CorridorAttachments.clean(chunk, 0);
        for (int i = 0; i < 32; i++) {
            assertTrue(chunk.getBlockState(start.below(i)).isAir());
            assertTrue(chunk.getBlockState(start.east().below(i)).is(Blocks.CAVE_VINES_PLANT));
        }
        assertTrue(chunk.getBlockState(start.east().below(32)).is(Blocks.CAVE_VINES));
        assertTrue(chunk.getBlockState(start.east(2).below(4)).isAir());
        assertTrue(chunk.getBlockState(upper.above(7)).isAir());
        assertTrue(chunk.getBlockState(upper.east()).is(Blocks.CAVE_VINES_PLANT));
        assertTrue(chunk.getBlockState(start.east(3)).is(Blocks.CAVE_VINES));
        assertEquals(0, chunk.getBlockTicks().count());
        assertEquals(0, chunk.getFluidTicks().count());
    }

    @Test
    void onlyDryKnownAttachmentsWithMissingVaultSupportChange() {
        ProtoChunk chunk = chunk(0);
        BlockPos base = new BlockPos(0, 66, 8);
        BlockPos top = base.above(12);
        BlockState hanging = Blocks.LANTERN.defaultBlockState().setValue(HANGING, true);
        BlockState[] lower = {Blocks.HANGING_ROOTS.defaultBlockState(), Blocks.SPORE_BLOSSOM.defaultBlockState(),
                hanging, hanging.setValue(WATERLOGGED, true), Blocks.POINTED_DRIPSTONE.defaultBlockState(),
                Blocks.CHAIN.defaultBlockState(), Blocks.VINE.defaultBlockState(), Blocks.KELP.defaultBlockState(),
                Blocks.GRAVEL.defaultBlockState(), Blocks.WATER.defaultBlockState(), Blocks.CHEST.defaultBlockState(),
                Blocks.COBWEB.defaultBlockState(), Blocks.LANTERN.defaultBlockState(), Blocks.CAVE_VINES.defaultBlockState()};
        for (int x = 0; x < lower.length; x++) {
            chunk.setBlockState(base.east(x), lower[x], false);
        }
        chunk.setBlockState(top, Blocks.SNOW.defaultBlockState(), false);
        chunk.setBlockState(top.east(), Blocks.MOSS_CARPET.defaultBlockState(), false);
        chunk.setBlockState(top.east(2), Blocks.SOUL_LANTERN.defaultBlockState(), false);
        chunk.setBlockState(top.east(3), lichen(Direction.DOWN, Direction.UP), false);
        chunk.setBlockState(top.east(4), lichen(Direction.DOWN), false);
        chunk.setBlockState(top.east(4).below(), Blocks.VINE.defaultBlockState(), false);
        CorridorAttachments.clean(chunk, 1 << 13);
        for (int x = 0; x < lower.length; x++) {
            assertSame(x < 3 ? Blocks.AIR.defaultBlockState() : lower[x], chunk.getBlockState(base.east(x)), "x=" + x);
        }
        for (int x = 0; x < 3; x++) {
            assertTrue(chunk.getBlockState(top.east(x)).isAir());
        }
        assertSame(lichen(Direction.UP), chunk.getBlockState(top.east(3)));
        assertSame(lichen(Direction.DOWN), chunk.getBlockState(top.east(4)));
    }

    @Test
    void perChunkBudgetsNeverLeavePartOfAnEditedChain() {
        for (int length : new int[]{32, 33}) {
            ProtoChunk chunk = chunk(0);
            for (int x = 0; x < 16; x++) {
                chain(chunk, new BlockPos(x, 66, 8), -1, length, Blocks.CAVE_VINES_PLANT, Blocks.CAVE_VINES);
            }
            var last = new BlockPos(15, 66, 8);
            if (length == 33) {
                // 15 overlong runs consume 495 probes. The last valid run needs 18 more.
                chunk.setBlockState(last.below(17), Blocks.AIR.defaultBlockState(), false);
            }
            CorridorAttachments.clean(chunk, 0);
            assertFalse(chunk.getBlockState(last).isAir());
            for (int x = 0; x < 16; x++) {
                for (int i = 0; i < 17; i++) {
                    assertEquals(length == 32 && x < 4, chunk.getBlockState(new BlockPos(x, 66 - i, 8)).isAir());
                }
            }
        }
    }
}
