package dimblend.experience.mixin.compat.tacz;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import dimblend.experience.compat.tacz.UnderwaterGunHands;
import net.minecraft.world.entity.LivingEntity;

/** 水下持枪拒绝进入瞄准；{@code aim(false)} 始终放行，供客户端入水时主动复位。 */
@Pseudo
@Mixin(targets = "com.tacz.guns.entity.shooter.LivingEntityAim", remap = false)
public abstract class UnderwaterAimMixin {

    @Shadow
    @Final
    private LivingEntity shooter;

    @Inject(method = "aim(Z)V", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$blockAim(boolean aim, CallbackInfo ci) {
        if (aim && UnderwaterGunHands.isUnderwaterWithGun(this.shooter)) {
            ci.cancel();
        }
    }
}
