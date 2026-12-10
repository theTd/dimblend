package dimblend.experience.compat.tavern;

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.PotionItem;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;

public final class ShakerPotionRules {
    public static final boolean ALLOW_WATER_BOTTLE = false;

    public static boolean isBlockedPotion(ItemStack stack) {
        return isBlockedPotion(stack, ALLOW_WATER_BOTTLE);
    }

    static boolean isBlockedPotion(ItemStack stack, boolean allowWaterBottle) {
        if (stack.isEmpty() || !(stack.is(Items.POTION) || stack.getItem() instanceof PotionItem)) {
            return false;
        }
        PotionContents contents = stack.getOrDefault(DataComponents.POTION_CONTENTS, PotionContents.EMPTY);
        return !(allowWaterBottle && contents.is(Potions.WATER));
    }

    private ShakerPotionRules() {
    }
}
