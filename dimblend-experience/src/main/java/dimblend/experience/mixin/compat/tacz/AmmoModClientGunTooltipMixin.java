package dimblend.experience.mixin.compat.tacz;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

import dimblend.experience.compat.tacz.ammomod.AmmoModRules;
import dimblend.experience.compat.tacz.ammomod.AmmoModStorage;

/**
 * <b>枪械 Tooltip 的「独头弹」判定改用有效弹种</b>。
 *
 * <p>{@code ClientGunTooltip#getText} 里唯一一次 {@code IGun#getAttachmentId(gun, EXTENDED_MAG)}
 * 只用来算 {@code hasSlugInstalled = matchTag(SLUGS, id)}，进而决定是否把弹丸数显示成 1。
 * 弹种搬进独立键后这里恒为空，霰弹枪装独头/高爆会显示成「多弹丸」。</p>
 *
 * <p>用 {@code @ModifyExpressionValue} 只改这一处调用的返回值（不碰接收者，所以不需要 Coerce）：
 * 有弹种时返回弹种 id，没有时原样返回。</p>
 */
@Pseudo
@Mixin(targets = "com.tacz.guns.client.tooltip.ClientGunTooltip", remap = false)
public abstract class AmmoModClientGunTooltipMixin {

    @Shadow
    @Final
    private ItemStack gun;

    @ModifyExpressionValue(
            method = "getText",
            at = @At(value = "INVOKE",
                    target = "Lcom/tacz/guns/api/item/IGun;getAttachmentId(Lnet/minecraft/world/item/ItemStack;Lcom/tacz/guns/api/item/attachment/AttachmentType;)Lnet/minecraft/resources/ResourceLocation;"),
            require = 1,
            allow = 1)
    private ResourceLocation dimblend$slugLookupId(ResourceLocation original) {
        String ammoModId = AmmoModStorage.effectiveIdString(this.gun);
        if (!AmmoModRules.isAmmoModId(ammoModId)) {
            return original;
        }
        ResourceLocation id = ResourceLocation.tryParse(ammoModId);
        return id == null ? original : id;
    }
}
