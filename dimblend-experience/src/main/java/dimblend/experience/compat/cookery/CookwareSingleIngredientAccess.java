package dimblend.experience.compat.cookery;

import java.util.List;
import net.minecraft.world.item.ItemStack;

/**
 * Duck interface added to Cookery's Pot / Stockpot block entities by the single-ingredient mixins,
 * exposing their current input slots to the block-level {@code useItemOn} interceptors without
 * referencing Cookery types at compile time.
 */
public interface CookwareSingleIngredientAccess {

    List<ItemStack> dimblend$getInputsForRule();

    /** Cookery {@code getStatus()} ({@code IPot}/{@code IStockpot} constants; >= 2 = finished/cooking stage). */
    int dimblend$getStatusForRule();
}