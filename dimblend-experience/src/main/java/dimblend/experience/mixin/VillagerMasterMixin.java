package dimblend.experience.mixin;

import dimblend.experience.Config;
import dimblend.experience.exploration.ExplorationAttachments;
import dimblend.experience.exploration.RotatingDimension;
import dimblend.experience.exploration.VillagerWorkstationReuseHelper;
import dimblend.experience.exploration.VillagerWorkstationReuseRules;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerData;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.item.trading.MerchantOffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * G1 村民大师守卫 + Batch 0101 职业砖块可复用（原版 {@code Villager} 目标，无条件应用）：
 * <ul>
 * <li>补货拦截：已收编村民的 {@code restock()} 直接取消——单次交易用完即永久锁死，
 * 需求/价格也不再浮动。</li>
 * <li>职业砖块复用：村民获得职业后即刻释放 {@code JOB_SITE} POI 占用名额并标记
 * {@code WORKSTATION_POI_RELEASED}，让同一块职业砖块立刻能被其他无业村民再次获取；
 * 后续死亡或站点失效时跳过二次释放，避免误扣其他村民的名额（竞争、重抢与防失业由
 * {@code VillagerGoalPackagesMixin} / {@code PoiCompetitorScanMixin} / {@code YieldJobSiteMixin}
 * 在 AI 入口闭环阻断）。</li>
 * </ul>
 */
@Mixin(Villager.class)
public abstract class VillagerMasterMixin {

    @Inject(method = "restock()V", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$blockRestock(CallbackInfo ci) {
        Villager self = (Villager) (Object) this;
        if (!Config.VILLAGER_MASTER.get()) {
            return;
        }
        if (!(self.level() instanceof ServerLevel level) || !RotatingDimension.is(level)) {
            return;
        }
        if (self.getData(ExplorationAttachments.VILLAGER_PROFESSION.get()).isEmpty()) {
            return;
        }
        ci.cancel();
    }

    @Inject(method = "releasePoi(Lnet/minecraft/world/entity/ai/memory/MemoryModuleType;)V",
            at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$keepProfessionAndPreventDoubleRelease(MemoryModuleType<?> type, CallbackInfo ci) {
        if (type != MemoryModuleType.JOB_SITE) {
            return;
        }
        Villager self = (Villager) (Object) this;
        // 若此前已主动释放过该村民的职业砖块 POI 名额，绝对不能在死亡/雷击/站点失效时二次 release 偷走他人名额。
        if (VillagerWorkstationReuseRules.shouldSuppressJobSitePoiRelease(
                VillagerWorkstationReuseHelper.hasReleasedWorkstation(self))) {
            ci.cancel();
            return;
        }
        if (!Config.VILLAGER_MASTER.get()) {
            return;
        }
        if (!(self.level() instanceof ServerLevel level) || !RotatingDimension.is(level)) {
            return;
        }
        if (self.getData(ExplorationAttachments.VILLAGER_PROFESSION.get()).isEmpty()) {
            return;
        }
        ci.cancel();
    }

    /** G1 新鲜戳 + 显式退回无业时复位释放标记（常规 {@code ResetProfession} 已在 AI 入口阻断）。 */
    @Inject(method = "setVillagerData(Lnet/minecraft/world/entity/npc/VillagerData;)V",
            at = @At("HEAD"), require = 1, allow = 1)
    private void dimblend$stampFreshAndSyncReuseFlag(VillagerData data, CallbackInfo ci) {
        Villager self = (Villager) (Object) this;
        VillagerProfession oldProf = self.getVillagerData().getProfession();
        VillagerProfession newProf = data.getProfession();
        if (newProf == VillagerProfession.NONE) {
            if (VillagerWorkstationReuseHelper.hasReleasedWorkstation(self)) {
                self.setData(ExplorationAttachments.WORKSTATION_POI_RELEASED.get(), false);
            }
            return;
        }
        if (oldProf == newProf) {
            return;
        }
        if (!Config.VILLAGER_MASTER.get()) {
            return;
        }
        if (!(self.level() instanceof ServerLevel level) || !RotatingDimension.is(level)) {
            return;
        }
        self.setData(ExplorationAttachments.VILLAGER_FRESH.get(), true);
    }

    /** Batch 0101：村民获得职业后按规则释放 JOB_SITE POI 占用名额，允许其他村民再次获取同一职业砖块。 */
    @Inject(method = "setVillagerData(Lnet/minecraft/world/entity/npc/VillagerData;)V",
            at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$releaseWorkstationForReuseOnProfession(VillagerData data, CallbackInfo ci) {
        Villager self = (Villager) (Object) this;
        if (self.level() instanceof ServerLevel level) {
            VillagerWorkstationReuseHelper.tryReleaseWorkstationIfEligible(level, self);
        }
    }

    /** 备选 Q6（交易后释放）：玩家完成交易获得经验时顺手释放工作站名额。 */
    @Inject(method = "rewardTradeXp(Lnet/minecraft/world/item/trading/MerchantOffer;)V",
            at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$releaseWorkstationAfterTrade(MerchantOffer offer, CallbackInfo ci) {
        Villager self = (Villager) (Object) this;
        if (self.level() instanceof ServerLevel level) {
            VillagerWorkstationReuseHelper.tryReleaseWorkstationIfEligible(level, self);
        }
    }
}
