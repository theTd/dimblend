package dimblend.blocks.compat;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jetbrains.annotations.Nullable;

/** Looks up a live target without requesting a chunk load. */
public final class BlockInteractionTarget {
    private BlockInteractionTarget() {
    }

    @Nullable
    public static BlockEntity loadedBlockEntity(ServerLevel level, BlockPos pos) {
        if (!level.isLoaded(pos)) {
            return null;
        }
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        return chunk == null ? null : chunk.getBlockEntity(pos);
    }

    public static boolean canUse(@Nullable Player player, BlockEntity target) {
        return player != null && target.getLevel() instanceof ServerLevel level
                && player.level() == level
                && player.isAlive() && !player.isSpectator()
                && player.canInteractWithBlock(target.getBlockPos(), 0)
                && loadedBlockEntity(level, target.getBlockPos()) == target;
    }
}
