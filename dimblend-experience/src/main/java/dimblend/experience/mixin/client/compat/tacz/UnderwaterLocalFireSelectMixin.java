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

/** 水下持枪拒绝客户端切换开火模式。 */
@Pseudo
@Mixin(targets = "com.tacz.guns.client.gameplay.LocalPlayerFireSelect", remap = false)
public abstract class UnderwaterLocalFireSelectMixin {

    @Shadow
    @Final
    private LocalPlayer player;

    @Inject(method = "fireSelect()V", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$blockFireSelect(CallbackInfo ci) {
        if (UnderwaterGunHands.isUnderwaterWithGun(this.player)) {
            ci.cancel();
        }
    }
}
