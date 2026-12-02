package dimblend.experience.mixin.compat.tacz;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

import dimblend.experience.compat.tacz.ammomod.AmmoModRules;
import dimblend.experience.compat.tacz.ammomod.AmmoModStorage;

/**
 * <b>旧键里的弹种不再出现在枪模型的弹匣槽</b>。
 *
 * <p>{@code BedrockGunModel#render} 会对每个 {@code AttachmentType} 调 {@code getAttachment}，
 * 读到东西就塞进 {@code currentAttachmentItem} 并（对 {@code EXTENDED_MAG}）把
 * {@code currentExtendMagLevel} 设成它的容量等级。旧存档里的弹种会让枪默默长出「扩容弹匣」模型，
 * 还把默认弹匣藏起来。</p>
 *
 * <p>做法：在附件枚举中的第一处 {@code attachmentItem.isEmpty()} 判定处把弹种当成空 → 走
 * {@code getBuiltinAttachment} 分支 → 模型回到「没有扩容弹匣」的原状，
 * {@code currentExtendMagLevel} 保持 0，默认弹匣正常显示。</p>
 */
@Pseudo
@Mixin(targets = "com.tacz.guns.client.model.BedrockGunModel", remap = false)
public abstract class AmmoModBedrockGunModelMixin {

    @WrapOperation(
            method = "render(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemDisplayContext;Lnet/minecraft/client/renderer/RenderType;II)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;isEmpty()Z", ordinal = 0),
            require = 1,
            allow = 1)
    private boolean dimblend$hideLegacyAmmoModFromModel(ItemStack stack, Operation<Boolean> original) {
        if (AmmoModRules.shouldHideFromMagSlot(AmmoModStorage.attachmentIdString(stack))) {
            return true;
        }
        return original.call(stack);
    }
}
