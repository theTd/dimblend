package dimblend.experience.mixin.client.compat.tacz;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import dimblend.experience.compat.tacz.UnderwaterGunHands;
import net.minecraft.client.player.LocalPlayer;

/**
 * 水下持枪拒绝客户端开火。
 *
 * <p>{@code chargeShoot} 覆盖按键/自动充能；{@code shoot} 覆盖已经充能完成后的副发。
 * 非枪或岸上保持原逻辑。返回 {@code NOT_GUN} 而不是 cancel，避免调用方拿到 null。</p>
 */
@Pseudo
@Mixin(targets = "com.tacz.guns.client.gameplay.LocalPlayerShoot", remap = false)
public abstract class UnderwaterLocalShootMixin {

    @Shadow
    @Final
    private LocalPlayer player;

    @Inject(method = "chargeShoot(Z)Z", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$blockChargeShoot(boolean pressed, CallbackInfoReturnable<Boolean> cir) {
        if (UnderwaterGunHands.isUnderwaterWithGun(this.player)) {
            cir.setReturnValue(false);
        }
    }

    @Inject(
            method = "shoot()Lcom/tacz/guns/api/entity/ShootResult;",
            at = @At("HEAD"),
            cancellable = true,
            require = 1,
            allow = 1)
    private void dimblend$blockShoot(CallbackInfoReturnable<Object> cir) {
        if (UnderwaterGunHands.isUnderwaterWithGun(this.player)) {
            cir.setReturnValue(UnderwaterGunHands.notGunShootResult());
        }
    }
}
