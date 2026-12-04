package dimblend.experience.mixin.client.compat.tacz;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.sugar.Local;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import dimblend.experience.compat.tacz.UnderwaterGunHands;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;

import com.mojang.blaze3d.vertex.PoseStack;

/**
 * 第一人称空手视图。
 *
 * <p>{@code tick()} 的作用域让原版缓存比较看到"真实枪 vs 空手"的差异，从而把
 * {@code mainHandHeight} 自然降到 0，并在阈值后把缓存替换成 EMPTY（出水反向恢复）。
 * {@code renderHandsWithItems} 的作用域让 {@code evaluateWhichHandsToRender} 看到空手，
 * 决定画双臂/副手；{@code renderArmWithItem} 收到的缓存栈再用参数替换兜底。</p>
 */
@Mixin(ItemInHandRenderer.class)
public abstract class UnderwaterFirstPersonMixin {

    @WrapMethod(method = "tick()V", require = 1, allow = 1)
    private void dimblend$tickWithEmptyHands(Operation<Void> original) {
        LocalPlayer player = Minecraft.getInstance().player;
        UnderwaterGunHands.Scope scope = UnderwaterGunHands.enter(player);
        try {
            original.call();
        } finally {
            UnderwaterGunHands.exit(scope);
        }
    }

    @WrapMethod(
            method = "renderHandsWithItems(FLcom/mojang/blaze3d/vertex/PoseStack;"
                    + "Lnet/minecraft/client/renderer/MultiBufferSource$BufferSource;"
                    + "Lnet/minecraft/client/player/LocalPlayer;I)V",
            require = 1,
            allow = 1)
    private void dimblend$renderHandsWithEmptyHands(float partialTick, PoseStack poseStack,
            MultiBufferSource.BufferSource buffers, LocalPlayer player, int light, Operation<Void> original) {
        UnderwaterGunHands.Scope scope = UnderwaterGunHands.enter(player);
        try {
            original.call(partialTick, poseStack, buffers, player, light);
        } finally {
            UnderwaterGunHands.exit(scope);
        }
    }

    @ModifyVariable(
            method = "renderArmWithItem(Lnet/minecraft/client/player/AbstractClientPlayer;FF"
                    + "Lnet/minecraft/world/InteractionHand;F"
                    + "Lnet/minecraft/world/item/ItemStack;F"
                    + "Lcom/mojang/blaze3d/vertex/PoseStack;"
                    + "Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At("HEAD"),
            argsOnly = true,
            index = 6)
    private ItemStack dimblend$projectRenderedStack(ItemStack stack,
            @Local(argsOnly = true) AbstractClientPlayer player,
            @Local(argsOnly = true) InteractionHand hand) {
        return UnderwaterGunHands.project(player, hand, stack);
    }
}
