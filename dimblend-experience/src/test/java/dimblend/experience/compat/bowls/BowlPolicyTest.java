package dimblend.experience.compat.bowls;

import net.minecraft.core.NonNullList;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class BowlPolicyTest {
    @BeforeAll
    static void initializeMinecraft() {
        BowlTestBootstrap.initialize();
    }

    @Test
    void ceramicIsPersistentInCopiesAndChangesStackIdentity() {
        ItemStack original = Items.MUSHROOM_STEW.getDefaultInstance();
        ItemStack ceramic = CeramicBowls.mark(original);
        assertFalse(CeramicBowls.isMarked(original));
        assertTrue(CeramicBowls.isMarked(ceramic));
        assertFalse(ItemStack.isSameItemSameComponents(original, ceramic));
        assertTrue(ItemStack.isSameItemSameComponents(ceramic, ceramic.copyWithCount(3)));
        assertTrue(ItemStack.isSameItemSameComponents(ceramic, CeramicBowls.mark(original)));
        assertFalse(CeramicBowls.isMarked(CeramicBowls.mark(ItemStack.EMPTY)));
    }

    @Test
    void alternateWoodAndCeramicServingsKeepTheSharedTemplateClean() {
        ItemStack template = Items.BEETROOT_SOUP.getDefaultInstance();
        ItemStack ceramicIngredient = CeramicBowls.mark(Items.MUSHROOM_STEW.getDefaultInstance());
        assertTrue(CeramicBowls.isMarked(CeramicBowls.serve(template, ceramicIngredient)));
        assertFalse(CeramicBowls.isMarked(CeramicBowls.serve(template, Items.BOWL.getDefaultInstance())));
        assertFalse(CeramicBowls.isMarked(template));
    }

    @Test
    void craftingKeepsOneCeramicBowlInOutputAndReturnsEachExtraAtItsSlot() {
        ItemStack dish = CeramicBowls.mark(Items.MUSHROOM_STEW.getDefaultInstance());
        ItemStack rice = CeramicBowls.mark(new ItemStack(Items.RABBIT_STEW, 5));
        ItemStack unmarked = Items.BEETROOT_SOUP.getDefaultInstance();
        ItemStack nonBowlRemainder = Items.BUCKET.getDefaultInstance();
        CraftingInput input = CraftingInput.of(2, 2, List.of(unmarked, rice, dish, dish.copy()));
        NonNullList<ItemStack> base = NonNullList.withSize(4, ItemStack.EMPTY);
        base.set(0, nonBowlRemainder);
        base.set(1, Items.BOWL.getDefaultInstance());
        base.set(2, Items.BOWL.getDefaultInstance());
        ItemStack output = BowlCrafting.assemble(unmarked, input);
        assertTrue(CeramicBowls.isMarked(output));
        assertFalse(CeramicBowls.isMarked(unmarked));

        // The third-party item is absent from the unit-test registry. Use a distinct registered item for the returned stack.
        NonNullList<ItemStack> result = BowlCrafting.remainders(input, base, Items.FLOWER_POT::getDefaultInstance);
        assertSame(nonBowlRemainder, result.get(0));
        assertTrue(result.get(1).isEmpty());
        assertTrue(result.get(2).is(Items.FLOWER_POT));
        assertEquals(1, result.get(2).getCount());
        assertTrue(result.get(3).is(Items.FLOWER_POT));
        assertTrue(base.get(1).is(Items.BOWL));
    }

    @Test
    void removingVanillaConversionKeepsAllOtherFoodProperties() {
        FoodProperties original = new FoodProperties(6, 12.0F, true, 1.2F,
                Optional.of(Items.BOWL.getDefaultInstance()), List.of());
        FoodProperties edited = CeramicBowls.withoutWoodReturn(original);
        assertTrue(edited.usingConvertsTo().isEmpty());
        assertEquals(original.nutrition(), edited.nutrition());
        assertEquals(original.saturation(), edited.saturation());
        assertEquals(original.canAlwaysEat(), edited.canAlwaysEat());
        assertEquals(original.eatSeconds(), edited.eatSeconds());
        assertEquals(original.effects(), edited.effects());

        FoodProperties bottle = new FoodProperties(1, 1.0F, false, 2.0F,
                Optional.of(Items.GLASS_BOTTLE.getDefaultInstance()), List.of());
        assertSame(bottle, CeramicBowls.withoutWoodReturn(bottle));
    }
}
