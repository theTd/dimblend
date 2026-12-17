package dimblend.experience.compat.cookery;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * 茶壶「一份原料 = 4 个」的门槛规则（Item 4 / Item 5 的纯函数部分）：
 * 手持 1..3 个有效原料时必须静默拒绝（返回 false、不提示、不扣物品），
 * 其余情况（不足 1 个、>= 4 个、状态/流体/原料槽/配方任一不满足）一律放行给原逻辑。
 */
class TeapotIngredientRulesTest {

    private static final int REQUIRED = TeapotServingRules.ingredientCount();

    @Test
    void requiredCountIsFour() {
        assertEquals(4, REQUIRED);
    }

    @Test
    void insufficientMeansHeldBetweenOneAndRequiredExclusive() {
        assertFalse(TeapotIngredientRules.isInsufficientForRequiredCount(0, REQUIRED), "空手不算「不足」");
        assertTrue(TeapotIngredientRules.isInsufficientForRequiredCount(1, REQUIRED), "1 个");
        assertTrue(TeapotIngredientRules.isInsufficientForRequiredCount(2, REQUIRED), "2 个");
        assertTrue(TeapotIngredientRules.isInsufficientForRequiredCount(3, REQUIRED), "3 个");
        assertFalse(TeapotIngredientRules.isInsufficientForRequiredCount(4, REQUIRED), "刚好 4 个可放入");
        assertFalse(TeapotIngredientRules.isInsufficientForRequiredCount(5, REQUIRED), "多出只扣 4 份");
        assertFalse(TeapotIngredientRules.isInsufficientForRequiredCount(12, REQUIRED), "旧数量 12 份");
        assertFalse(TeapotIngredientRules.isInsufficientForRequiredCount(-1, REQUIRED), "负数量");
        assertFalse(TeapotIngredientRules.isInsufficientForRequiredCount(1, 0), "非法 required");
        assertFalse(TeapotIngredientRules.isInsufficientForRequiredCount(0, 0), "非法 required");
        assertFalse(TeapotIngredientRules.isInsufficientForRequiredCount(2, -4), "负 required");
    }

    @Test
    void silentlyRefusesOnlyWhenAllConditionsHoldForOneToThreeHeld() {
        for (int held = 1; held <= 3; held++) {
            assertTrue(TeapotIngredientRules.shouldSilentlyRefuse(
                            0, false, true, false, held, REQUIRED, true),
                    "空闲 + 有水 + 原料槽空 + 有效配方 + 手持 " + held + " 个应静默拒绝");
        }
    }

    @Test
    void heldFourOrMoreIsNotRefusedAndIsLeftToVanillaIngredientDeduction() {
        for (int held : new int[] {4, 5, 12, 64}) {
            assertFalse(TeapotIngredientRules.shouldSilentlyRefuse(
                            0, false, true, false, held, REQUIRED, true),
                    "手持 " + held + " 个应放行，由原逻辑 copyWithCount(4) / shrink(4)");
        }
        assertFalse(TeapotIngredientRules.shouldSilentlyRefuse(
                0, false, true, false, 0, REQUIRED, true), "空手");
    }

    @Test
    void anyPreconditionFailureKeepsVanillaBehaviour() {
        // status != 0：原逻辑发 state_incorrect
        assertFalse(TeapotIngredientRules.shouldSilentlyRefuse(1, false, true, false, 2, REQUIRED, true));
        assertFalse(TeapotIngredientRules.shouldSilentlyRefuse(2, false, true, false, 2, REQUIRED, true));
        // 无流体：原逻辑发 no_fluid
        assertFalse(TeapotIngredientRules.shouldSilentlyRefuse(0, true, true, false, 2, REQUIRED, true));
        // 原料槽已有原料：原逻辑发 has_ingredient
        assertFalse(TeapotIngredientRules.shouldSilentlyRefuse(0, false, false, false, 2, REQUIRED, true));
        // 手里没有物品
        assertFalse(TeapotIngredientRules.shouldSilentlyRefuse(0, false, true, true, 2, REQUIRED, true));
        // 根本不是有效食材：保留 recipe_incorrect 提示
        assertFalse(TeapotIngredientRules.shouldSilentlyRefuse(0, false, true, false, 2, REQUIRED, false));
    }
}