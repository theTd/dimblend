package dimblend.experience.compat.sophisticated;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

class AnvilUpgradeItemRulesTest {

    @Test
    void rejectsEnchantedBooks() {
        assertFalse(AnvilUpgradeItemRules.isAllowedItemId(ResourceLocation.parse("minecraft:enchanted_book")));
    }

    @Test
    void allowsOrdinaryBooksAndTools() {
        assertTrue(AnvilUpgradeItemRules.isAllowedItemId(ResourceLocation.parse("minecraft:book")));
        assertTrue(AnvilUpgradeItemRules.isAllowedItemId(ResourceLocation.parse("minecraft:iron_pickaxe")));
        assertTrue(AnvilUpgradeItemRules.isAllowedItemId(ResourceLocation.parse("example:enchanted_book")));
    }

    @Test
    void allowsEmptyItemIdAndNullStack() {
        // Standalone JUnit cannot initialize ItemStack.EMPTY without the Minecraft registries.
        assertTrue(AnvilUpgradeItemRules.isAllowedItemId(ResourceLocation.parse("minecraft:air")));
        assertTrue(AnvilUpgradeItemRules.isAllowedInAnvilInput(null));
    }
}
