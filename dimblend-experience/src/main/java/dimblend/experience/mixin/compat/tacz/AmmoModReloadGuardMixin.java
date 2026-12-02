package dimblend.experience.mixin.compat.tacz;

import dimblend.experience.compat.gunsmith.GunsmithAccess;
import dimblend.experience.compat.tacz.ammomod.AmmoModStorage;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** TaCZ 普通弹匣读取统一隐藏旧弹种，涵盖 gundb 换弹和两套普通卸载入口。 */
@Pseudo
@Mixin(targets = "com.tacz.guns.api.item.nbt.GunItemDataAccessor", remap = false)
public interface AmmoModReloadGuardMixin {

    @Inject(method = "getAttachment(Lnet/minecraft/core/HolderLookup$Provider;Lnet/minecraft/world/item/ItemStack;Lcom/tacz/guns/api/item/attachment/AttachmentType;)Lnet/minecraft/world/item/ItemStack;",
            at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$hideLegacyAmmoMod(HolderLookup.Provider lookup, ItemStack gun,
            @Coerce Object type, CallbackInfoReturnable<ItemStack> cir) {
        if (GunsmithAccess.isExtendedMag(type) && AmmoModStorage.isLegacyMagSlot(gun)) {
            cir.setReturnValue(ItemStack.EMPTY);
        }
    }
}
