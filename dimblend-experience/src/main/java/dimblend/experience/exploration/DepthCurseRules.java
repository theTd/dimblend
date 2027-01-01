package dimblend.experience.exploration;

import javax.annotation.Nullable;
import net.minecraft.world.entity.EntityType;

/**
 * 远行限制（{@link DepthCurse}）在首杀末影龙后跳过首次 -25% 血量上限扣除的纯规则（Batch 0101）。
 *
 * <p>决策页 Q2（{@code dragon_first_kill_travel_limit}）可通过切换 {@link #SCOPE} 即时调整世界共享 / 个人生效。</p>
 */
public final class DepthCurseRules {

    public enum FirstKillScope {
        /** 默认（Q2 推荐）：世界首次击败末影龙后全服共享跳过首次 -25%，全员获「远行限制II」。 */
        WORLD_SHARED,
        /** 备选 B：仅对已获得「远行限制II」/个人击杀末影龙的玩家生效。 */
        PER_PLAYER
    }

    public static volatile FirstKillScope SCOPE = FirstKillScope.WORLD_SHARED;

    private DepthCurseRules() {
    }

    /**
     * 判断实体类型是否为原版末影龙（排除 {@code dimblend_dragonchase:chase_dragon} 等子类，
     * 防止序章追逐龙被 {@code /kill} 或清理时误触原版末影龙结算路径）。
     */
    public static boolean isVanillaEnderDragonType(@Nullable EntityType<?> type) {
        return type == EntityType.ENDER_DRAGON;
    }

    /**
     * 校验 {@code EndDragonFight#setDragonKilled} 尾部是否达成真正的原版末影龙击败转换：
     * 必须是原版末影龙、UUID 与当前龙战记录一致，且龙战状态已切为 {@code dragonKilled == true}。
     */
    public static boolean shouldSettleVanillaDragonFightVictory(boolean isVanillaDragon,
            boolean matchesFightDragonUuid, boolean dragonKilledNow) {
        return isVanillaDragon && matchesFightDragonUuid && dragonKilledNow;
    }

    /**
     * 将远行边界层级（{@code 0, 1, 2, ...}，每 256 格 +1）折算为实际扣除血量上限的生效层级：
     * 首杀末影龙后跳过第 1 层（{@code heldTier == 1 → effectiveTier == 0}，{@code |z| < 512} 无扣血），
     * 从 {@code |z| >= 512}（{@code heldTier == 2}）起承受第一档 -25%（{@code effectiveTier == 1}）。
     */
    public static int effectiveCurseTier(int heldTier, boolean skipFirstPenalty) {
        int clamped = Math.max(0, heldTier);
        return skipFirstPenalty ? Math.max(0, clamped - 1) : clamped;
    }

    /** 按当前 {@link #SCOPE} 决定该玩家是否享有首杀末影龙跳过首次 -25% 的减免。 */
    public static boolean shouldSkipFirstPenalty(boolean worldDragonSlain, boolean playerDragonSlain,
            FirstKillScope scope) {
        FirstKillScope effective = scope == null ? FirstKillScope.WORLD_SHARED : scope;
        return switch (effective) {
            case WORLD_SHARED -> worldDragonSlain;
            case PER_PLAYER -> playerDragonSlain;
        };
    }

    /** 仅当实际扣血层级真正上升时才发快捷栏扣血警告与生气粒子（避免跳过第 1 层时误提示）。 */
    public static boolean shouldNotifyPenaltyIncrease(int prevEffectiveTier, int nextEffectiveTier) {
        return nextEffectiveTier > Math.max(0, prevEffectiveTier);
    }

    /** 仅当实际扣血层级从 >0 恢复到 0 时才播放快乐村民粒子。 */
    public static boolean shouldNotifyRecovery(int prevEffectiveTier, int nextEffectiveTier) {
        return prevEffectiveTier > 0 && nextEffectiveTier == 0;
    }
}
