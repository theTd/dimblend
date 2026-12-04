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

/** 水下持枪拒绝客户端拉栓。 */
@Pseudo
@Mixin(targets = "com.tacz.guns.client.gameplay.LocalPlayerBolt", remap = false)
public abstract class UnderwaterLocalBoltMixin {

    @Shadow
    @Final
    private LocalPlayer player;

    @Inject(method = "bolt()V", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$blockBolt(CallbackInfo ci) {
        if (UnderwaterGunHands.isUnderwaterWithGun(this.player)) {
            ci.cancel();
        }
    }
}
