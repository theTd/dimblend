package dimblend.worldgen;

import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;

/** Runs under the same generator lock as shaft planning, before the center is marked finished. */
final class RegionStartLavaClearer {
    private RegionStartLavaClearer() { }

    static void finish(ChunkAccess origin, Map<Long, ChunkAccess> chunks, RegionStartLavaPlan area) {
        // An outside chunk can have a seal to apply without intersecting the clearance itself.
        for (long packed : CorridorLavaOriginals.lavaSeals(origin)) {
            BlockPos pos = BlockPos.of(packed);
            if (origin.getPos().equals(new ChunkPos(pos)) && !origin.isOutsideBuildHeight(pos)
                    && !area.boundaryColumn().test(pos.getX())) sealOuter(origin, pos);
        }
        ChunkPos center = origin.getPos();
        if (!area.intersectsChunk(center.getMinBlockX(), center.getMinBlockZ())) return;
        origin.findBlocks(RegionStartLavaClearer::liquidLava, (pos, state) -> {
            if (!area.contains(pos.getX(), pos.getY(), pos.getZ())) return;
            boolean sealInside = false;
            for (Direction side : Direction.Plane.HORIZONTAL) {
                int x = pos.getX() + side.getStepX();
                int z = pos.getZ() + side.getStepZ();
                if (area.containsColumn(x, z)) continue;
                BlockPos outer = new BlockPos(x, pos.getY(), z);
                ChunkAccess neighbor = chunks.get(ChunkPos.asLong(x >> 4, z >> 4));
                if (neighbor == null) continue;
                boolean writable = CorridorLavaSources.awaitingFinish(neighbor) && !area.boundaryColumn().test(x);
                BlockState outside = writable ? CorridorLavaOriginals.state(neighbor, outer) : neighbor.getBlockState(outer);
                switch (RegionStartLavaPlan.seal(outside.getFluidState().is(FluidTags.LAVA), outside.liquid(), writable)) {
                    case INNER -> sealInside = true;
                    case OUTER -> {
                        if (neighbor == origin) sealOuter(origin, outer);
                        else CorridorLavaOriginals.requestLavaSeal(neighbor, outer);
                    }
                }
            }
            replace(origin, pos, sealInside ? Blocks.RED_STAINED_GLASS.defaultBlockState() : Blocks.AIR.defaultBlockState());
        });
    }

    static boolean liquidLava(BlockState state) {
        return state.liquid() && state.getFluidState().is(FluidTags.LAVA);
    }

    private static void sealOuter(ChunkAccess origin, BlockPos pos) {
        // A shaft can have cleared this same lava during the legacy pass. The seal wins there,
        // but a solid block must never be replaced (including a solid carrying a modded fluid).
        BlockState current = origin.getBlockState(pos);
        if (liquidLava(current) || current.isAir()) {
            replace(origin, pos, Blocks.RED_STAINED_GLASS.defaultBlockState());
        }
    }

    private static void replace(ChunkAccess origin, BlockPos pos, BlockState replacement) {
        if (origin.getBlockState(pos).hasBlockEntity()) origin.removeBlockEntity(pos);
        origin.setBlockState(pos, replacement, false);
        origin.setUnsaved(true);
    }
}
