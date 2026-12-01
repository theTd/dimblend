package dimblend.experience.mixin.compat.tacz;

import dimblend.experience.exploration.ShulkerClosedImmunityRules;
import dimblend.experience.mixin.ShulkerPeekAccess;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.Shulker;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.entity.PartEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "com.tacz.guns.entity.EntityKineticBullet", remap = false)
public abstract class TaczBulletClosedShulkerMixin {
    @Shadow(remap = false)
    private int pierce;

    @Inject(method = "onHitEntity(Lcom/tacz/guns/util/TacHitResult;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;)V",
            at = @At("HEAD"), cancellable = true, remap = false, require = 1, allow = 1)
    private void dimblend$stopBulletOnClosedShulker(@Coerce Object hitResult, Vec3 startVec, Vec3 endVec,
            CallbackInfo ci) {
        if (!(hitResult instanceof EntityHitResult entityHit)) {
            return;
        }
        Entity target = entityHit.getEntity();
        if (target instanceof PartEntity<?> part) {
            target = part.getParent();
        }
        if (!(target instanceof Shulker shulker)) {
            return;
        }
        ShulkerPeekAccess access = (ShulkerPeekAccess) shulker;
        if (!ShulkerClosedImmunityRules.isFullyShut(access.dimblend$rawPeekAmount(),
                access.dimblend$currentPeekAmount())) {
            return;
        }
        if (!shulker.level().isClientSide()) {
            if (shulker.getRemainingFireTicks() > 0) {
                shulker.clearFire();
            }
            shulker.level().playSound(null, shulker.blockPosition(), SoundEvents.SHULKER_HURT_CLOSED,
                    SoundSource.NEUTRAL, 1.0F, 1.0F);
        }

        // TaCZ checks pierce after onHitEntity returns before continuing through the hit list.
        this.pierce = 0;
        ((Entity) (Object) this).discard();
        ci.cancel();
    }
}
