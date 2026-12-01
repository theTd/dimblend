package dimblend.experience.compat.sophisticated;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

public final class AnvilUpgradeItemRules {

    private static final ResourceLocation ENCHANTED_BOOK_ID =
            ResourceLocation.withDefaultNamespace("enchanted_book");

    private AnvilUpgradeItemRules() {
    }

    public static boolean isAllowedInAnvilInput(ItemStack stack) {
        return stack == null || stack.isEmpty()
                || isAllowedItemId(BuiltInRegistries.ITEM.getKey(stack.getItem()));
    }

    static boolean isAllowedItemId(ResourceLocation itemId) {
        return !ENCHANTED_BOOK_ID.equals(itemId);
    }
}
