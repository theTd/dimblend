package dimblend.experience.mixin;

import dimblend.experience.compat.tacz.TaczLaserCatTeaser;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.ai.goal.SitWhenOrderedToGoal;
import net.minecraft.world.entity.animal.Cat;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Batch 0101 逗猫棒：猫正在追逐激光点期间暂时挂起原版 {@link SitWhenOrderedToGoal}，
 * 既让主人离线或原本坐着的驯服猫能顺畅起身追光，又完全不修改 {@code orderedToSit} 持久化字段。
 */
@Mixin(SitWhenOrderedToGoal.class)
public abstract class SitWhenOrderedToGoalLaserMixin {

    @Shadow
    @Final
    private TamableAnimal mob;

    @Inject(method = "canUse()Z", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$suspendSitCanUseDuringLaserChase(CallbackInfoReturnable<Boolean> cir) {
        if (this.mob instanceof Cat cat && TaczLaserCatTeaser.isSitGoalSuspended(cat)) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "canContinueToUse()Z", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$suspendSitCanContinueDuringLaserChase(CallbackInfoReturnable<Boolean> cir) {
        if (this.mob instanceof Cat cat && TaczLaserCatTeaser.isSitGoalSuspended(cat)) {
            cir.setReturnValue(false);
        }
    }
}
