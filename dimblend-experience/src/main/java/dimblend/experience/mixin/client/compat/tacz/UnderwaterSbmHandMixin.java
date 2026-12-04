package dimblend.experience.mixin.client.compat.tacz;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import dimblend.experience.compat.tacz.UnderwaterGunHands;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.client.event.RenderHandEvent;

/**
 * SBM 第一人称渲染的开关。
 *
 * <p>水下持枪时在 {@code onRenderHand} HEAD 取消体，既跳过 SBM 的枪模型绘制，也跳过
 * 它顺带的副手取消；**不取消** {@link RenderHandEvent} 本身，所以原版空手手臂照常画。
 * {@code shouldLockVanilla()} 同条件下返回 false，避免 SBM 在 {@code ItemInHandRenderer#tick}
 * 的 priority 2000 注入把 mainHandHeight 锁在 1 并取消 tick，让空手过渡能跑完。</p>
 */
@Pseudo
@Mixin(
        targets = "com.github.mcmodderanchor.simplebedrockmodel.v1.client.handler.FirstPersonRenderHandler",
        remap = false)
public abstract class UnderwaterSbmHandMixin {

    @Inject(
            method = "onRenderHand(Lnet/neoforged/neoforge/client/event/RenderHandEvent;)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 1,
            allow = 1)
    private static void dimblend$skipSbmHandRender(RenderHandEvent event, CallbackInfo ci) {
        if (UnderwaterGunHands.isUnderwaterWithGun(Minecraft.getInstance().player)) {
            ci.cancel();
        }
    }

    @ModifyReturnValue(method = "shouldLockVanilla()Z", at = @At("RETURN"), require = 1, allow = 1)
    private static boolean dimblend$unlockVanillaHands(boolean original) {
        return UnderwaterGunHands.isUnderwaterWithGun(Minecraft.getInstance().player) ? false : original;
    }
}
