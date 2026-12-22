package dimblend.experience.compat.cookery;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.Tags;

/**
 * Runtime glue for the non-stove single-ingredient restriction (kept outside {@link CookwareSingleIngredientRules}
 * so the rules stay pure and unit-testable).
 */
public final class CookwareSingleIngredientGate {

    public static final TagKey<Item> INGREDIENT_CONTAINER_TAG = TagKey.create(
            Registries.ITEM, ResourceLocation.parse(CookwareSingleIngredientRules.INGREDIENT_CONTAINER_TAG_ID));
    public static final TagKey<Item> OIL_TAG = TagKey.create(
            Registries.ITEM, ResourceLocation.parse(CookwareSingleIngredientRules.OIL_TAG_ID));
    public static final TagKey<Item> KITCHEN_SHOVEL_TAG = TagKey.create(
            Registries.ITEM, ResourceLocation.parse(CookwareSingleIngredientRules.KITCHEN_SHOVEL_TAG_ID));
    public static final TagKey<Item> INGREDIENT_BLOCKLIST_TAG = TagKey.create(
            Registries.ITEM, ResourceLocation.parse(CookwareSingleIngredientRules.INGREDIENT_BLOCKLIST_TAG_ID));

    /**
     * Whether inserting {@code candidate} into the pot/stockpot at {@code pos} must be blocked.
     * Stove heat comes strictly from {@link CookwareHeatRules#isLitStove(BlockState)} (the five stoves
     * with {@code lit=true} and not smoldering); Twilight fiery pot / fiery stockpot are exempt.
     */
    public static boolean blocks(
            Level level,
            BlockPos pos,
            BlockState selfState,
            List<ItemStack> inputs,
            ItemStack candidate) {
        if (candidate == null || candidate.isEmpty()) {
            return false;
        }
        boolean heatedByStove = CookwareHeatRules.isLitStove(level.getBlockState(pos.below()));
        boolean fieryExempt = CookwareHeatRules.isFieryPotBlock(selfState);
        return CookwareSingleIngredientRules.shouldBlock(
                heatedByStove, fieryExempt, existingIds(inputs), itemId(candidate));
    }

    /**
     * Cold-pot early guard used before {@code IPot#hasHeatSource}: same single-ingredient rule, but
     * ignores container / oil / kitchen-shovel stacks so those vanilla cookery paths stay untouched.
     */
    public static boolean blocksColdPotCandidate(
            Level level,
            BlockPos pos,
            BlockState selfState,
            List<ItemStack> inputs,
            ItemStack candidate) {
        if (candidate == null || candidate.isEmpty()) {
            return false;
        }
        boolean container = candidate.is(INGREDIENT_CONTAINER_TAG);
        boolean oil = candidate.is(OIL_TAG);
        boolean shovel = candidate.is(KITCHEN_SHOVEL_TAG);
        if (CookwareSingleIngredientRules.isExcludedFromColdPotGuard(container, oil, shovel)) {
            return false;
        }
        boolean heatedByStove = CookwareHeatRules.isLitStove(level.getBlockState(pos.below()));
        boolean fieryExempt = CookwareHeatRules.isFieryPotBlock(selfState);
        return CookwareSingleIngredientRules.shouldBlockColdPotIngredient(
                heatedByStove, fieryExempt, existingIds(inputs), itemId(candidate), container, oil, shovel);
    }

    /** Actionbar reminder「热量不够」; callers guard {@code !level.isClientSide} and {@code instanceof Player}. */
    public static void notifyInsufficientHeat(Player player) {
        if (player == null) {
            return;
        }
        player.displayClientMessage(
                Component.translatable(CookwareSingleIngredientRules.INSUFFICIENT_HEAT_KEY), true);
    }

    /**
     * Event-stage candidate classification for {@code RightClickBlock}. Mirrors cookery's
     * {@code addIngredient} admission only for food-like stacks: food ({@code DataComponents.FOOD}),
     * cake (a food BlockItem without vanilla FoodProperties) and edible-crop seeds ({@code c:seeds}).
     * Plain non-food BlockItems (cobblestone, torch, another pot) are NOT candidates so sneak
     * placement against a pot keeps working, and neither are {@code ingredient_blocklist} items,
     * take containers, oil / oil pot, kitchen shovel or stockpot lid.
     */
    public static boolean isPotEventStageCandidate(ItemStack held) {
        if (held == null || held.isEmpty()) {
            return false;
        }
        String id = itemId(held);
        boolean ingredientContainer = held.is(INGREDIENT_CONTAINER_TAG);
        boolean oil = held.is(OIL_TAG) || CookwareSingleIngredientRules.OIL_POT_ITEM_ID.equals(id);
        boolean kitchenShovel = held.is(KITCHEN_SHOVEL_TAG);
        boolean stockpotLid = CookwareSingleIngredientRules.STOCKPOT_LID_ITEM_ID.equals(id);
        boolean ingredientBlocklist = held.is(INGREDIENT_BLOCKLIST_TAG);
        boolean blockItem = held.getItem() instanceof BlockItem;
        boolean foodComponent = held.has(DataComponents.FOOD);
        boolean cakeOrEdibleSeed = held.is(Items.CAKE) || held.is(Tags.Items.SEEDS);
        return CookwareSingleIngredientRules.isPotEventStageCandidate(
                false, ingredientContainer, oil, kitchenShovel, stockpotLid, ingredientBlocklist,
                blockItem, foodComponent, cakeOrEdibleSeed);
    }

    /**
     * Event-stage pot / stockpot guard called from {@code PlayerInteractEvent.RightClickBlock}.
     * Runs for both hands and whether or not the player is sneaking: cookery's block-level
     * {@code useItemOn} early-returns for the off hand and NeoForge skips block use while sneaking,
     * which otherwise lets a second food type be eaten or placed as a block beside the pot.
     */
    public static boolean shouldRejectPotRightClick(
            Level level, BlockPos pos, BlockState selfState, int status, List<ItemStack> inputs, ItemStack held) {
        if (held == null || held.isEmpty()) {
            return false;
        }
        String blockId = BuiltInRegistries.BLOCK.getKey(selfState.getBlock()).toString();
        if (!CookwareSingleIngredientRules.isPotOrStockpotBlockId(blockId)) {
            return false;
        }
        String candidateId = itemId(held);
        boolean heatedByStove = CookwareHeatRules.isLitStove(level.getBlockState(pos.below()));
        boolean fieryExempt = CookwareHeatRules.isFieryPotBlock(selfState);
        boolean ingredientContainer = held.is(INGREDIENT_CONTAINER_TAG);
        boolean oil = held.is(OIL_TAG) || CookwareSingleIngredientRules.OIL_POT_ITEM_ID.equals(candidateId);
        boolean kitchenShovel = held.is(KITCHEN_SHOVEL_TAG);
        boolean stockpotLid = CookwareSingleIngredientRules.STOCKPOT_LID_ITEM_ID.equals(candidateId);
        boolean ingredientBlocklist = held.is(INGREDIENT_BLOCKLIST_TAG);
        boolean blockItem = held.getItem() instanceof BlockItem;
        boolean foodComponent = held.has(DataComponents.FOOD);
        boolean cakeOrEdibleSeed = held.is(Items.CAKE) || held.is(Tags.Items.SEEDS);
        return CookwareSingleIngredientRules.shouldRejectPotRightClick(
                blockId, fieryExempt, heatedByStove, status, existingIds(inputs), candidateId,
                false, ingredientContainer, oil, kitchenShovel, stockpotLid, ingredientBlocklist,
                blockItem, foodComponent, cakeOrEdibleSeed);
    }

    private static List<String> existingIds(List<ItemStack> inputs) {
        List<String> existingIds = new ArrayList<>(inputs == null ? 0 : inputs.size());
        if (inputs != null) {
            for (ItemStack input : inputs) {
                existingIds.add(input == null || input.isEmpty() ? "" : itemId(input));
            }
        }
        return existingIds;
    }

    private static String itemId(ItemStack stack) {
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    private CookwareSingleIngredientGate() {
    }
}