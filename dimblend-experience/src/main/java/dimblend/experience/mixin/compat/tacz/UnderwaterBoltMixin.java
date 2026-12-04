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

/** 水下持枪拒绝拉栓，并清掉岸上已经开始的拉栓 tick 状态。 */
@Pseudo
@Mixin(targets = "com.tacz.guns.entity.shooter.LivingEntityBolt", remap = false)
public abstract class UnderwaterBoltMixin {

    @Shadow
    @Final
    private LivingEntity shooter;

    @Inject(method = "bolt()V", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$blockBolt(CallbackInfo ci) {
        if (UnderwaterGunHands.isUnderwaterWithGun(this.shooter)) {
            UnderwaterGunHands.discardBolt(this.shooter);
            ci.cancel();
        }
    }

    @Inject(method = "tickBolt()V", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$cancelPendingBolt(CallbackInfo ci) {
        if (UnderwaterGunHands.isUnderwaterWithGun(this.shooter)) {
            UnderwaterGunHands.discardBolt(this.shooter);
            ci.cancel();
        }
    }
}
