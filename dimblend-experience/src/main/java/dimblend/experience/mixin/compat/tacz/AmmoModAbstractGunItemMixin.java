package dimblend.experience.mixin.compat.tacz;

import dimblend.experience.compat.tacz.ammomod.AmmoModRules;
import dimblend.experience.compat.tacz.ammomod.AmmoModStorage;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * <b>「弹种」槽不能出现在任何普通配件槽</b>：把 5 个弹种从 TaCZ 的配件安装入口上一刀封死。
 *
 * <p>改动点只有一个 {@code AbstractGunItem#allowAttachment}，但它的下游覆盖：原版重装界面槽位与
 * 背包候选、{@code installAttachment}（及其派生的 {@code IGun#installAttachment}）、
 * taczaddon 的 {@code AttachmentRefitService}/{@code LiberateAttachment}、
 * 以及 {@code ClientAttachmentItemTooltip#getAllAllowGuns}。
 * 弹种自己的装配走 {@code AmmoModServerActions}，完全不经过这里。</p>
 *
 * <p>taCZaddon 的 {@code AbstractGunItemMixin} 借同一个方法做 tag 放行，本 mixin 在 HEAD 直接
 * 返回 {@code false}，所以那条放行也一并失效（弹种永远不会经由普通槽进入枪械）。</p>
 */
@Pseudo
@Mixin(targets = "com.tacz.guns.api.item.gun.AbstractGunItem", remap = false)
public abstract class AmmoModAbstractGunItemMixin {

    @Inject(
            method = "allowAttachment(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemStack;)Z",
            at = @At("HEAD"),
            cancellable = true,
            require = 1,
            allow = 1)
    private void dimblend$blockAmmoModInNormalSlots(
            ItemStack gun, ItemStack attachment, CallbackInfoReturnable<Boolean> cir) {
        if (AmmoModRules.isAmmoModId(AmmoModStorage.attachmentIdString(attachment))) {
            cir.setReturnValue(false);
        }
    }
}
