package dimblend.experience.compat.cookery;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Containers;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.CampfireBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/**
 * Converts a plain campfire directly beneath a freshly placed cookery steamer into an
 * extinguished {@code dimblend_experience:steamer_campfire}, remembering the original campfire id
 * and dropping any food that was cooking on it.
 */
public final class SteamerCampfireConversion {

    public static boolean shouldConvertBelow(Level level, BlockPos belowPos) {
        if (level == null || belowPos == null) {
            return false;
        }
        BlockState below = level.getBlockState(belowPos);
        return SteamerCampfireRules.shouldConvertBelowCampfire(
                BuiltInRegistries.BLOCK.getKey(below.getBlock()).toString());
    }

    /** Server-side: converts the campfire at {@code steamerPos.below()} if present. */
    public static boolean tryConvertBelow(Level level, BlockPos steamerPos) {
        if (!(level instanceof ServerLevel serverLevel) || steamerPos == null) {
            return false;
        }
        BlockPos belowPos = steamerPos.below();
        BlockState below = serverLevel.getBlockState(belowPos);
        String sourceId = BuiltInRegistries.BLOCK.getKey(below.getBlock()).toString();
        if (!SteamerCampfireRules.shouldConvertBelowCampfire(sourceId)) {
            return false;
        }
        if (serverLevel.getBlockEntity(belowPos) instanceof CampfireBlockEntity campfire) {
            Containers.dropContents(serverLevel, belowPos, campfire.getItems());
        }
        BlockState converted = SteamerCampfireBlocks.STEAMER_CAMPFIRE.get().defaultBlockState()
                .setValue(SteamerCampfireBlock.FACING, below.getValue(BlockStateProperties.HORIZONTAL_FACING))
                .setValue(SteamerCampfireBlock.LIT, Boolean.FALSE)
                .setValue(SteamerCampfireBlock.SMOLDERING, Boolean.FALSE)
                .setValue(SteamerCampfireBlock.HAS_WATER, Boolean.FALSE);
        boolean replaced = serverLevel.setBlockAndUpdate(belowPos, converted);
        if (replaced && serverLevel.getBlockEntity(belowPos) instanceof SteamerCampfireBlockEntity be) {
            be.setSourceCampfireId(sourceId);
        }
        serverLevel.playSound(null, belowPos, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 1.0F, 1.0F);
        serverLevel.sendParticles(ParticleTypes.SMOKE,
                belowPos.getX() + 0.5, belowPos.getY() + 0.7, belowPos.getZ() + 0.5,
                10, 0.3, 0.2, 0.3, 0.02);
        return replaced;
    }

    private SteamerCampfireConversion() {
    }
}