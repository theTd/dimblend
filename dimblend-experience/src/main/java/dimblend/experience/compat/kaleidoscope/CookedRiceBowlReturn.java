package dimblend.experience.compat.kaleidoscope;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/** Cooked rice has a legacy crafting remainder instead of a food conversion. */
public final class CookedRiceBowlReturn {
    private static final ResourceLocation COOKED_RICE = ResourceLocation.parse("kaleidoscope_cookery:cooked_rice");

    private CookedRiceBowlReturn() {}

    public static boolean isCookedRice(ItemStack stack) {
        return !stack.isEmpty() && COOKED_RICE.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()));
    }
}
