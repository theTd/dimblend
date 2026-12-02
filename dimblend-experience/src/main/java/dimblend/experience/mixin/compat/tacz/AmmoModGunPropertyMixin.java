package dimblend.experience.mixin.compat.tacz;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import dimblend.experience.compat.tacz.ammomod.AmmoModAccess;
import dimblend.experience.compat.tacz.ammomod.AmmoModRules;
import dimblend.experience.compat.tacz.ammomod.AmmoModStorage;

/**
 * <b>霰弹枪装独头/高爆时按单发弹丸结算</b>。
 *
 * <p>{@code DefaultPropertyModification#modify} 原本只看 {@code EXTENDED_MAG} 槽里的
 * {@code AttachmentId} 是否命中 {@code tacz:intrinsic/slug}。弹种搬进独立键后那里恒为空，
 * 于是 {@code bullet_amount} 一直等于霰弹枪本体的多弹丸值——HE 会在一次开火里叠出好几发爆裂。
 * 这里在 HEAD 用「有效弹种（独立键优先，回退旧键）」重算，命中 slug tag 就直接返回 1。</p>
 *
 * <p>只接管 {@code bullet_amount}；命中不了 slug tag 时原样放行，真扩容弹匣的容量照常生效。</p>
 */
@Pseudo
@Mixin(targets = "com.tacz.guns.item.ModernKineticGunItem$DefaultPropertyModification", remap = false)
public abstract class AmmoModGunPropertyMixin {

    @Inject(
            method = "modify(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/LivingEntity;Lcom/tacz/guns/resource/index/CommonGunIndex;Ljava/lang/String;Ljava/lang/Object;)Ljava/lang/Object;",
            at = @At("HEAD"),
            cancellable = true,
            require = 1,
            allow = 1)
    private void dimblend$slugSingleProjectile(
            ItemStack gunItem, LivingEntity shooter, @Coerce Object gunIndex, String id, Object original,
            CallbackInfoReturnable<Object> cir) {
        if (!AmmoModRules.PROPERTY_BULLET_AMOUNT.equals(id)) {
            return;
        }
        String ammoModId = AmmoModStorage.effectiveIdString(gunItem);
        if (!AmmoModRules.isAmmoModId(ammoModId)) {
            return;
        }
        ResourceLocation attachId = ResourceLocation.tryParse(ammoModId);
        ResourceLocation slugTag = ResourceLocation.tryParse(AmmoModRules.SLUG_TAG);
        if (AmmoModRules.shouldCollapseToSingleProjectile(ammoModId,
                AmmoModAccess.matchesTag(slugTag, attachId))) {
            cir.setReturnValue(Integer.valueOf(1));
        }
    }
}
