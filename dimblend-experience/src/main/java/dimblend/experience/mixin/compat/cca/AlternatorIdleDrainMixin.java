package dimblend.experience.mixin.compat.cca;

import com.mrh0.createaddition.blocks.alternator.AlternatorBlockEntity;
import com.mrh0.createaddition.energy.InternalEnergyStorage;
import dimblend.experience.Config;
import dimblend.experience.compat.cca.AlternatorOverstressLatch;
import dimblend.experience.compat.cca.AlternatorOverstressLatchAccess;
import dimblend.experience.compat.cca.AlternatorRegenAccess;
import dimblend.experience.compat.cca.AlternatorRegenRules;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * D5 交流发电机无输入自放电（2026-09-23 新条目；2026-09-25 用户回标收敛）：
 * 仅当本 tick 不产电时，内部储存 FE 自行减少约每秒 5000（每 tick 250）。
 *
 * <p>字节码基线（运行 jar createaddition 1.5.10，javap 核实）：
 * {@code AlternatorBlockEntity.tick()V} 为目标类自有方法；offset 4-11
 * {@code level==null} 早退、12-22 {@code isClientSide} 早退，之后为服务端主体
 * （产能 + 六面输出）。注入点取 HEAD 自带 ServerLevel 守卫，与产出逻辑
 * （offset 39 {@code getSpeed()} 读数、产能门
 * {@code |speed|>0 && isSpeedRequirementFulfilled()}）同 tick 内并存。</p>
 *
 * <p>漏电判据取产能门的精确取反——{@code |getSpeed()|>0 && isSpeedRequirementFulfilled()}
 * 为真即产电、本 tick 不漏电；为假（停转 0rpm / 过载·冻结网络读数归零 /
 * 最低转速门未满足）才漏电。有机械输入即产电（哪怕 1rpm 也有约 1FE/t），
 * 不再与产电并发扣减；扣到 0 为止
 * （{@code internalConsumeEnergy} 按存量钳定）。此前 |rpm|&lt;16 口径下，
 * 1~35rpm 区间产电（约 1.4FE/t/rpm）跑不赢 50FE/t 漏电、净减少，
 * 且 16~35rpm 同样入不敷出，表现为"有输入也一直放"，故收敛为无输入才放。</p>
 *
 * <p><b>2026-11-11 用户需求「过载期间与零转速期间都扣存量」</b>：D8 过载解列锁存期
 * 本机应力需求归零、网络几乎不再判本机过载，{@code getSpeed()} 回到理论转速——只看
 * 产能门的话锁存期反而不扣存量。判据因此改为
 * {@link AlternatorOverstressLatch#drainsStoredEnergy(boolean, boolean)}：<b>锁存中或本
 * tick 不产电</b>任一即扣。扣减点<b>只有这一处</b>（锁存 mixin 自己不扣），任何组合下
 * 每 tick 只扣 250 FE；开关 {@code alternatorIdleDrain} 是这条路径的总闸——关掉后零转速
 * 与过载期都不扣（D5 原语义即"漏电开关"，不另设新开关以免两个开关语义打架）。</p>
 */
@Mixin(AlternatorBlockEntity.class)
public abstract class AlternatorIdleDrainMixin {

    /** 目标为 protected final（构造器初始化），本 mixin 仅只读访问，标注 @Final 匹配目标修饰符。 */
    @Shadow(remap = false)
    @Final
    protected InternalEnergyStorage energy;

    /** 按 tick 结算 FE/s 时的 Bresenham 余数（0..19），使任意整数 FE/s 长期精确不丢零头。 */
    @Unique
    private int dimblend$drainRemainder;

    @Inject(method = "tick()V", at = @At("HEAD"), require = 1, allow = 1)
    private void dimblend$drainWhenIdle(CallbackInfo ci) {
        AlternatorBlockEntity self = (AlternatorBlockEntity) (Object) this;
        if (!(self.getLevel() instanceof ServerLevel)) {
            return;
        }
        if (!Config.isLoaded()) {
            return;
        }
        int rateFePerSec = AlternatorOverstressLatch.effectiveIdleDrainFePerSec(
                Config.ALTERNATOR_IDLE_DRAIN.get(), Config.ALTERNATOR_IDLE_DRAIN_FE_PER_SEC.get());
        if (rateFePerSec <= 0 || this.energy.getEnergyStored() <= 0) {
            this.dimblend$drainRemainder = 0;
            return;
        }
        // 贴装在物理转向架上的交流发电机由 priority=900 的 AlternatorRegenMixin 在本 tick 稍早采样最新速度与贴装态；
        // 其储能衰减独立于普通交流发电机的产电门判定，并共用同一 /dbx tune 自放电速率。
        if ((Object) this instanceof AlternatorRegenAccess regen && regen.dimblend$isBogeyMounted()) {
            if (AlternatorRegenRules.shouldDrainWhenBogeyMounted(AlternatorRegenRules.drainMode,
                    regen.dimblend$getBogeySpeedMs(), regen.dimblend$isRegenActive())) {
                dimblend$applyIdleDrainStep(self, rateFePerSec);
            } else {
                this.dimblend$drainRemainder = 0;
            }
            return;
        }
        boolean latched = (Object) this instanceof AlternatorOverstressLatchAccess access
                && access.dimblend$isOverstressLatched();
        if (!AlternatorOverstressLatch.drainsStoredEnergy(latched, dimblend$isProducing(self))) {
            this.dimblend$drainRemainder = 0;
            return;
        }
        dimblend$applyIdleDrainStep(self, rateFePerSec);
    }

    @Unique
    private void dimblend$applyIdleDrainStep(AlternatorBlockEntity self, int rateFePerSec) {
        AlternatorOverstressLatch.DrainStep step =
                AlternatorOverstressLatch.stepIdleDrain(this.dimblend$drainRemainder, rateFePerSec);
        this.dimblend$drainRemainder = step.nextRemainder();
        if (step.drainNow() > 0 && this.energy.internalConsumeEnergy(step.drainNow()) > 0) {
            self.setChanged();
        }
    }

    /**
     * 与 {@code AlternatorBlockEntity.tick} 产能门逐字一致：
     * {@code |speed|>0 && isSpeedRequirementFulfilled()}。
     * 为真 = 本 tick 有产电；锁存标志另行并入流失判据（见类注释）。
     */
    @Unique
    private static boolean dimblend$isProducing(AlternatorBlockEntity self) {
        return Math.abs(self.getSpeed()) > 0 && self.isSpeedRequirementFulfilled();
    }
}