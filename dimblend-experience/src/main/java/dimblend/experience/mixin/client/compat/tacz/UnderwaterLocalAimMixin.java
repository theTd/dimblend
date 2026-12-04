package dimblend.experience.mixin.client.compat.tacz;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import dimblend.experience.compat.tacz.UnderwaterGunHands;
import net.minecraft.client.player.LocalPlayer;

/** 水下持枪拒绝进入瞄准；{@code aim(false)} 放行，供入水复位。 */
@Pseudo
@Mixin(targets = "com.tacz.guns.client.gameplay.LocalPlayerAim", remap = false)
public abstract class UnderwaterLocalAimMixin {

    @Shadow
    @Final
    private LocalPlayer player;

    @Inject(method = "aim(Z)V", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$blockAim(boolean aim, CallbackInfo ci) {
        if (aim && UnderwaterGunHands.isUnderwaterWithGun(this.player)) {
            ci.cancel();
        }
    }
}
