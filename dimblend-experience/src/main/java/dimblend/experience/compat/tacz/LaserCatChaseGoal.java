package dimblend.experience.compat.tacz;

import java.util.EnumSet;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.animal.Cat;
import net.minecraft.world.phys.Vec3;

/**
 * 猫追逐 TaCZ 激光点的专用 AI 目标（Batch 0101）：
 * <ul>
 *   <li>注册于 {@code Cat#registerGoals} 优先级 2（低于 1 级 {@code FloatGoal}/{@code PanicGoal}，
 *       高于 4 级 {@code CatAvoidEntityGoal} 与 6 级 {@code FollowOwnerGoal}），独占
 *       {@link Goal.Flag#MOVE} 与 {@link Goal.Flag#LOOK}，避免流浪猫逃离玩家、也避免驯服猫在追逐 20–30 格
 *       光点时被 12 格 {@code FollowOwnerGoal} 传送回主人身边；</li>
 *   <li>配合 {@code SitWhenOrderedToGoalLaserMixin} 在追光期间暂停原版坐下目标，全程不改写
 *       {@code TamableAnimal#orderedToSit}，卸载/重载后原坐下指令零丢失；</li>
 *   <li>到达落点后立刻停止移动并进入稳态到达记录，原版坐下目标随即接管重新坐下，持续稳照不会反复打断。</li>
 * </ul>
 */
public final class LaserCatChaseGoal extends Goal {

    private final Cat cat;
    private Vec3 lastPathedTarget;
    private int repathCooldown;

    public LaserCatChaseGoal(Cat cat) {
        this.cat = cat;
        this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        return TaczLaserCatTeaser.canStartPursuitGoal(this.cat);
    }

    @Override
    public boolean canContinueToUse() {
        return TaczLaserCatTeaser.canContinuePursuitGoal(this.cat);
    }

    @Override
    public void start() {
        Vec3 target = TaczLaserCatTeaser.getCurrentTarget(this.cat);
        if (target == null) {
            TaczLaserCatTeaser.onPursuitFailed(this.cat);
            return;
        }
        this.cat.setInSittingPose(false);
        this.cat.setLying(false);
        boolean pathOk = this.cat.getNavigation().moveTo(
                target.x, target.y, target.z, TaczLaserCatRules.CHASE_SPEED);
        if (!pathOk) {
            TaczLaserCatTeaser.onPursuitFailed(this.cat);
            return;
        }
        this.lastPathedTarget = target;
        this.repathCooldown = TaczLaserCatRules.SCAN_INTERVAL_TICKS;
        TaczLaserCatTeaser.onPursuitStarted(this.cat);
    }

    @Override
    public void tick() {
        Vec3 target = TaczLaserCatTeaser.getCurrentTarget(this.cat);
        if (target == null) {
            TaczLaserCatTeaser.onPursuitFailed(this.cat);
            return;
        }
        this.cat.setInSittingPose(false);
        this.cat.getLookControl().setLookAt(target.x, target.y, target.z);
        double distSq = this.cat.position().distanceToSqr(target);
        if (TaczLaserCatRules.hasArrived(distSq)) {
            this.cat.getNavigation().stop();
            TaczLaserCatTeaser.onPursuitArrived(this.cat, target);
            return;
        }
        boolean targetShifted = this.lastPathedTarget == null
                || target.distanceToSqr(this.lastPathedTarget) >= TaczLaserCatRules.REPATH_MOVE_SQ;
        if (--this.repathCooldown <= 0 || targetShifted) {
            this.repathCooldown = TaczLaserCatRules.SCAN_INTERVAL_TICKS;
            boolean moved = this.cat.getNavigation().moveTo(
                    target.x, target.y, target.z, TaczLaserCatRules.CHASE_SPEED);
            if (moved) {
                this.lastPathedTarget = target;
            } else if (this.cat.getNavigation().isDone()) {
                TaczLaserCatTeaser.onPursuitFailed(this.cat);
            }
        }
    }

    @Override
    public void stop() {
        this.cat.getNavigation().stop();
        this.lastPathedTarget = null;
        this.repathCooldown = 0;
        TaczLaserCatTeaser.onPursuitGoalStopped(this.cat);
    }
}
