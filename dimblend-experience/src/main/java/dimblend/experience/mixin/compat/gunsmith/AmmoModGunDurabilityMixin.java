package dimblend.experience.mixin.compat.gunsmith;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

import dimblend.experience.compat.tacz.ammomod.AmmoModRules;
import dimblend.experience.compat.tacz.ammomod.AmmoModStorage;

/** Exclude legacy ammo mods from gundb wear and low-durability property decay. */
@Pseudo
@Mixin(targets = "mod.cdv.gdb.GunDurability", priority = 900, remap = false)
public abstract class AmmoModGunDurabilityMixin {

    private static final String FIRE_EVENT =
            "fireEvent(Lcom/tacz/guns/api/event/common/GunFireEvent;)V";
    private static final String PROPERTY_EVENT =
            "attachmentPropertyEvent(Lcom/tacz/guns/api/event/common/AttachmentPropertyEvent;)V";

    @WrapOperation(
            method = FIRE_EVENT,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;isEmpty()Z"),
            require = 2,
            allow = 2)
    private static boolean dimblend$hideLegacyAmmoModFromFireLoop(ItemStack stack, Operation<Boolean> original) {
        return dimblend$hiddenFromGundb(stack, original);
    }

    @WrapOperation(
            method = PROPERTY_EVENT,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;isEmpty()Z"),
            require = 1,
            allow = 1)
    private static boolean dimblend$hideLegacyAmmoModFromPropertyEvent(ItemStack stack, Operation<Boolean> original) {
        return dimblend$hiddenFromGundb(stack, original);
    }

    private static boolean dimblend$hiddenFromGundb(ItemStack stack, Operation<Boolean> original) {
        if (AmmoModRules.shouldHideFromMagSlot(AmmoModStorage.attachmentIdString(stack))) {
            return true;
        }
        return original.call(stack);
    }
}
