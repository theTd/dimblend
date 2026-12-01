package dimblend.experience.mixin;

import com.mojang.datafixers.util.Either;
import dimblend.experience.spawner.SpawnerRetireHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.trialspawner.TrialSpawner;
import net.minecraft.world.level.block.entity.trialspawner.TrialSpawnerState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 试炼刷怪笼「完成一次发奖后自毁 + 图腾特效」（2026-11-29）。
 *
 * <p>切点取状态机跳变 <b>{@code EJECTING_REWARD → COOLDOWN}</b>（1.21.1
 * {@code TrialSpawnerState#tickAndGetNext} 的 EJECTING_REWARD 分支：所有被检测玩家都领完、
 * 产奖闸门关闭）：{@code tickServer} HEAD 记下旧状态，TAIL 比较：
 * 旧 {@code EJECTING_REWARD} 且新 {@code COOLDOWN} → 清除方块并播放一次图腾特效。
 * 不祥试炼走的同一套状态机（{@code isOminous} 只换掉落表），所以默认一并生效。</p>
 *
 * <p>为什么挂在 {@code TrialSpawner#tickServer} 而不是 {@code TrialSpawnerBlockEntity}：
 * 后者<b>没有</b> {@code serverTick}，方块侧的 ticker 直接调 {@code trialSpawner.tickServer(...)}
 * （{@code TrialSpawnerBlock#getTicker}）。也必须等 TAIL：{@code tickServer} 内部在拿到新状态后
 * 还要 {@code setState(...)}（写 {@code TRIAL_SPAWNER_STATE} 方块状态），方块若已被销毁会对 air
 * {@code setValue} 抛 {@code IllegalArgumentException}。</p>
 */
@Mixin(TrialSpawner.class)
public abstract class TrialSpawnerRetireMixin {

    /** 本 tick 开始前的状态（HEAD 记录、TAIL 消费后清空）。 */
    @Unique
    private TrialSpawnerState dimblend$previousState;

    @Unique
    private boolean dimblend$retirementPending;

    @Unique
    private boolean dimblend$retireBurstPlayed;

    @Unique
    private boolean dimblend$retiring;

    @Inject(method = "tickServer", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$recordPreviousState(ServerLevel level, BlockPos pos, boolean isOminous, CallbackInfo ci) {
        if (this.dimblend$retirementPending) {
            ci.cancel();
            if (!this.dimblend$retiring) {
                this.dimblend$retireSpawner(level, pos);
            }
            return;
        }
        this.dimblend$previousState = ((TrialSpawner) (Object) this).getState();
    }

    @Inject(method = "tickServer", at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$retireAfterReward(ServerLevel level, BlockPos pos, boolean isOminous, CallbackInfo ci) {
        TrialSpawner self = (TrialSpawner) (Object) this;
        TrialSpawnerState previous = this.dimblend$previousState;
        this.dimblend$previousState = null;
        if (previous != TrialSpawnerState.EJECTING_REWARD || self.getState() != TrialSpawnerState.COOLDOWN) {
            return;
        }
        this.dimblend$retirementPending = true;
        this.dimblend$retireSpawner(level, pos);
    }

    @Unique
    private void dimblend$retireSpawner(ServerLevel level, BlockPos pos) {
        this.dimblend$retiring = true;
        try {
            Either<BlockEntity, Entity> owner = ((TrialSpawner) (Object) this).getOwner();
            BlockEntity blockOwner = owner == null ? null : owner.left().orElse(null);
            SpawnerRetireHelper.Result result =
                    SpawnerRetireHelper.retireBlockSpawner(level, pos, blockOwner, this.dimblend$retireBurstPlayed);
            this.dimblend$retireBurstPlayed = result.burstPlayed();
            this.dimblend$retirementPending = !result.removed();
        } finally {
            this.dimblend$retiring = false;
        }
    }
}
