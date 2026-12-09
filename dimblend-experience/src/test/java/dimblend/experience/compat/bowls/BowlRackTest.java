package dimblend.experience.compat.bowls;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BowlRackTest {
    @BeforeAll
    static void initializeMinecraft() {
        BowlTestBootstrap.initialize();
    }

    @Test
    void onlyCeramicBowlIdCanBeInserted() {
        assertTrue(CeramicBowls.isCeramicItem(ResourceLocation.parse("yet_another_thirst:terracotta_bowl")));
        assertFalse(CeramicBowls.isCeramicItem(ResourceLocation.parse("minecraft:bowl")));
        assertFalse(CeramicBowls.isCeramicItem(ResourceLocation.parse("ecologics:coconut_husk")));
        assertFalse(CeramicBowls.isCeramicItem(ResourceLocation.parse("yet_another_thirst:terracotta_water_bowl")));
    }

    @Test
    void legacyConversionKeepsActualCountAndIsIdempotent() {
        ItemStack wooden = new ItemStack(Items.BOWL, 3);
        ItemStack converted = BowlRack.storedBowl(wooden, count -> new ItemStack(Items.FLOWER_POT, count));
        assertTrue(converted.is(Items.FLOWER_POT));
        assertEquals(3, converted.getCount());
        assertEquals(3, wooden.getCount());
        assertSame(converted, BowlRack.storedBowl(converted, count -> fail("already converted")));
        assertSame(ItemStack.EMPTY, BowlRack.storedBowl(ItemStack.EMPTY, count -> fail("empty rack")));
        assertSame(wooden, BowlRack.storedBowl(wooden, count -> ItemStack.EMPTY));
    }
}
