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

/** 水下持枪拒绝客户端近战（含枪托/推搡/枪口三种动画）。 */
@Pseudo
@Mixin(targets = "com.tacz.guns.client.gameplay.LocalPlayerMelee", remap = false)
public abstract class UnderwaterLocalMeleeMixin {

    @Shadow
    @Final
    private LocalPlayer player;

    @Inject(method = "melee()V", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$blockMelee(CallbackInfo ci) {
        if (UnderwaterGunHands.isUnderwaterWithGun(this.player)) {
            ci.cancel();
        }
    }
}
