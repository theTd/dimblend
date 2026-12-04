package dimblend.experience.mixin.client.compat.tacz;

import com.mojang.blaze3d.vertex.PoseStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import dimblend.experience.compat.tacz.UnderwaterGunHands;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

/**
 * 第三人称枪械外观的兜底拒绝。
 *
 * <p>TaCZ 的 {@code ItemInHandLayerMixin} 在 {@code render} TAIL 会额外调这个方法画枪；
 * 外层作用域只影响读手，不会阻止这段客户端渲染，所以要在本方法 HEAD 直接拒绝
 * 当前被隐藏的枪（以及缓存的拔枪外观）。</p>
 */
@Pseudo
@Mixin(targets = "com.tacz.guns.client.renderer.other.HumanoidOffhandRender", remap = false)
public abstract class UnderwaterThirdPersonGunMixin {

    @Inject(
            method = "renderGun(Lnet/minecraft/world/entity/LivingEntity;"
                    + "Lcom/mojang/blaze3d/vertex/PoseStack;"
                    + "Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 1,
            allow = 1)
    private static void dimblend$blockGunRender(LivingEntity entity, PoseStack poseStack,
            MultiBufferSource buffer, int packedLight, CallbackInfo ci) {
        if (entity instanceof Player player && UnderwaterGunHands.hasAnyGunUnderwater(player)) {
            ci.cancel();
        }
    }
}
