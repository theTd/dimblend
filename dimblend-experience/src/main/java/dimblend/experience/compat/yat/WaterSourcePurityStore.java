package dimblend.experience.compat.yat;

import dev.minhnh.yetanotherthirst.core.thirst.ThirstConfig;
import dimblend.experience.compat.sable.SableWaterClear;
import dimblend.experience.compat.sable.SableWorldPosition;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;

/** Only called from YAT-gated paths. No ownership changes or chunk loads on reads. */
public final class WaterSourcePurityStore {
    public static boolean source(FluidState fluid) {
        return fluid.isSource() && fluid.getType().isSame(Fluids.WATER);
    }

    public static int altitude(int y) {
        return FlowingWaterPurityRules.sourcePurityAtY(y, ThirstConfig.MOUNTAINS_Y, ThirstConfig.CAVES_Y);
    }

    private static int key(BlockPos pos) {
        return WaterSourceOverrides.key(pos.getX(), pos.getY(), pos.getZ());
    }

    private static WaterSourceOverrides entries(ChunkAccess chunk) {
        var existing = chunk.getExistingDataOrNull(WaterSourceAttachments.SOURCES.get());
        return existing == null ? WaterSourceOverrides.EMPTY : existing;
    }

    public static int effective(Level level, BlockPos pos) {
        return effective(level, level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4), pos);
    }

    static int effective(Level level, LevelChunk chunk, BlockPos pos) {
        if (SableWaterClear.isInSablePlot(level, pos)) {
            return altitude(SableWorldPosition.projectBlock(level, pos).getY());
        }
        int stored = chunk == null ? WaterSourceOverrides.ABSENT : entries(chunk).get(key(pos));
        return stored < 0 ? altitude(pos.getY()) : stored;
    }

    public static int lockedSource(Level level, BlockPos pos) {
        if (level == null || pos == null) return WaterSourceOverrides.ABSENT;
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null || !source(chunk.getFluidState(pos)) || SableWaterClear.isInSablePlot(level, pos)) {
            return WaterSourceOverrides.ABSENT;
        }
        return entries(chunk).get(key(pos));
    }

    public static void changed(LevelChunk chunk, BlockPos pos, BlockState before, BlockState after) {
        boolean now = source(after.getFluidState());
        if (now == source(before.getFluidState())) return;
        Level level = chunk.getLevel();
        if (level.isClientSide) return;
        int grade = now ? WaterConversion.consume(level, pos) : WaterSourceOverrides.ABSENT;
        set(chunk, pos, grade);
    }

    public static void set(LevelChunk chunk, BlockPos pos, int grade) {
        if (chunk.getLevel().isClientSide || SableWaterClear.isInSablePlot(chunk.getLevel(), pos)) return;
        WaterSourceOverrides old = entries(chunk);
        if (grade < 0 && old.isEmpty()) return;
        var updated = old.with(key(pos), grade >= 0 && grade == altitude(pos.getY())
                ? WaterSourceOverrides.ABSENT : grade);
        // ChunkAccess.setData marks unsaved and AttachmentHolder.AsField calls LevelChunk.syncData.
        // Send an explicit empty snapshot on last removal: removeData would bypass Sync.read.
        if (updated != old) chunk.setData(WaterSourceAttachments.SOURCES.get(), updated);
    }

    private WaterSourcePurityStore() {}
}
