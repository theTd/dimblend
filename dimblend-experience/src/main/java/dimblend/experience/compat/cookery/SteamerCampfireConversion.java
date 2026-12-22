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
 * Converts a plain vanilla campfire into an extinguished
 * {@code dimblend_experience:steamer_campfire} when a cookery stockpot is used on it, remembering
 * the original campfire id and dropping any food that was cooking on it.
 */
public final class SteamerCampfireConversion {

    /** Server-side: converts the plain campfire at {@code campfirePos} if present. */
    public static boolean tryConvertAt(Level level, BlockPos campfirePos) {
        if (!(level instanceof ServerLevel serverLevel) || campfirePos == null) {
            return false;
        }
        BlockState below = serverLevel.getBlockState(campfirePos);
        String sourceId = BuiltInRegistries.BLOCK.getKey(below.getBlock()).toString();
        if (!CookwareHeatRules.isPlainCampfire(sourceId)) {
            return false;
        }
        boolean wasLit = below.hasProperty(BlockStateProperties.LIT)
                && below.getValue(BlockStateProperties.LIT);
        if (serverLevel.getBlockEntity(campfirePos) instanceof CampfireBlockEntity campfire) {
            Containers.dropContents(serverLevel, campfirePos, campfire.getItems());
        }
        BlockState converted = SteamerCampfireBlocks.STEAMER_CAMPFIRE.get().defaultBlockState()
                .setValue(SteamerCampfireBlock.FACING, below.getValue(BlockStateProperties.HORIZONTAL_FACING))
                .setValue(SteamerCampfireBlock.LIT, Boolean.FALSE)
                .setValue(SteamerCampfireBlock.SMOLDERING, Boolean.FALSE)
                .setValue(SteamerCampfireBlock.HAS_WATER, Boolean.FALSE);
        boolean replaced = serverLevel.setBlockAndUpdate(campfirePos, converted);
        if (replaced && serverLevel.getBlockEntity(campfirePos) instanceof SteamerCampfireBlockEntity be) {
            be.setSourceCampfireId(sourceId);
        }
        serverLevel.playSound(null, campfirePos, SoundEvents.METAL_PLACE, SoundSource.BLOCKS, 0.9F, 1.0F);
        serverLevel.playSound(null, campfirePos, SoundEvents.WOOD_PLACE, SoundSource.BLOCKS, 1.0F, 0.85F);
        if (wasLit) {
            serverLevel.playSound(null, campfirePos, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 1.0F, 1.0F);
            serverLevel.sendParticles(ParticleTypes.SMOKE,
                    campfirePos.getX() + 0.5, campfirePos.getY() + 0.7, campfirePos.getZ() + 0.5,
                    10, 0.3, 0.2, 0.3, 0.02);
        } else {
            serverLevel.playSound(null, campfirePos, SoundEvents.LANTERN_PLACE, SoundSource.BLOCKS, 0.9F, 1.0F);
        }
        return replaced;
    }

    private SteamerCampfireConversion() {
    }
}