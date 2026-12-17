package dimblend.experience.exploration;

/**
 * 村民交易「只收绿宝石」规则（纯函数，供 {@code MerchantOfferEmeraldOnlyMixin} 与单测共用）。
 *
 * <p>交易报价只有两个价格槽：首选 {@code baseCostA} 与可选的第二件 {@code costB}。目标形态是
 * 「只收绿宝石」：</p>
 * <ul>
 *   <li>首选已是绿宝石、第二件是非绿宝石 → 丢掉第二件（{@link Decision#DROP_B}）；</li>
 *   <li>首选非绿宝石、第二件是绿宝石 → 把第二件提成首选、清空第二件
 *       （{@link Decision#PROMOTE_B_TO_A}，数量原样保留）；</li>
 *   <li>首选已是绿宝石、没有第二件；首选非绿宝石、没有绿宝石可用；两件都不是绿宝石（比如模组
 *       职业的物品→物品交易）→ 原样不动（{@link Decision#UNCHANGED}）。</li>
 * </ul>
 *
 * <p>合成表只按 {@code getBaseCostA()} 记账（{@code VillagerTradeSwap} 同口径），所以提升到
 * 首选槽后，绿宝石支付这一件事对所有下游逻辑都是自洽的。</p>
 */
public final class VillagerTradeCostRules {

    /** 对一份交易报价的处置决定。 */
    public enum Decision {
        /** 不满足改写条件，保持原样。 */
        UNCHANGED,
        /** 首选已是绿宝石、第二件不是绿宝石：第二件清空。 */
        DROP_B,
        /** 首选不是绿宝石、第二件是绿宝石：第二件提成首选并清空第二件。 */
        PROMOTE_B_TO_A
    }

    /**
     * @param baseIsEmerald 首选槽是否为绿宝石
     * @param hasCostB     是否存在第二价格槽
     * @param costBIsEmerald 第二价格槽是否为绿宝石（{@code hasCostB} 为 false 时忽略）
     */
    public static Decision decide(boolean baseIsEmerald, boolean hasCostB, boolean costBIsEmerald) {
        if (baseIsEmerald) {
            return hasCostB && !costBIsEmerald ? Decision.DROP_B : Decision.UNCHANGED;
        }
        if (hasCostB && costBIsEmerald) {
            return Decision.PROMOTE_B_TO_A;
        }
        return Decision.UNCHANGED;
    }

    private VillagerTradeCostRules() {
    }
}