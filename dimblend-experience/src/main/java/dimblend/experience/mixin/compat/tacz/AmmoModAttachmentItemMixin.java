package dimblend.experience.mixin.compat.tacz;

import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import dimblend.experience.compat.tacz.ammomod.AmmoModRules;
import dimblend.experience.compat.tacz.ammomod.AmmoModStorage;

/**
 * <b>弹种耐久 750（原扩容弹匣 1500 的一半）</b>。
 *
 * <p>{@code getMaxDamage(ItemStack)} 这个方法本身是 gundb {@code AttachmentItemMixin} 并进
 * {@code AttachmentItem} 的（TaCZ 原类没有），所以这里必须是 <b>priority 1100</b>、在 gundb 1000
 * 之后应用；gundb 缺席时整个 mixin 由插件按类在场性跳过。</p>
 *
 * <p>只改 5 个弹种；其他配件（含真扩容弹匣）继续返回 gundb 的 1500。</p>
 */
@Pseudo
@Mixin(targets = "com.tacz.guns.item.AttachmentItem", priority = 1100, remap = false)
public abstract class AmmoModAttachmentItemMixin {

    @Inject(method = "getMaxDamage(Lnet/minecraft/world/item/ItemStack;)I",
            at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$ammoModMaxDurability(ItemStack stack, CallbackInfoReturnable<Integer> cir) {
        if (AmmoModRules.isAmmoModId(AmmoModStorage.attachmentIdString(stack))) {
            cir.setReturnValue(AmmoModRules.MAX_DURABILITY);
        }
    }
}
