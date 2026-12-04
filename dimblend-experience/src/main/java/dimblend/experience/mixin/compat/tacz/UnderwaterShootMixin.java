package dimblend.experience.mixin.compat.tacz;

import java.util.function.Supplier;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import dimblend.experience.compat.tacz.UnderwaterGunHands;
import net.minecraft.world.entity.LivingEntity;

/**
 * 水下持枪硬拒绝开火。
 *
 * <p>只拦私有五参 {@code shoot(Supplier,Supplier,JFZ)}：两个 public 重载都汇聚到它。
 * 在 HEAD 返回 {@code ShootResult.NOT_GUN}，位于扣膛内弹、{@code GunShootEvent}
 * 与任何 shoot 副作用之前；既有的 "先扣弹再发事件" 路径不会被假拦截。</p>
 */
@Pseudo
@Mixin(targets = "com.tacz.guns.entity.shooter.LivingEntityShoot", remap = false)
public abstract class UnderwaterShootMixin {

    @Shadow
    @Final
    private LivingEntity shooter;

    @Inject(
            method = "shoot(Ljava/util/function/Supplier;Ljava/util/function/Supplier;JFZ)"
                    + "Lcom/tacz/guns/api/entity/ShootResult;",
            at = @At("HEAD"),
            cancellable = true,
            require = 1,
            allow = 1)
    private void dimblend$blockShoot(Supplier<Float> pitch, Supplier<Float> yaw, long timestamp, float charge,
            boolean hasCharge, CallbackInfoReturnable<Object> cir) {
        if (UnderwaterGunHands.isUnderwaterWithGun(this.shooter)) {
            cir.setReturnValue(UnderwaterGunHands.notGunShootResult());
        }
    }
}
