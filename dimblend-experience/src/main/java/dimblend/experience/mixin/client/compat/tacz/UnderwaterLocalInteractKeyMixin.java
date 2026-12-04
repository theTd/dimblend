package dimblend.experience.mixin.client.compat.tacz;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import dimblend.experience.compat.tacz.UnderwaterGunHands;
import net.minecraft.client.Minecraft;

/**
 * 水下持枪时拒绝 TaCZ 的专用交互键。
 *
 * <p>该入口是键位/鼠标/手柄共用的最终逻辑，内部用 {@code IGun.mainHandHoldGun} 判断；
 * 水下 HEAD 取消后，右键回到原版 use 链。</p>
 */
@Pseudo
@Mixin(targets = "com.tacz.guns.client.input.InteractKey", remap = false)
public abstract class UnderwaterLocalInteractKeyMixin {

    @Inject(method = "doInteractLogic()V", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private static void dimblend$blockInteractKey(CallbackInfo ci) {
        if (UnderwaterGunHands.isUnderwaterWithGun(Minecraft.getInstance().player)) {
            ci.cancel();
        }
    }
}
