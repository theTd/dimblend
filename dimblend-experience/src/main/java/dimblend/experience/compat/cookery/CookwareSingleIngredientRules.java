package dimblend.experience.compat.cookery;

import java.util.List;

/**
 * Pure rules for the non-stove single-ingredient restriction on pot / stockpot.
 *
 * <p>When the cookware is NOT heated by an actual stove ({@code lit=true} on one of the five
 * stoves), it may only hold a single ingredient type at a time: every non-empty existing input
 * must be the same item as the candidate. Matching follows vanilla {@code ItemStack#isSameItem}
 * semantics (item identity only, components ignored).</p>
 *
 * <p>Stove heat and Twilight fiery pot / fiery stockpot are exempt and keep vanilla multi-ingredient
 * behavior. When refused, callers send the actionbar text {@link #INSUFFICIENT_HEAT_KEY}
 * (「热量不够」) and return {@code ItemInteractionResult.CONSUME} so the held food is not eaten or
 * placed by the vanilla fallthrough.</p>
 */
public final class CookwareSingleIngredientRules {

    /** Follows vanilla {@code ItemStack#isSameItem}: compare items only, ignore components. */
    public static final boolean SINGLE_INGREDIENT_MATCH_COMPONENTS = false;

    public static final String INSUFFICIENT_HEAT_KEY =
            "tip.dimblend_experience.cookware.insufficient_heat";

    public static final String INGREDIENT_CONTAINER_TAG_ID = "kaleidoscope_cookery:ingredient_container";
    public static final String OIL_TAG_ID = "kaleidoscope_cookery:oil";
    public static final String KITCHEN_SHOVEL_TAG_ID = "kaleidoscope_cookery:kitchen_shovel";
    public static final String INGREDIENT_BLOCKLIST_TAG_ID = "kaleidoscope_cookery:ingredient_blocklist";
    public static final String POT_BLOCK_ID = "kaleidoscope_cookery:pot";
    public static final String STOCKPOT_BLOCK_ID = "kaleidoscope_cookery:stockpot";
    public static final String STOCKPOT_LID_ITEM_ID = "kaleidoscope_cookery:stockpot_lid";
    public static final String OIL_POT_ITEM_ID = "kaleidoscope_cookery:oil_pot";
    /** {@code IPot.FINISHED} (2) / {@code IStockpot.COOKING} (2): no ingredient insertion from here on. */
    public static final int FINISHED_STATUS_THRESHOLD = 2;

    public enum Decision {
        ALLOW,
        BLOCK_INSUFFICIENT_HEAT
    }

    /**
     * @param heatedByStove true when the block below is one of the five stoves (lit, not smoldering)
     * @param fieryExempt   true for Twilight fiery pot / fiery stockpot
     * @param existingItemIds registry ids of the current input slots ({@code ""} for empty slots)
     * @param candidateItemId registry id of the item being inserted ({@code ""} for empty hand)
     */
    public static Decision decide(
            boolean heatedByStove,
            boolean fieryExempt,
            List<String> existingItemIds,
            String candidateItemId) {
        if (heatedByStove || fieryExempt) {
            return Decision.ALLOW;
        }
        if (candidateItemId == null || candidateItemId.isEmpty()) {
            return Decision.ALLOW;
        }
        if (existingItemIds == null) {
            return Decision.ALLOW;
        }
        for (String existing : existingItemIds) {
            if (existing == null || existing.isEmpty()) {
                continue;
            }
            if (!existing.equals(candidateItemId)) {
                return Decision.BLOCK_INSUFFICIENT_HEAT;
            }
        }
        return Decision.ALLOW;
    }

    public static boolean shouldBlock(
            boolean heatedByStove,
            boolean fieryExempt,
            List<String> existingItemIds,
            String candidateItemId) {
        return decide(heatedByStove, fieryExempt, existingItemIds, candidateItemId)
                == Decision.BLOCK_INSUFFICIENT_HEAT;
    }

    /**
     * Interactions that belong to other cookery code paths (taking food with a container, pouring
     * oil, using the kitchen shovel) and must never be intercepted by the cold-pot early guard.
     */
    public static boolean isExcludedFromColdPotGuard(
            boolean ingredientContainer, boolean oil, boolean kitchenShovel) {
        return ingredientContainer || oil || kitchenShovel;
    }

    /**
     * Early cold-pot guard evaluated before {@code IPot#hasHeatSource}: a second ingredient type on
     * a pot that already holds an ingredient is refused with「热量不够」before vanilla's
     * {@code need_lit_stove} FAIL (which would otherwise fall through to {@code ItemStack#useOn}
     * and eat/place the held item). Containers, oil and kitchen shovels stay on the vanilla path.
     */
    public static boolean shouldBlockColdPotIngredient(
            boolean heatedByStove,
            boolean fieryExempt,
            List<String> existingItemIds,
            String candidateItemId,
            boolean ingredientContainer,
            boolean oil,
            boolean kitchenShovel) {
        if (isExcludedFromColdPotGuard(ingredientContainer, oil, kitchenShovel)) {
            return false;
        }
        return shouldBlock(heatedByStove, fieryExempt, existingItemIds, candidateItemId);
    }

    /** Cookery pot / stockpot block ids handled by the event-stage single-ingredient guard. */
    public static boolean isPotOrStockpotBlockId(String blockId) {
        return POT_BLOCK_ID.equals(blockId) || STOCKPOT_BLOCK_ID.equals(blockId);
    }

    /** First non-empty ingredient id among the input slots, or {@code ""} when none. */
    public static String firstExistingIngredientId(List<String> existingItemIds) {
        if (existingItemIds == null) {
            return "";
        }
        for (String existing : existingItemIds) {
            if (existing != null && !existing.isEmpty()) {
                return existing;
            }
        }
        return "";
    }

    /**
     * Interactions owned by other cookery code paths and never intercepted by the event-stage
     * pot guard: taking food with a container, pouring oil (oil item / oil pot), using the kitchen
     * shovel or placing/removing the stockpot lid.
     */
    public static boolean isExcludedFromPotEventGuard(
            boolean ingredientContainer, boolean oil, boolean kitchenShovel, boolean stockpotLid) {
        return ingredientContainer || oil || kitchenShovel || stockpotLid;
    }

    /**
     * Whether the held stack is something cookery would treat as a second ingredient type at the
     * event stage. Excluded are empty hands, take containers (bucket/bowl/glass bottle), oil / oil
     * pot, kitchen shovel, stockpot lid and the {@code ingredient_blocklist} tag (tools, armor,
     * buckets, shulker boxes, recipe items …). Plain building blocks (cobblestone, torch, another
     * pot) are not candidates so sneaking still places them; food BlockItems (non-null
     * {@code FoodProperties}, {@code Items.CAKE} and edible-crop seeds) and ordinary food are.
     */
    public static boolean isPotEventStageCandidate(
            boolean empty,
            boolean ingredientContainer,
            boolean oil,
            boolean kitchenShovel,
            boolean stockpotLid,
            boolean ingredientBlocklist,
            boolean blockItem,
            boolean foodComponent,
            boolean cakeOrEdibleSeed) {
        if (empty || isExcludedFromPotEventGuard(ingredientContainer, oil, kitchenShovel, stockpotLid)) {
            return false;
        }
        if (ingredientBlocklist) {
            return false;
        }
        if (blockItem && !(foodComponent || cakeOrEdibleSeed)) {
            return false;
        }
        return foodComponent || cakeOrEdibleSeed;
    }

    /**
     * Event-stage ({@code PlayerInteractEvent.RightClickBlock}) guard for pot / stockpot: rejects a
     * second ingredient type when the cookware already holds an ingredient, is not stove-heated and
     * is not a Twilight fiery pot. Applies to main and off hand, sneaking or not. Status
     * {@code >= 2} (finished / take-product stage) is never intercepted so taking dishes works.
     */
    public static boolean shouldRejectPotRightClick(
            String blockId,
            boolean fieryExempt,
            boolean heatedByStove,
            int status,
            List<String> existingItemIds,
            String candidateItemId,
            boolean candidateEmpty,
            boolean ingredientContainer,
            boolean oil,
            boolean kitchenShovel,
            boolean stockpotLid,
            boolean ingredientBlocklist,
            boolean blockItem,
            boolean foodComponent,
            boolean cakeOrEdibleSeed) {
        if (!isPotOrStockpotBlockId(blockId) || fieryExempt || heatedByStove) {
            return false;
        }
        if (status >= FINISHED_STATUS_THRESHOLD) {
            return false;
        }
        if (candidateEmpty || candidateItemId == null || candidateItemId.isEmpty()) {
            return false;
        }
        if (!isPotEventStageCandidate(candidateEmpty, ingredientContainer, oil, kitchenShovel, stockpotLid,
                ingredientBlocklist, blockItem, foodComponent, cakeOrEdibleSeed)) {
            return false;
        }
        if (firstExistingIngredientId(existingItemIds).isEmpty()) {
            return false;
        }
        return shouldBlock(false, false, existingItemIds, candidateItemId);
    }

    private CookwareSingleIngredientRules() {
    }
}