package dimblend.experience.mixin.compat.tavern;

import com.github.ysbbbbbb.kaleidoscopetavern.block.mixology.ShakerBlock;
import com.github.ysbbbbbb.kaleidoscopetavern.blockentity.mixology.ShakerBlockEntity;
import dimblend.experience.compat.tavern.ShakerPotionRules;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.items.ItemStackHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = ShakerBlock.class, remap = false)
public abstract class ShakerBlockPlacementMixin {
    @Inject(method = "setPlacedBy(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;"
            + "Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/entity/LivingEntity;"
            + "Lnet/minecraft/world/item/ItemStack;)V", at = @At("TAIL"), remap = false, require = 1, allow = 1)
    private void dimblend$removePlacedPotions(Level level, BlockPos pos, BlockState state,
            LivingEntity placer, ItemStack stack, CallbackInfo ci) {
        if (level.isClientSide() || !(level.getBlockEntity(pos) instanceof ShakerBlockEntity shaker)) {
            return;
        }
        // Inspect the placed inventory after both BlockItem's block-entity data and Tavern's container copy.
        ItemStackHandler storage = shaker.getStorage();
        boolean changed = false;
        for (int slot = 0; slot < storage.getSlots(); slot++) {
            if (ShakerPotionRules.isBlockedPotion(storage.getStackInSlot(slot))) {
                storage.setStackInSlot(slot, ItemStack.EMPTY);
                changed = true;
            }
        }
        if (changed) {
            shaker.refresh();
        }
    }
}
