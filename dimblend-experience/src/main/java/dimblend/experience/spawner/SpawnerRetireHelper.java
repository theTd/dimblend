package dimblend.experience.spawner;

import javax.annotation.Nullable;

import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.slf4j.Logger;

public final class SpawnerRetireHelper {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** burstPlayed includes a burst played on any previous attempt. */
    public record Result(boolean removed, boolean burstPlayed) {
    }

    public static Result retireBlockSpawner(ServerLevel level, BlockPos tickPos,
                                            @Nullable BlockEntity blockOwner, boolean burstAlreadyPlayed) {
        ServerLevel targetLevel = blockOwner != null && blockOwner.getLevel() instanceof ServerLevel ownerLevel
                ? ownerLevel : level;
        BlockPos ownerPos = blockOwner == null ? null : blockOwner.getBlockPos();
        ServerBlockRemovalOps ownerOps = new ServerBlockRemovalOps(targetLevel, tickPos, ownerPos);
        // The tick position belongs to the world that supplied it.
        ServerBlockRemovalOps tickOps = targetLevel == level
                ? ownerOps : new ServerBlockRemovalOps(level, tickPos, ownerPos);
        return retireBlockSpawner(ownerOps, tickOps, tickPos, ownerPos, burstAlreadyPlayed);
    }

    public static Result retireEntitySpawner(ServerLevel level, BlockPos fallbackPos, Entity entity,
                                             boolean burstAlreadyPlayed) {
        if (entity.isRemoved()) {
            return new Result(true, burstAlreadyPlayed);
        }
        BlockPos entityPos = entity.blockPosition();
        BlockPos where = entityPos == null ? fallbackPos : entityPos;
        boolean burstPlayed = burstAlreadyPlayed || playBurst(level, where);
        Block.popResource(level, where, new ItemStack(Items.MINECART));
        entity.discard();
        return new Result(entity.isRemoved(), burstPlayed);
    }

    static <S, B> Result retireBlockSpawner(BlockRemovalOps<S, B> ownerOps, BlockRemovalOps<S, B> tickOps,
                                           BlockPos tickPos,
                                           @Nullable BlockPos ownerPos, boolean burstAlreadyPlayed) {
        BlockRemovalOps<S, B> burstOps = tickOps;
        BlockPos burstPos = tickPos;
        boolean removed = true;
        if (ownerPos != null && (ownerOps != tickOps || !ownerPos.equals(tickPos))) {
            S before = ownerOps.state(ownerPos);
            if (!ownerOps.isAir(before)) {
                removed = removeBlockSpawner(ownerOps, ownerPos, before, ownerOps.blockEntity(ownerPos));
                if (removed) {
                    burstOps = ownerOps;
                    burstPos = ownerPos;
                }
            }
        }

        S before = tickOps.state(tickPos);
        B beforeEntity = tickOps.blockEntity(tickPos);
        if (!tickOps.isAir(before) || beforeEntity != null) {
            // Always attempt both positions, even when the owner position could not be cleared.
            removed = removeBlockSpawner(tickOps, tickPos, before, beforeEntity) && removed;
        }
        return new Result(removed, burstAlreadyPlayed || burstOps.playBurst(burstPos));
    }

    private static <S, B> boolean removeBlockSpawner(BlockRemovalOps<S, B> ops, BlockPos pos,
                                                     S before, @Nullable B beforeEntity) {
        boolean destroyed = ops.destroy(pos);
        S after = ops.state(pos);
        B remainingEntity = ops.blockEntity(pos);
        Boolean forced = null;
        if (!destroyed || remainingEntity != null || (!ops.isAir(after) && ops.sameBlock(before, after))) {
            ops.removeBlockEntity(pos);
            forced = ops.setAir(pos);
            after = ops.state(pos);
            ops.sendBlockUpdated(pos, before, after);
            if (!ops.isAir(ops.state(pos))) {
                ops.removeBlock(pos);
                ops.sendBlockUpdated(pos, before, ops.state(pos));
            }
        }
        S finalState = ops.state(pos);
        remainingEntity = ops.blockEntity(pos);
        if (!ops.isAir(finalState) || remainingEntity != null) {
            ops.removalFailed(pos, before, finalState, beforeEntity, remainingEntity, destroyed, forced);
            return false;
        }
        return true;
    }

    private static boolean playBurst(ServerLevel level, BlockPos pos) {
        if (!level.isLoaded(pos)) {
            return false;
        }
        TotemBurst.play(level, pos);
        return true;
    }

    interface BlockRemovalOps<S, B> {
        S state(BlockPos pos);
        boolean isAir(S state);
        boolean sameBlock(S before, S after);
        @Nullable B blockEntity(BlockPos pos);
        boolean destroy(BlockPos pos);
        void removeBlockEntity(BlockPos pos);
        boolean setAir(BlockPos pos);
        void sendBlockUpdated(BlockPos pos, S before, S after);
        void removeBlock(BlockPos pos);
        boolean playBurst(BlockPos pos);
        void removalFailed(BlockPos pos, S before, S after, @Nullable B beforeEntity,
                           @Nullable B remainingEntity, boolean destroyed, @Nullable Boolean forced);
    }

    private record ServerBlockRemovalOps(ServerLevel level, BlockPos tickPos, @Nullable BlockPos ownerPos)
            implements BlockRemovalOps<BlockState, BlockEntity> {
        @Override
        public BlockState state(BlockPos pos) {
            return level.getBlockState(pos);
        }

        @Override
        public boolean isAir(BlockState state) {
            return state.isAir();
        }

        @Override
        public boolean sameBlock(BlockState before, BlockState after) {
            return after.is(before.getBlock());
        }

        @Override
        @Nullable
        public BlockEntity blockEntity(BlockPos pos) {
            // The chunk's CHECK lookup avoids creating a fresh spawner after removing its block entity.
            return level.isOutsideBuildHeight(pos) ? null : level.getChunkAt(pos).getBlockEntity(pos);
        }

        @Override
        public boolean destroy(BlockPos pos) {
            return level.destroyBlock(pos, false);
        }

        @Override
        public void removeBlockEntity(BlockPos pos) {
            level.removeBlockEntity(pos);
        }

        @Override
        public boolean setAir(BlockPos pos) {
            return level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        }

        @Override
        public void sendBlockUpdated(BlockPos pos, BlockState before, BlockState after) {
            level.sendBlockUpdated(pos, before, after, Block.UPDATE_ALL);
        }

        @Override
        public void removeBlock(BlockPos pos) {
            level.removeBlock(pos, false);
        }

        @Override
        public boolean playBurst(BlockPos pos) {
            return SpawnerRetireHelper.playBurst(level, pos);
        }

        @Override
        public void removalFailed(BlockPos pos, BlockState before, BlockState after,
                                  @Nullable BlockEntity beforeEntity, @Nullable BlockEntity remainingEntity,
                                  boolean destroyed, @Nullable Boolean forced) {
            BlockEntity diagnosticEntity = remainingEntity == null ? beforeEntity : remainingEntity;
            LOGGER.warn("Spawner retirement failed in {} at {} (tickPos={}, ownerPos={}, beforeState={}, "
                            + "finalState={}, blockEntity={}, destroyed={}, forced={})",
                    level.dimension().location(), pos, tickPos, ownerPos, before, after,
                    diagnosticEntity == null ? "none" : diagnosticEntity.getClass().getName(), destroyed, forced);

            // Retain the same spawner and its retirement state so its ticker can retry.
            if (remainingEntity == null && beforeEntity != null && sameBlock(before, after)
                    && after.hasBlockEntity() && beforeEntity.getType().isValid(after)) {
                level.setBlockEntity(beforeEntity);
            }
        }
    }

    private SpawnerRetireHelper() {
    }
}
