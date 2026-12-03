package dimblend.experience.compat.kaleidoscope;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * 米饭返碗的补丁判定：只补"缺的那一格"，别的情况一律别碰。
 *
 * <p>{@code FOOD} 的字段拷贝（营养 / 饱和度 / alwaysEdible / eatSeconds / 概率效果全保留）
 * 在纯 JUnit 里测不了：{@code FoodProperties.<clinit>} 会顺带初始化 {@code ItemStack}，
 * 后者要 {@code Bootstrap} 注册表（"Not bootstrapped"，见 {@code VillagerTradeSwapTest}）。
 * 那部分由 {@code Batch1203CompatibilityGameTests.CookedRice} 在实装注册表上断。</p>
 */
class CookedRiceBowlReturnTest {

    @Test
    void patchesOnlyWhenFoodHasNoBowlYet() {
        assertTrue(CookedRiceBowlReturn.needsBowlPatch(true, true, false), "有物品、有 FOOD、还没有转换物时必须补");
        assertFalse(CookedRiceBowlReturn.needsBowlPatch(true, true, true), "已经有转换物的食物不能改写");
    }

    @Test
    void missingItemOrMissingFoodIsLeftAlone() {
        assertFalse(CookedRiceBowlReturn.needsBowlPatch(false, true, false), "物品不在场时连 FOOD 都读不到");
        assertFalse(CookedRiceBowlReturn.needsBowlPatch(true, false, false), "拿不到 FOOD 组件时不能凭空造一个");
    }
}
