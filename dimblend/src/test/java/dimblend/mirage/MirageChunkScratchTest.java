package dimblend.mirage;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.serialization.Lifecycle;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.RegistrationInfo;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.RandomSource;
import net.minecraft.world.RandomizableContainer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeGenerationSettings;
import net.minecraft.world.level.biome.BiomeSpecialEffects;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.MobSpawnSettings;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.storage.loot.BuiltInLootTables;
import net.neoforged.fml.loading.LoadingModList;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import sun.misc.Unsafe;

class MirageChunkScratchTest {
    private static Registry<Biome> biomes;

    @BeforeAll
    static void prepareRegistries() throws ReflectiveOperationException {
        // Match BandSeamTest: initialize the local registries without loading a data pack.
        LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        SharedConstants.tryDetectVersion();
        var bootstrapped = Bootstrap.class.getDeclaredField("isBootstrapped");
        bootstrapped.setAccessible(true);
        bootstrapped.setBoolean(null, true);

        // NeoForge fills this table in its registry callbacks, which plain JUnit skips.
        var air = Blocks.AIR.defaultBlockState();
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

    @Test
    void mirageSpawnerAcceptsAnEntityIdWithoutARealLevel() throws ReflectiveOperationException {
        ProtoChunk chunk = chunk();
        MirageWorldGenRegion region = region(Map.of(chunk.getPos().toLong(), chunk));
        var cursor = new BlockPos.MutableBlockPos(1, 2, 3);
        BlockPos pos = cursor.immutable();
        assertTrue(region.setBlock(cursor, Blocks.SPAWNER.defaultBlockState(), 2));
        var spawner = assertInstanceOf(SpawnerBlockEntity.class, region.getBlockEntity(cursor));
        cursor.move(1, 0, 0);
        assertEquals(pos, spawner.getBlockPos());
        assertNull(spawner.getLevel());
        spawner.setEntityId(EntityType.SKELETON, RandomSource.create(1));
        var tag = new CompoundTag();
        spawner.getSpawner().save(tag);
        assertEquals("minecraft:skeleton", tag.getCompound("SpawnData").getCompound("entity").getString("id"));
        assertSame(spawner, region.getBlockEntity(pos));
        assertNull(chunk.getBlockEntity(pos));
        assertNull(chunk.getBlockEntityNbt(pos));
        assertNotSame(spawner, region(Map.of(chunk.getPos().toLong(), chunk)).getBlockEntity(pos));
    }

    @Test
    void replacingChestEvictsItsTemporaryEntityAndAnyStoredChunkEntity() throws ReflectiveOperationException {
        ProtoChunk chunk = chunk();
        MirageWorldGenRegion region = region(Map.of(chunk.getPos().toLong(), chunk));
        var pos = new BlockPos(4, 5, 6);
        for (Block replacement : List.of(Blocks.AIR, Blocks.STONE)) {
            assertTrue(region.setBlock(pos, Blocks.CHEST.defaultBlockState(), 2));
            var chest = assertInstanceOf(ChestBlockEntity.class, region.getBlockEntity(pos));
            assertNull(chest.getLevel());
            RandomizableContainer.setBlockEntityLootTable(region, RandomSource.create(2), pos, BuiltInLootTables.SIMPLE_DUNGEON);
            assertEquals(BuiltInLootTables.SIMPLE_DUNGEON, chest.getLootTable());
            assertNull(chunk.getBlockEntity(pos));
            chunk.setBlockEntity(new ChestBlockEntity(pos, Blocks.CHEST.defaultBlockState()));

            assertTrue(region.setBlock(pos, replacement.defaultBlockState(), 2));
            assertNull(region.getBlockEntity(pos));
            assertNull(chunk.getBlockEntity(pos));
        }
    }

    @Test
    void mirageBlockEntitiesStayWithinTheRegionBounds() throws ReflectiveOperationException {
        ProtoChunk center = chunk();
        var distant = new ProtoChunk(new ChunkPos(2, 0), UpgradeData.EMPTY,
                LevelHeightAccessor.create(0, 32), biomes, null);
        var outside = new BlockPos(32, 0, 0);
        distant.setBlockState(outside, Blocks.CHEST.defaultBlockState(), false);
        MirageWorldGenRegion region = region(Map.of(center.getPos().toLong(), center, distant.getPos().toLong(), distant));
        assertNull(region.getBlockEntity(outside));
        assertFalse(region.setBlock(outside, Blocks.SPAWNER.defaultBlockState(), 2));
        assertNull(region.getBlockEntity(new BlockPos(0, 32, 0)));
    }

    @Test
    void restoringASnapshotKeepsDecorationAndPaletteGrowthPrivate() {
        var before = chunk();
        var stone = new BlockPos(0, 0, 0);
        var decorated = new BlockPos(1, 0, 0);
        before.setBlockState(stone, Blocks.STONE.defaultBlockState(), false);
        before.addPackedPostProcess((short) 1, 0);
        var snapshot = MirageChunkGenerator.ChunkSnapshot.capture(before);

        ProtoChunk first = chunk();
        snapshot.restore(first, ChunkStatus.CARVERS);
        // Force the copied block palette to grow beyond its original 4 bits.
        List<Block> additions = List.of(Blocks.ANDESITE, Blocks.BEDROCK, Blocks.BLACKSTONE,
                Blocks.CLAY, Blocks.COAL_BLOCK, Blocks.COBBLESTONE, Blocks.DEEPSLATE, Blocks.DIAMOND_BLOCK,
                Blocks.DIORITE, Blocks.DIRT, Blocks.END_STONE, Blocks.GLASS, Blocks.GRANITE, Blocks.GRAVEL,
                Blocks.ICE, Blocks.SAND, Blocks.SANDSTONE);
        for (int i = 0; i < additions.size(); i++) {
            first.setBlockState(decorated.offset(i % 14, 0, i / 14), additions.get(i).defaultBlockState(), false);
        }
        first.getPostProcessing()[0].add((short) 2);
        before.setBlockState(stone, Blocks.SAND.defaultBlockState(), false);

        ProtoChunk second = chunk();
        snapshot.restore(second, ChunkStatus.CARVERS);
        assertTrue(first.getBlockState(decorated).is(Blocks.ANDESITE));
        assertTrue(second.getBlockState(stone).is(Blocks.STONE));
        assertTrue(second.getBlockState(decorated).isAir());
        assertEquals(ChunkStatus.CARVERS, second.getPersistedStatus());
        assertArrayEquals(new short[] {1}, second.getPostProcessing()[0].toShortArray());
        assertSame(biomes.getHolderOrThrow(Biomes.PLAINS), second.getSection(0).getBiomes().get(0, 0, 0));
    }

    @Test
    void reusedEncoderMatchesRawV2AndKeepsThePreviousPayloadOwned() {
        var original = chunk();
        original.setBlockState(BlockPos.ZERO, Blocks.GLOWSTONE.defaultBlockState(), false);
        original.setBlockState(new BlockPos(0, 16, 0), Blocks.LANTERN.defaultBlockState(), false);
        var scratch = new MirageSectionCodec.EncodeScratch();
        var first = MirageSectionCodec.encodeChunk(original, biomes, scratch);

        List<MirageSectionCodec.Section> sections = new ArrayList<>();
        int air = Block.BLOCK_STATE_REGISTRY.getId(Blocks.AIR.defaultBlockState());
        for (Block block : List.of(Blocks.GLOWSTONE, Blocks.LANTERN)) {
            short[] indices = new short[MirageSectionCodec.SECTION_BLOCKS];
            java.util.Arrays.fill(indices, (short) 1);
            indices[0] = 0;
            sections.add(new MirageSectionCodec.Section(sections.size(),
                    new int[] {Block.BLOCK_STATE_REGISTRY.getId(block.defaultBlockState()), air}, indices));
        }
        int plains = biomes.getId(biomes.getHolderOrThrow(Biomes.PLAINS).value());
        byte[] expected = MirageSectionCodec.encodeRaw(0, 2, sections, new int[] {plains},
                new short[2 * MirageSectionCodec.BIOME_CELLS_PER_SECTION]);
        var second = MirageSectionCodec.encodeChunk(chunk(), biomes, scratch);
        assertEquals(0, second.emissive().length);
        assertTrue(MirageSectionCodec.decodeRaw(second.sections()).sections().isEmpty());
        assertArrayEquals(expected, first.sections());
        assertArrayEquals(new int[] {15, (16 << 12) | 15}, first.emissive());
        assertEquals(17, first.heightmap()[0]);
    }

    @Test
    void overlappingMiniBatchesReuseBothHaloStagesAndScopeEndsAtIdleSideOrEpochChange() {
        var cache = new MirageChunkGenerator.HaloCache();
        var seed = MirageChunkGenerator.ChunkSnapshot.capture(chunk());
        byte side = MirageChunkKey.WEST_BAND_INTO_EAST;
        int slabX = 2048;
        cache.scope(1, null, slabX, side, null);
        List<MirageChunkKey> cap = new ArrayList<>();
        for (int x = 128; x < 140; x++) {
            for (int z = -12; z <= 12; z++) {
                if (MirageCapGeometry.inCap(slabX, side, 0, 12, 12, x, z)) {
                    cap.add(new MirageChunkKey(slabX, side, x, z));
                }
            }
        }
        var ordered = MirageServerManager.orderKeysForStreaming(cap, slabX, side, slabX - 0.5, 8.0);
        int biomeMisses = 0;
        int terrainMisses = 0;
        int batchSize = MirageServerManager.MINI_BATCH_SIZE;
        for (int from = 0; from < ordered.size(); from += batchSize) {
            var batch = ordered.subList(from, Math.min(ordered.size(), from + batchSize));
            biomeMisses += fillMissing(cache.biomes, batch, 2, seed);
            terrainMisses += fillMissing(cache.terrain, batch, 1, seed);
        }
        assertEquals(262, ordered.size());
        assertTrue(biomeMisses < 600, "biome halo misses: " + biomeMisses);
        assertTrue(terrainMisses < 460, "terrain halo misses: " + terrainMisses);
        cache.scope(1, null, slabX, MirageChunkKey.EAST_BAND_INTO_WEST, null);
        long probe = ChunkPos.asLong(128, 0);
        assertNull(cache.biomes.get(probe));
        assertNull(cache.terrain.get(probe));
        cache.terrain.put(probe, seed);
        cache.scope(2, null, slabX, MirageChunkKey.EAST_BAND_INTO_WEST, null);
        assertNull(cache.terrain.get(probe));
        cache.biomes.put(probe, seed);
        cache.clear();
        assertNull(cache.biomes.get(probe));
    }

    private static int fillMissing(MirageChunkGenerator.SnapshotCache cache, List<MirageChunkKey> targets,
            int radius, MirageChunkGenerator.ChunkSnapshot seed) {
        var needed = new TreeSet<ChunkPos>(java.util.Comparator.comparingInt((ChunkPos pos) -> pos.x)
                .thenComparingInt(pos -> pos.z));
        for (var key : targets) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    needed.add(new ChunkPos(key.chunkX() + dx, key.chunkZ() + dz));
                }
            }
        }
        var missing = needed.stream().filter(pos -> cache.get(pos.toLong()) == null).toList();
        missing.forEach(pos -> cache.put(pos.toLong(), seed));
        return missing.size();
    }

    private static ProtoChunk chunk() {
        return new ProtoChunk(new ChunkPos(0, 0), UpgradeData.EMPTY,
                LevelHeightAccessor.create(0, 32), biomes, null);
    }

    private static MirageWorldGenRegion region(Map<Long, ProtoChunk> chunks) throws ReflectiveOperationException {
        // Exercise the region's real overrides without starting a ServerLevel. These paths use
        // only the region's own fields, so any accidental access to live world state fails here.
        var singleton = Unsafe.class.getDeclaredField("theUnsafe");
        singleton.setAccessible(true);
        var region = (MirageWorldGenRegion) ((Unsafe) singleton.get(null)).allocateInstance(MirageWorldGenRegion.class);
        setRegionField(region, "center", new ChunkPos(0, 0));
        setRegionField(region, "chunks", chunks);
        setRegionField(region, "temporaryBlockEntities", new Long2ObjectOpenHashMap<>());
        return region;
    }

    private static void setRegionField(MirageWorldGenRegion region, String name, Object value) throws ReflectiveOperationException {
        var field = MirageWorldGenRegion.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(region, value);
    }
}
