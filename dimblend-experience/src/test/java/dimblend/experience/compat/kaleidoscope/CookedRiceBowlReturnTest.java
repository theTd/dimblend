package dimblend.experience.compat.kaleidoscope;

import dimblend.experience.compat.bowls.BowlTestBootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;

class CookedRiceBowlReturnTest {
    @BeforeAll
    static void initializeMinecraft() {
        BowlTestBootstrap.initialize();
    }

    @Test
    void missingCookedRiceDoesNotMatchOtherFoodsOrEmptySlots() {
        assertFalse(CookedRiceBowlReturn.isCookedRice(Items.MUSHROOM_STEW.getDefaultInstance()));
        assertFalse(CookedRiceBowlReturn.isCookedRice(ItemStack.EMPTY));
    }
}
