package dimblend;

import dimblend.block.WarpGateBlock;
import dimblend.block.WarpGateBlockEntity;
import dimblend.worldgen.RegionBoundaryWall;
import dimblend.worldgen.RotatingBiomeSource;
import dimblend.worldgen.RotatingChunkGenerator;
import dimblend.worldgen.SlicedOverworldBiomeSource;
import dimblend.worldgen.SlicedOverworldChunkGenerator;
import dimblend.worldgen.YShiftedBiomeSource;
import dimblend.worldgen.YShiftedChunkGenerator;
import dimblend.worldgen.YShiftedDensity;
import dimblend.worldgen.YShiftedNoiseChunkGenerator;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.properties.NoteBlockInstrument;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class DimBlendRegistries {
    public static final DeferredRegister<MapCodec<? extends ChunkGenerator>> CHUNK_GENERATORS =
            DeferredRegister.create(Registries.CHUNK_GENERATOR, "dimblend");
    public static final DeferredRegister<MapCodec<? extends BiomeSource>> BIOME_SOURCES =
            DeferredRegister.create(Registries.BIOME_SOURCE, "dimblend");
    public static final DeferredRegister<MapCodec<? extends DensityFunction>> DENSITY_FUNCTION_TYPES =
            DeferredRegister.create(Registries.DENSITY_FUNCTION_TYPE, "dimblend");
    public static final DeferredRegister.Blocks BLOCKS =
            DeferredRegister.createBlocks("dimblend");
    public static final DeferredRegister.Items ITEMS =
            DeferredRegister.createItems("dimblend");
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITY_TYPES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, "dimblend");

    /** No BlockItem: players must never obtain the gate (worldgen-only block). */
    public static final DeferredBlock<WarpGateBlock> WARP_GATE =
            BLOCKS.register("warp_gate", () -> new WarpGateBlock(WarpGateBlock.createProperties()));

    /**
     * 磐石（{@code dimblend:panshi}）：地表 lane 的 y&lt;32 塞子方块。属性逐条对齐原版
     * {@code Blocks.BEDROCK}（{@code Blocks.java} 的 BEDROCK 声明）：STONE 配色、BASEDRUM
     * 音色、不可破坏（负数硬度 + 3600000 抗爆）、无掉落表、禁止刷怪。原版那块用
     * {@code isValidSpawn(Blocks::never)}，而 {@code Blocks#never} 是 private，这里用等价的
     * 恒 false 谓词。可获得：有 BlockItem，进创造物品栏（见 {@code DimBlend#onBuildCreativeTabContents}）。
     */
    public static final DeferredBlock<Block> PANSHI =
            BLOCKS.register("panshi", () -> new Block(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.STONE)
                    .instrument(NoteBlockInstrument.BASEDRUM)
                    .strength(-1.0F, 3600000.0F)
                    .noLootTable()
                    .isValidSpawn((state, level, pos, entityType) -> false)));

    public static final DeferredItem<BlockItem> PANSHI_ITEM =
            ITEMS.register("panshi", () -> new BlockItem(PANSHI.get(), new Item.Properties()));

    /** Same full-cube properties as the legacy BoP wall, with a dedicated terrain model. */
    public static final DeferredBlock<Block> SEAM_WALL =
            BLOCKS.register("seam_wall", () -> new Block(BlockBehaviour.Properties.of()
                    .lootFrom(() -> BuiltInRegistries.BLOCK.get(RegionBoundaryWall.WALL_ID))));

    /**
     * Own type (vanilla END_GATEWAY only accepts Blocks.END_GATEWAY for ticking) so the
     * renderer and ticker bind to the warp gate block; see {@link WarpGateBlockEntity}.
     */
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<WarpGateBlockEntity>> WARP_GATE_BE =
            BLOCK_ENTITY_TYPES.register("warp_gate", () ->
                    BlockEntityType.Builder.of(WarpGateBlockEntity::new, WARP_GATE.get()).build(null));

    public static final DeferredHolder<MapCodec<? extends ChunkGenerator>, MapCodec<RotatingChunkGenerator>> ROTATING_GENERATOR =
            CHUNK_GENERATORS.register("rotating", () -> RotatingChunkGenerator.CODEC);

    public static final DeferredHolder<MapCodec<? extends BiomeSource>, MapCodec<RotatingBiomeSource>> ROTATING_BIOME_SOURCE =
            BIOME_SOURCES.register("rotating", () -> RotatingBiomeSource.CODEC);
    public static final DeferredHolder<MapCodec<? extends ChunkGenerator>, MapCodec<SlicedOverworldChunkGenerator>> SLICED_OVERWORLD_GENERATOR =
            CHUNK_GENERATORS.register("sliced_overworld", () -> SlicedOverworldChunkGenerator.CODEC);

    public static final DeferredHolder<MapCodec<? extends ChunkGenerator>, MapCodec<YShiftedNoiseChunkGenerator>> Y_SHIFTED_NOISE_GENERATOR =
            CHUNK_GENERATORS.register("y_shifted_noise", () -> YShiftedNoiseChunkGenerator.CODEC);
    public static final DeferredHolder<MapCodec<? extends ChunkGenerator>, MapCodec<YShiftedChunkGenerator>> Y_SHIFTED_GENERATOR =
            CHUNK_GENERATORS.register("y_shifted", () -> YShiftedChunkGenerator.CODEC);

    public static final DeferredHolder<MapCodec<? extends DensityFunction>, MapCodec<YShiftedDensity>> Y_SHIFTED_DENSITY =
            DENSITY_FUNCTION_TYPES.register("y_shifted", () -> YShiftedDensity.DIRECT_CODEC);

    public static final DeferredHolder<MapCodec<? extends BiomeSource>, MapCodec<SlicedOverworldBiomeSource>> SLICED_OVERWORLD_BIOME_SOURCE =
            BIOME_SOURCES.register("sliced_overworld", () -> SlicedOverworldBiomeSource.CODEC);
    public static final DeferredHolder<MapCodec<? extends BiomeSource>, MapCodec<YShiftedBiomeSource>> Y_SHIFTED_BIOME_SOURCE =
            BIOME_SOURCES.register("y_shifted", () -> YShiftedBiomeSource.CODEC);


    public static final ResourceKey<Level> ROTATING_LEVEL =
            ResourceKey.create(Registries.DIMENSION, ResourceLocation.fromNamespaceAndPath("dimblend", "rotating"));

    private DimBlendRegistries() {
    }

    public static void register(IEventBus bus) {
        CHUNK_GENERATORS.register(bus);
        BIOME_SOURCES.register(bus);
        DENSITY_FUNCTION_TYPES.register(bus);
        BLOCKS.register(bus);
        ITEMS.register(bus);
        BLOCK_ENTITY_TYPES.register(bus);
    }
}
