package dimblend.experience.mixin.compat.creatorsword;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dimblend.experience.compat.creatorsword.SturdyEnchantmentClamp;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(targets = "neoforge.com.cursee.disenchanting_table.core.world.inventory.DisenchantingMenu", remap = false)
public abstract class SturdyManualDisenchantingMixin {
    @Shadow @Final private Player playerReference;

    @ModifyExpressionValue(method = "createResult", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/Container;getItem(I)Lnet/minecraft/world/item/ItemStack;", ordinal = 0),
            require = 1, allow = 1)
    private ItemStack dimblend$normalizeDisenchantingInput(ItemStack input) {
        // Work on a copy while the menu calculates its result to avoid re-entering createResult.
        ItemStack normalized = input.copy();
        SturdyEnchantmentClamp.clampForDisenchantment(normalized, playerReference.registryAccess());
        return normalized;
    }
}
