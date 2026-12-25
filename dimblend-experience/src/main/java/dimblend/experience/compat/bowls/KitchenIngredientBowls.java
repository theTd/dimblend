package dimblend.experience.compat.bowls;

import dimblend.experience.compat.kaleidoscope.CookedRiceBowlReturn;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Container return policy for bowl-served ingredients handed to Kaleidoscope Cookery pots.
 *
 * <p>{@code ItemUtils.getContainerItem(ItemStack)} (cookery 1.4.1) short-circuits to
 * {@code FOOD.usingConvertsTo().orElse(AIR)} as soon as the stack carries
 * {@code DataComponents.FOOD}. {@code cooked_rice} is built with the two-argument
 * {@code BowlFoodOnlyItem(food, Items.BOWL)}, which only sets {@code craftRemainder} and leaves
 * {@code usingConvertsTo} empty, so the pot sees a container-less food even though it was served
 * in a bowl. The kitchen mixins hand that raw answer in here:</p>
 * <ul>
 *   <li>a bowl-served ingredient carrying the ceramic marker returns the terracotta bowl instead
 *       of nothing, and its marker is stripped before the pot stores it;</li>
 *   <li>a wooden serving keeps returning nothing (the wooden bowl stays disposable);</li>
 *   <li>every other container (bucket, glass bottle, ...) passes through untouched.</li>
 * </ul>
 */
public final class KitchenIngredientBowls {

    private KitchenIngredientBowls() {}

    /**
     * Outcome of a pot ingredient's container computation.
     *
     * @param container   the item the pot hands back to the player ({@link Items#AIR} for none)
     * @param ceramicBowl whether the ingredient was served in a terracotta bowl
     */
    public record Resolution(Item container, boolean ceramicBowl) {
        /** Whether the cooked stack must be stored without the {@code ceramic_bowl} marker. */
        public boolean stripMarker() {
            return ceramicBowl;
        }
    }

    /**
     * Decides the container return for one pot ingredient.
     *
     * @param ingredient the stack being added to the pot
     * @param container  what {@code ItemUtils.getContainerItem(ingredient)} reported
     */
    public static Resolution resolve(ItemStack ingredient, Item container) {
        if (!isBowlServed(ingredient, container)) {
            return new Resolution(container, false);
        }
        if (!CeramicBowls.isMarked(ingredient)) {
            return new Resolution(Items.AIR, false);
        }
        return new Resolution(CeramicBowls.emptyBowl(1).getItem(), true);
    }

    /**
     * Whether the ingredient was served in a bowl (wooden or terracotta). Besides the container
     * cookery reports ({@link Items#BOWL}), a bowl serving can hide behind {@code container == AIR}:
     * foods that only declare their bowl as a crafting remainder (two-argument
     * {@code BowlFoodOnlyItem}, e.g. {@code cooked_rice}) hit the food branch of
     * {@code getContainerItem} before the remainder is ever consulted.
     */
    public static boolean isBowlServed(ItemStack ingredient, Item container) {
        if (container == Items.BOWL) {
            return true;
        }
        return container == Items.AIR
                && (CookedRiceBowlReturn.isCookedRice(ingredient) || hasBowlRemainder(ingredient));
    }

    private static boolean hasBowlRemainder(ItemStack ingredient) {
        return !ingredient.isEmpty()
                && ingredient.getItem().getCraftingRemainingItem(ingredient).is(Items.BOWL);
    }
}