package dimblend.experience.compat.bowls;

import dimblend.experience.compat.kaleidoscope.CookedRiceBowlReturn;
import net.minecraft.core.NonNullList;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;

import java.util.function.Supplier;

public final class BowlCrafting {
    private BowlCrafting() {}

    public static ItemStack assemble(ItemStack result, CraftingInput input) {
        for (ItemStack stack : input.items()) {
            if (CeramicBowls.bringsCeramic(stack)) {
                return CeramicBowls.mark(result);
            }
        }
        return result;
    }

    public static NonNullList<ItemStack> remainders(CraftingInput input, NonNullList<ItemStack> original) {
        return remainders(input, original, () -> CeramicBowls.emptyBowl(1));
    }

    static NonNullList<ItemStack> remainders(CraftingInput input, NonNullList<ItemStack> original,
                                            Supplier<ItemStack> emptyBowl) {
        // One input ceramic bowl becomes the output's bowl. Each additional one returns to its input slot.
        boolean keptByOutput = false;
        NonNullList<ItemStack> updated = NonNullList.withSize(input.size(), ItemStack.EMPTY);
        for (int slot = 0; slot < input.size(); slot++) {
            ItemStack ingredient = input.getItem(slot);
            ItemStack remainder = original.get(slot);
            if (CeramicBowls.bringsCeramic(ingredient)) {
                if (!keptByOutput) {
                    keptByOutput = true;
                    remainder = ItemStack.EMPTY;
                } else {
                    remainder = emptyBowl.get();
                }
            } else if (remainder.is(Items.BOWL) && (CookedRiceBowlReturn.isCookedRice(ingredient)
                    || !ingredient.is(Items.BOWL))) {
                remainder = ItemStack.EMPTY;
            }
            updated.set(slot, remainder);
        }
        return updated;
    }
}
