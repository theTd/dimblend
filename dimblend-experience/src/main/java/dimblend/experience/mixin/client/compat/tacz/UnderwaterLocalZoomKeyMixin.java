package dimblend.experience.mixin.client.compat.tacz;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import dimblend.experience.compat.tacz.UnderwaterGunHands;
import net.minecraft.client.Minecraft;

/** 水下持枪时拒绝 TaCZ 的缩放/变倍键，避免瞄准状态下的视野包。 */
@Pseudo
@Mixin(targets = "com.tacz.guns.client.input.ZoomKey", remap = false)
public abstract class UnderwaterLocalZoomKeyMixin {

    @Inject(method = "doZoomLogic()V", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private static void dimblend$blockZoomKey(CallbackInfo ci) {
        if (UnderwaterGunHands.isUnderwaterWithGun(Minecraft.getInstance().player)) {
            ci.cancel();
        }
    }
}
