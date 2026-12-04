package dimblend.experience.mixin.client.compat.tacz;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.PoseStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import dimblend.experience.compat.tacz.UnderwaterGunHands;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

/**
 * 第三人称手持物品层的空手视图。
 *
 * <p>整个 {@code render} 包在作用域里：层开头读 {@code getMainHandItem/getOffhandItem}
 * 时拿到 EMPTY，TaCZ 的 {@code ItemInHandLayerMixin}（同一调用链上）里的
 * {@code IGun.mainHandHoldGun} 也随之变 false，不再取消副手；真实非枪物品仍按原版显示。</p>
 */
@Mixin(ItemInHandLayer.class)
public abstract class UnderwaterThirdPersonHandMixin {

    @WrapMethod(
            method = "render(Lcom/mojang/blaze3d/vertex/PoseStack;"
                    + "Lnet/minecraft/client/renderer/MultiBufferSource;I"
                    + "Lnet/minecraft/world/entity/LivingEntity;FFFFFF)V",
            require = 1,
            allow = 1)
    private void dimblend$renderWithEmptyHands(PoseStack poseStack, MultiBufferSource buffer, int packedLight,
            LivingEntity entity, float limbSwing, float limbSwingAmount, float partialTick, float ageInTicks,
            float netHeadYaw, float headPitch, Operation<Void> original) {
        Player player = entity instanceof Player p ? p : null;
        UnderwaterGunHands.Scope scope = player == null ? null : UnderwaterGunHands.enter(player);
        try {
            original.call(poseStack, buffer, packedLight, entity, limbSwing, limbSwingAmount, partialTick,
                    ageInTicks, netHeadYaw, headPitch);
        } finally {
            if (scope != null) {
                UnderwaterGunHands.exit(scope);
            }
        }
    }
}
