package dimblend.experience.exploration;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dimblend.experience.exploration.VillagerTradeCostRules.Decision;
import org.junit.jupiter.api.Test;

/**
 * 只收绿宝石规则的纯函数契约：{@code MerchantOffer} 构造器在单测 JVM 里会触发
 * {@code ItemStack.<clinit>} → {@code BuiltInRegistries}「未 bootstrap」报错，所以
 * 能测的判定全部收在 {@link VillagerTradeCostRules} 里。
 */
class VillagerTradeCostRulesTest {

    @Test
    void emeraldBaseWithNonEmeraldSecondCostDropsTheSecondCost() {
        assertEquals(Decision.DROP_B, VillagerTradeCostRules.decide(true, true, false),
                "绿宝石 + 非绿宝石第二件 → 丢掉第二件");
    }

    @Test
    void nonEmeraldBaseWithEmeraldSecondCostPromotesTheEmerald() {
        assertEquals(Decision.PROMOTE_B_TO_A, VillagerTradeCostRules.decide(false, true, true),
                "非绿宝石首选 + 绿宝石第二件 → 绿宝石提成首选");
    }

    @Test
    void emeraldBaseWithEmeraldSecondCostIsLeftAlone() {
        assertEquals(Decision.UNCHANGED, VillagerTradeCostRules.decide(true, true, true),
                "两件都是绿宝石时已经是「只收绿宝石」，不动");
    }

    @Test
    void nonEmeraldBaseWithNonEmeraldSecondCostIsLeftAlone() {
        assertEquals(Decision.UNCHANGED, VillagerTradeCostRules.decide(false, true, false),
                "两件都不是绿宝石（物品→物品交易）不属于本规则");
    }

    @Test
    void singleEmeraldCostIsLeftAlone() {
        assertEquals(Decision.UNCHANGED, VillagerTradeCostRules.decide(true, false, false),
                "只有绿宝石一件价格时不动");
        assertEquals(Decision.UNCHANGED, VillagerTradeCostRules.decide(true, false, true),
                "没有第二件时，第二件的绿宝石标记不影响判定");
    }

    @Test
    void singleNonEmeraldCostIsLeftAlone() {
        assertEquals(Decision.UNCHANGED, VillagerTradeCostRules.decide(false, false, false),
                "只有非绿宝石一件价格、且没有绿宝石可用时不动");
        assertEquals(Decision.UNCHANGED, VillagerTradeCostRules.decide(false, false, true),
                "没有第二件时，第二件的绿宝石标记不影响判定");
    }
}