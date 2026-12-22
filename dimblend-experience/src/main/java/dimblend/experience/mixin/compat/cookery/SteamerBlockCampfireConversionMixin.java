package dimblend.experience.mixin.compat.cookery;

import dimblend.experience.compat.cookery.SteamerCampfireConversion;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * When a cookery steamer is placed on top of a plain campfire ({@code minecraft:campfire} only;
 * {@code minecraft:soul_campfire} is excluded), converts the campfire below into an extinguished
 * {@code dimblend_experience:steamer_campfire}.
 */
@Pseudo
@Mixin(targets = "com.github.ysbbbbbb.kaleidoscopecookery.block.kitchen.SteamerBlock", remap = false)
public abstract class SteamerBlockCampfireConversionMixin {

    @Inject(
            method = "setPlacedBy(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;)V",
            at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$convertCampfireBelow(
            Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack, CallbackInfo ci) {
        if (level == null || level.isClientSide) {
            return;
        }
        SteamerCampfireConversion.tryConvertBelow(level, pos);
    }
}