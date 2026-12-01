package dimblend.experience.mixin.compat.sophisticated;

import dimblend.experience.compat.sophisticated.AnvilUpgradeItemRules;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "net.p3pp3rf1y.sophisticatedbackpacks.upgrades.anvil.AnvilUpgradeContainer$PersistableAnvilMenu$1",
        remap = false)
public abstract class AnvilUpgradeInputSlotMixin {

    @Inject(
            method = "mayPlace(Lnet/minecraft/world/item/ItemStack;)Z",
            at = @At("HEAD"),
            cancellable = true,
            remap = false,
            require = 1,
            allow = 1)
    private void dimblend$rejectEnchantedBooks(ItemStack stack, CallbackInfoReturnable<Boolean> cir) {
        if (!AnvilUpgradeItemRules.isAllowedInAnvilInput(stack)) {
            cir.setReturnValue(false);
        }
    }
}
