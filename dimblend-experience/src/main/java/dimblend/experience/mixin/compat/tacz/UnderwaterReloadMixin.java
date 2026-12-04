package dimblend.experience.mixin.compat.tacz;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import dimblend.experience.compat.tacz.UnderwaterGunHands;
import net.minecraft.world.entity.LivingEntity;

/**
 * 水下持枪硬拒绝主动装弹，并在已排队的装弹状态机入口取消它。
 *
 * <p>{@code reload()} 只挡"新开装弹"；岸上已经开始的装弹由 {@code tickReloadState()}
 * 每 tick 推进，因此在该入口先调 TaCZ 自己的 {@code cancelReload()}，再把
 * {@code ShooterDataHolder} 的装弹状态直接归零，后续逻辑看到的就是空状态。
 * {@code aim(false)} / {@code cancelReload()} 本身不受此 mixin 影响。</p>
 *
 * <p>两步都要做：{@code cancelReload()} 只转调枪的 Lua {@code interrupt_reload}，弹匣型枪
 * （如 {@code tacz:vector45} 的 {@code xmag_reload_logic}）没有该函数，调用是空操作；
 * 只有 {@link UnderwaterGunHands#discardPendingReload} 能把 {@code reloadStateType} /
 * {@code reloadTimestamp} 真正清掉。{@code reloadTimestamp = -1} 还会让
 * {@code tickReloadState()} 走早退分支，不会补发弹匣。</p>
 */
@Pseudo
@Mixin(targets = "com.tacz.guns.entity.shooter.LivingEntityReload", remap = false)
public abstract class UnderwaterReloadMixin {

    @Shadow
    @Final
    private LivingEntity shooter;

    @Shadow
    public abstract void cancelReload();

    @Inject(method = "reload()V", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$blockReload(CallbackInfo ci) {
        if (UnderwaterGunHands.isUnderwaterWithGun(this.shooter)) {
            ci.cancel();
        }
    }

    @Inject(
            method = "tickReloadState()Lcom/tacz/guns/api/entity/ReloadState;",
            at = @At("HEAD"),
            require = 1,
            allow = 1)
    private void dimblend$cancelPendingReload(CallbackInfoReturnable<Object> cir) {
        if (UnderwaterGunHands.isUnderwaterWithGun(this.shooter)) {
            this.cancelReload();
            UnderwaterGunHands.discardPendingReload(this.shooter);
        }
    }
}
