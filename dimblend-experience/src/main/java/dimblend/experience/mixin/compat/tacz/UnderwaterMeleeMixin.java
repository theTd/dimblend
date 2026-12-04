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

/**
 * 水下持枪硬拒绝近战，并丢弃岸上已经排队的近战 prep tick。
 *
 * <p>TaCZ 的近战是"按键时 schedule 一个延迟 tick，到点再执行"；只挡 {@code melee()}
 * 不足以拦住下水前已经排好的那一次，所以 {@code scheduleTickMelee()} 入口也要取消，
 * 并清掉 {@code ShooterDataHolder.meleePrepTickCount}。</p>
 */
@Pseudo
@Mixin(targets = "com.tacz.guns.entity.shooter.LivingEntityMelee", remap = false)
public abstract class UnderwaterMeleeMixin {

    @Shadow
    @Final
    private LivingEntity shooter;

    @Inject(method = "melee()V", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$blockMelee(CallbackInfo ci) {
        if (UnderwaterGunHands.isUnderwaterWithGun(this.shooter)) {
            UnderwaterGunHands.discardPendingMelee(this.shooter);
            ci.cancel();
        }
    }

    @Inject(method = "scheduleTickMelee()V", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$blockMeleeSchedule(CallbackInfo ci) {
        if (UnderwaterGunHands.isUnderwaterWithGun(this.shooter)) {
            UnderwaterGunHands.discardPendingMelee(this.shooter);
            ci.cancel();
        }
    }
}
