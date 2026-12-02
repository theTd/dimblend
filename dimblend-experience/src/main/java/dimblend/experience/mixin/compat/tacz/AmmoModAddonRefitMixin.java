package dimblend.experience.mixin.compat.tacz;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dimblend.experience.compat.tacz.ammomod.AmmoModStorage;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;

@Pseudo
@Mixin(targets = "com.mafuyu404.taczaddon.common.AttachmentRefitService", remap = false)
public abstract class AmmoModAddonRefitMixin {

    @WrapOperation(method = "install(Lnet/minecraft/server/level/ServerPlayer;IILnet/minecraft/resources/ResourceLocation;)Lcom/mafuyu404/taczaddon/common/AttachmentRefitService$InstallResult;",
            at = @At(value = "INVOKE",
                    target = "Lcom/tacz/guns/api/item/IGun;getAttachment(Lnet/minecraft/core/HolderLookup$Provider;Lnet/minecraft/world/item/ItemStack;Lcom/tacz/guns/api/item/attachment/AttachmentType;)Lnet/minecraft/world/item/ItemStack;"),
            require = 1, allow = 1)
    private static ItemStack dimblend$moveLegacyBeforeReadingOldMag(@Coerce Object gun, HolderLookup.Provider lookup,
            ItemStack gunStack, @Coerce Object type, Operation<ItemStack> original) {
        AmmoModStorage.moveLegacyBeforeMagInstall(gunStack, type);
        return original.call(gun, lookup, gunStack, type);
    }
}
