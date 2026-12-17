package dimblend.experience.compat.cookery;

/**
 * 茶壶「一份原料 = 4 个」的配料门槛判定（纯函数，便于单测
 * {@code TeapotIngredientRulesTest}）。
 *
 * <p>玩家手里只拿 1..3 个有效原料时，{@code TeapotBlockEntity#addIngredient} 原本会
 * 因配方 {@code matches} 数量不足而发送 {@code recipe_incorrect} 动作栏提示并返回 {@code false}；
 * 现在改为同样返回 {@code false}、不扣物品，但<strong>不发动作栏提示</strong>。</p>
 */
public final class TeapotIngredientRules {

    /** 手里物品数不足一次配料份量（>=1 且 < 要求数量）。 */
    public static boolean isInsufficientForRequiredCount(int heldCount, int requiredCount) {
        return requiredCount > 0 && heldCount > 0 && heldCount < requiredCount;
    }

    /**
     * 是否应当静默拒绝本次投料（返回 {@code false}、不提示、不扣物品）。
     *
     * @param status           茶壶状态，仅空闲（0）时投料
     * @param teapotFluidEmpty 茶壶内是否为空流体（{@code minecraft:empty}）
     * @param inputEmpty       茶壶原料槽是否为空（只有未放原料时才可能投料）
     * @param itemEmpty        玩家手中是否没有物品
     * @param heldCount        玩家手中物品数量
     * @param requiredCount    一次配料要求数量（{@code TeapotServingRules.ingredientCount()}）
     * @param hasMatchingRecipe 手中的物品是否命中了当前茶汤的茶壶配方
     */
    public static boolean shouldSilentlyRefuse(
            int status,
            boolean teapotFluidEmpty,
            boolean inputEmpty,
            boolean itemEmpty,
            int heldCount,
            int requiredCount,
            boolean hasMatchingRecipe) {
        return status == 0
                && !teapotFluidEmpty
                && inputEmpty
                && !itemEmpty
                && hasMatchingRecipe
                && isInsufficientForRequiredCount(heldCount, requiredCount);
    }

    private TeapotIngredientRules() {
    }
}