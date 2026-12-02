package dimblend.experience.mixin.compat.tacz;

import java.util.List;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dimblend.experience.compat.gunsmith.GunsmithAccess;
import dimblend.experience.compat.tacz.ammomod.AmmoModAccess;
import dimblend.experience.compat.tacz.ammomod.AmmoModStorage;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.Coerce;

import dimblend.experience.compat.tacz.ammomod.AmmoModRules;
import dimblend.experience.compat.tacz.ammomod.client.AmmoModTooltipSupport;

/**
 * 弹种物品 Tooltip 的两处修补（<b>构造器 TAIL</b> 注入，保证排在 taczaddon 的重建之后）：
 *
 * <ol>
 *   <li>删掉 {@code tooltip.tacz.attachment.extended_mag_level_1/2/3} 三行——弹种本来就不看
 *       弹药容量，留着三行「弹药容量 I」只会误导；真扩容弹匣不受影响。</li>
 *   <li>「适用枪械」列表重建：TaCZ 用 {@code IGun#allowAttachment} 过滤，而它已被封死，
 *       结果会对 5 个弹种恒空。这里改用 {@code AllowAttachmentTagMatcher#match} 重算。</li>
 * </ol>
 */
@Pseudo
@Mixin(targets = "com.tacz.guns.client.tooltip.ClientAttachmentItemTooltip", priority = 1100, remap = false)
public abstract class AmmoModClientAttachmentTooltipMixin {

    @Shadow
    @Final
    private ResourceLocation attachmentId;

    @Shadow
    @Final
    private List<Component> components;

    @Inject(
            method = "<init>(Lcom/tacz/guns/inventory/tooltip/AttachmentItemTooltip;)V",
            at = @At("TAIL"),
            require = 1,
            allow = 1)
    private void dimblend$stripCapacityTooltipLines(@Coerce Object tooltip,
            CallbackInfo ci) {
        AmmoModTooltipSupport.stripCapacityLines(this.components, dimblend$attachmentIdString());
    }

    @WrapOperation(method = "lambda$getAllAllowGuns$0(Lnet/minecraft/world/item/ItemStack;Ljava/util/List;Ljava/util/Map$Entry;)V",
            at = @At(value = "INVOKE",
                    target = "Lcom/tacz/guns/api/item/IGun;allowAttachment(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemStack;)Z"),
            require = 1, allow = 1)
    private static boolean dimblend$allowGunsForAmmoMod(@Coerce Object gun, ItemStack gunStack,
            ItemStack attachment, Operation<Boolean> original) {
        ResourceLocation id = AmmoModStorage.attachmentId(attachment);
        if (id != null && AmmoModRules.isAmmoModId(id.toString())) {
            return AmmoModAccess.gunAllows(GunsmithAccess.gunId(gunStack), id);
        }
        return original.call(gun, gunStack, attachment);
    }

    private String dimblend$attachmentIdString() {
        return this.attachmentId == null ? null : this.attachmentId.toString();
    }
}
