package dimblend.experience.mixin;

import dimblend.experience.compat.tacz.LaserCatChaseGoal;
import net.minecraft.world.entity.animal.Cat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Batch 0101 逗猫棒：向原版 {@link Cat} 注册优先级 2 的 {@link LaserCatChaseGoal}，
 * 使猫追光成为原生 GoalSelector 管理的移动与注视目标。
 */
@Mixin(Cat.class)
public abstract class CatLaserGoalMixin {

    @Inject(method = "registerGoals()V", at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$registerLaserCatChaseGoal(CallbackInfo ci) {
        Cat self = (Cat) (Object) this;
        self.goalSelector.addGoal(2, new LaserCatChaseGoal(self));
    }
}
