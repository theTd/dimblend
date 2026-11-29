package dimblend.experience.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dimblend.experience.exploration.LadderClimbRules;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 全局「按住空格才爬梯」（2026-11-25 LOCKED #1 {@code ladder_global}）+ 「按住跳跃爬到顶端不再原地起跳」
 * （2026-11-29）。
 *
 * <p><b>爬梯</b>：只改写 {@code handleRelativeFrictionAndCalculateMovement} 里那一次
 * {@code onClimbable()} 取值：玩家没按跳跃就当不在攀爬位，于是
 * {@code (horizontalCollision || jumping) && onClimbable()} 这条上爬分支失效；
 * 同一条件里的粉雪+皮革靴分支与 {@code handleOnClimbable()} 的下滑钳制都不变。</p>
 *
 * <p><b>顶端锁存</b>：按住跳跃爬梯到顶、脚落到平台后，原版每 10 tick 会再走一次
 * {@code aiStep} 的地面跳（{@code jumpFromGround()}），表现就是"贴着梯子原地起跳"。
 * 这里加一个只在客户端生效的锁存：
 * <ol>
 *   <li>锁存置位：在攀爬位、按住跳跃且本 tick <b>确实在上升</b>（{@code deltaMovement.y > 0}）；</li>
 *   <li>锁存清零：每 tick {@code aiStep} HEAD 时若没按跳跃、或已入水（游泳要用 {@code jumping} 上浮）；</li>
 *   <li>压制：{@code @WrapOperation} 只在锁存期间跳过 {@code LivingEntity#aiStep} 里唯一那次
 *       {@code jumpFromGround()}，<b>绝不清 {@code this.jumping}</b>——爬升判定、游泳上浮都还依赖它。</li>
 * </ol>
 * 为什么只压客户端：服务端 {@code LivingEntity#aiStep} 的 {@code jumping} 恒为 {@code false}
 * （输入只在 {@code LocalPlayer} 上刷新），跳跃统计/饥饿由移动包另行驱动，客户端压制不会造成回拉。</p>
 *
 * <p>目标方法内 {@code onClimbable()} 只出现一次（另一个调用点在
 * {@code handleOnClimbable()} 自己的方法体里）、{@code jumpFromGround()} 也只出现一次，
 * 故两处 {@code require/allow = 1} 都可钉死。</p>
 */
@Mixin(LivingEntity.class)
public abstract class PlayerLadderClimbMixin {

    @Shadow
    private boolean jumping;

    /** 顶端跳跃锁存：按住跳跃爬梯期间为 true，直到松键或入水。 */
    @Unique
    private boolean dimblend$climbJumpLatch;

    @ModifyExpressionValue(
            method = "handleRelativeFrictionAndCalculateMovement",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/LivingEntity;onClimbable()Z"
            ),
            require = 1,
            allow = 1
    )
    private boolean dimblend$climbOnlyWhileJumping(boolean onClimbable) {
        LivingEntity self = (LivingEntity) (Object) this;
        boolean player = self instanceof Player;
        // 先按"本 tick 真实上升速度"决定是否上锁：此处是 move() 之后、vec3.y 被抬到 0.2 之前。
        // 被天花板顶住时 delta.y 会被撞成 0，于是"贴梯子但没上升"不会误锁。
        if (LadderClimbRules.shouldLatch(player, self.level().isClientSide(), onClimbable,
                this.jumping, self.getDeltaMovement().y > 0.0D)) {
            this.dimblend$climbJumpLatch = true;
        }
        return LadderClimbRules.climbPositionActive(onClimbable, player, this.jumping);
    }

    @Inject(method = "aiStep", at = @At("HEAD"), require = 1, allow = 1)
    private void dimblend$clearClimbJumpLatch(CallbackInfo ci) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (this.dimblend$climbJumpLatch && LadderClimbRules.shouldClearLatch(this.jumping, self.isInWater())) {
            this.dimblend$climbJumpLatch = false;
        }
    }

    @WrapOperation(
            method = "aiStep",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/LivingEntity;jumpFromGround()V"
            ),
            require = 1,
            allow = 1
    )
    private void dimblend$suppressClimbTopJump(LivingEntity self, Operation<Void> original) {
        if (LadderClimbRules.suppressesTopJump(self instanceof Player, this.jumping,
                this.dimblend$climbJumpLatch)) {
            return;
        }
        original.call(self);
    }
}
