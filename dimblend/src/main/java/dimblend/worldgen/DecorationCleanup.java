package dimblend.worldgen;

import dimblend.DimBlendRegistries;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.GenerationChunkHolder;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.util.StaticCache2D;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.MultifaceBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.chunk.status.ChunkStep;
import net.minecraft.world.level.chunk.status.WorldGenContext;

/** Center-only edits after the radius-two FEATURES barrier and before initial light. */
public final class DecorationCleanup {
    private static final boolean UNDERGROUND_FACES = true;
    private static final Direction[] FACES = Direction.values();
    private static final Block WEBBING = BuiltInRegistries.BLOCK
            .getOptional(ResourceLocation.fromNamespaceAndPath("biomesoplenty", "webbing")).orElse(null);

    private DecorationCleanup() {}

    public static void finish(WorldGenContext context, ChunkStep step, StaticCache2D<GenerationChunkHolder> cache,
            ChunkAccess chunk) {
        if (context.level().dimension() != DimBlendRegistries.ROTATING_LEVEL
                || !(context.generator() instanceof RotatingChunkGenerator rotating)
                || !chunk.getPersistedStatus().isBefore(ChunkStatus.INITIALIZE_LIGHT)
                || !CorridorLavaSources.isNewProto(chunk)) {
            return;
        }
        // The lava HEAD hook checks the shared radius-two dependency before this point.
        int minX = chunk.getPos().getMinBlockX();
        if (OakTrackCorridor.touchesVault(chunk.getPos().z)) {
            CorridorAttachments.clean(chunk, CorridorAttachments.protectedColumns(rotating, chunk.getPos()));
        }
        if (UNDERGROUND_FACES && rotating.delegateForBlockX(minX) instanceof SlicedOverworldChunkGenerator sliced
                && sliced.slice() == OverworldSlice.UNDERGROUND) {
            cleanUnderground(chunk, () -> new WorldGenRegion(context.level(), cache, step, chunk));
        }
    }

    static boolean multiface(BlockState state) {
        return (state.is(Blocks.GLOW_LICHEN) || state.getBlock() == WEBBING)
                && state.getBlock() instanceof MultifaceBlock;
    }

    static boolean dry(BlockState state) {
        return !state.hasBlockEntity() && state.getFluidState().isEmpty()
                && !state.getOptionalValue(BlockStateProperties.WATERLOGGED).orElse(false);
    }

    static void cleanUnderground(ChunkAccess chunk, Supplier<BlockGetter> region) {
        BlockGetter reader = null;
        OverworldSlice slice = OverworldSlice.UNDERGROUND;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        BlockPos.MutableBlockPos neighbor = new BlockPos.MutableBlockPos();
        int minX = chunk.getPos().getMinBlockX();
        int minZ = chunk.getPos().getMinBlockZ();
        for (int base = slice.targetMinY(); base < slice.targetMaxExclusiveY(); base += 16) {
            LevelChunkSection section = chunk.getSection(chunk.getSectionIndex(base));
            if (section.hasOnlyAir() || !section.maybeHas(DecorationCleanup::multiface)) {
                continue;
            }
            for (int i = 0; i < 4096; i++) {
                int x = i & 15;
                int y = i >> 8;
                int z = (i >> 4) & 15;
                BlockState state = section.getBlockState(x, y, z);
                if (!multiface(state)) {
                    continue;
                }
                if (reader == null) {
                    reader = region.get();
                }
                pos.set(minX + x, base + y, minZ + z);
                BlockState result = prune(reader, pos, neighbor, state, -1);
                if (result != state) {
                    chunk.setBlockState(pos, result, false);
                }
            }
        }
    }

    /** -1 checks all faces. A shell mask restricts removal to faces pointing into actual carved air. */
    static BlockState prune(BlockGetter reader, BlockPos pos, BlockPos.MutableBlockPos neighbor,
            BlockState state, int shellMask) {
        if (!dry(state)) {
            return state;
        }
        boolean kept = false;
        for (Direction face : FACES) {
            if (!MultifaceBlock.hasFace(state, face)) {
                continue;
            }
            neighbor.setWithOffset(pos, face);
            if ((shellMask & (1 << face.ordinal())) == 0 || !known(reader, neighbor)) {
                kept = true;
                continue;
            }
            BlockState support = reader.getBlockState(neighbor);
            if ((shellMask == -1 || support.isAir()) && !MultifaceBlock.canAttachTo(reader, face, neighbor, support)) {
                state = state.setValue(MultifaceBlock.getFaceProperty(face), false);
            } else {
                kept = true;
            }
        }
        return kept ? state : Blocks.AIR.defaultBlockState();
    }

    private static boolean known(BlockGetter reader, BlockPos pos) {
        if (reader.isOutsideBuildHeight(pos)) {
            return false;
        }
        int x = pos.getX() >> 4;
        int z = pos.getZ() >> 4;
        // ProtoChunk masks off the high coordinate bits. Never wrap an edge onto its opposite side.
        return reader instanceof WorldGenRegion region ? region.hasChunk(x, z)
                : reader instanceof ChunkAccess chunk && chunk.getPos().x == x && chunk.getPos().z == z;
    }
}
