package dimblend.experience.mixin.compat.tacz;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import dimblend.experience.compat.tacz.ammomod.AmmoModRules;
import dimblend.experience.compat.tacz.ammomod.AmmoModStorage;

/**
 * <b>旧键里的弹种不再占用原版「扩容弹匣」槽位</b>：重装界面第 6 个槽位（{@code EXTENDED_MAG}）
 * 对旧存档里的弹种显示成空槽，也不再给它配「卸载」小按钮。
 *
 * <p>弹种只认最左端新加的「弹种」槽；两个槽都显示同一件会让玩家以为装了两份。</p>
 */
@Pseudo
@Mixin(targets = "com.tacz.guns.client.gui.components.refit.GunAttachmentSlot", remap = false)
public abstract class AmmoModGunAttachmentSlotMixin {

    @Inject(method = "getAttachmentItem()Lnet/minecraft/world/item/ItemStack;",
            at = @At("TAIL"), cancellable = true, require = 1, allow = 1)
    private void dimblend$hideLegacyAmmoModSlotItem(CallbackInfoReturnable<ItemStack> cir) {
        if (AmmoModRules.shouldHideFromMagSlot(AmmoModStorage.attachmentIdString(cir.getReturnValue()))) {
            cir.setReturnValue(ItemStack.EMPTY);
        }
    }

    @WrapOperation(
            method = "renderWidget(Lnet/minecraft/client/gui/GuiGraphics;IIF)V",
            at = @At(value = "INVOKE",
                    target = "Lcom/tacz/guns/api/item/IGun;getAttachment(Lnet/minecraft/core/HolderLookup$Provider;Lnet/minecraft/world/item/ItemStack;Lcom/tacz/guns/api/item/attachment/AttachmentType;)Lnet/minecraft/world/item/ItemStack;"),
            require = 1,
            allow = 1)
    private ItemStack dimblend$hideLegacyAmmoModSlotIcon(@Coerce Object gun, HolderLookup.Provider lookup,
            ItemStack gunStack, @Coerce Object type, Operation<ItemStack> original) {
        ItemStack attachment = original.call(gun, lookup, gunStack, type);
        return AmmoModStorage.isAmmoMod(attachment) ? ItemStack.EMPTY : attachment;
    }
}
