package dimblend.experience.mixin.compat.tacz;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import dimblend.experience.compat.tacz.ammomod.AmmoModRules;
import dimblend.experience.compat.tacz.ammomod.AmmoModServerActions;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "com.tacz.guns.item.ModernKineticGunScriptAPI", remap = false)
public abstract class AmmoModShotMixin {

    private static final String SHOT = "lambda$shootOnce$2(ZLcom/tacz/guns/resource/pojo/data/gun/GunData;ILcom/tacz/guns/resource/pojo/data/gun/BulletData;Lcom/tacz/guns/api/entity/IGunOperator;FFFIZ)Z";

    @Shadow private ItemStack itemStack;
    @Shadow private LivingEntity shooter;

    @WrapOperation(method = SHOT,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"),
            require = 1, allow = 1)
    private boolean dimblend$recordSpawnedProjectile(Level level, Entity projectile, Operation<Boolean> original,
            @Share("dimblendProjectileSpawned") LocalBooleanRef projectileSpawned) {
        boolean added = original.call(level, projectile);
        if (added) {
            projectileSpawned.set(true);
        }
        return added;
    }

    // 取消射击也能落到 TAIL，因此以本次调用中的弹丸生成结果确认射击成功。
    @Inject(method = SHOT, at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$wearAmmoAfterShot(boolean consumeAmmo, @Coerce Object gunData, int bulletCount,
            @Coerce Object bulletData, @Coerce Object gunOperator, float damage, float pitch,
            float yaw, int soundRange, boolean silenced, CallbackInfoReturnable<Boolean> cir,
            @Share("dimblendProjectileSpawned") LocalBooleanRef projectileSpawned) {
        AmmoModRules.afterSuccessfulShot(consumeAmmo, projectileSpawned.get(),
                () -> AmmoModServerActions.wearOnShot(this.itemStack, this.shooter));
    }
}
