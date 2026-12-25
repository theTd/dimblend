package dimblend.experience.compat.bowls;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Pure policy for bowled foods handed to Kaleidoscope Cookery pots:
 * {@code ItemUtils.getContainerItem} answers {@code AIR} for {@code cooked_rice} (2-arg
 * {@code BowlFoodOnlyItem} only sets {@code craftRemainder}), so the pot mixins feed that raw
 * answer through {@link KitchenIngredientBowls#resolve} to tell ceramic servings apart from
 * wooden ones while leaving every other container untouched.
 *
 * <p>Cookery / YAT are not on the unit-test classpath, so the three items that carry the rules
 * ({@code cooked_rice}, a generic food with a bowl crafting remainder, {@code terracotta_bowl})
 * are registered into {@code BuiltInRegistries.ITEM} in {@code @BeforeAll} and stay for the JVM
 * lifetime, the same way {@code HotKettleBottlingRecipeTest} does it.</p>
 */
class KitchenIngredientBowlsTest {

    private static final ResourceLocation COOKED_RICE =
            ResourceLocation.parse("kaleidoscope_cookery:cooked_rice");
    private static final ResourceLocation BOWL_REMAINDER_FOOD =
            ResourceLocation.parse("dimblend_experience:test_bowl_remainder_food");
    private static final ResourceLocation TERRACOTTA_BOWL =
            ResourceLocation.parse("yet_another_thirst:terracotta_bowl");

    private static Item cookedRice;
    private static Item bowlRemainderFood;
    private static Item terracottaBowl;

    @BeforeAll
    static void initializeMinecraft() {
        BowlTestBootstrap.initialize();
        registerFakeItems();
    }

    @SuppressWarnings("unchecked")
    private static void registerFakeItems() {
        MappedRegistry<Item> registry = (MappedRegistry<Item>) (Object) BuiltInRegistries.ITEM;
        registry.unfreeze();
        try {
            cookedRice = registerIfMissing(COOKED_RICE, KitchenIngredientBowlsTest::legacyBowlFood);
            bowlRemainderFood = registerIfMissing(BOWL_REMAINDER_FOOD, KitchenIngredientBowlsTest::legacyBowlFood);
            terracottaBowl = registerIfMissing(TERRACOTTA_BOWL, () -> new Item(new Item.Properties()));
        } finally {
            registry.freeze();
        }
    }

    /** Mimics {@code new BowlFoodOnlyItem(food, Items.BOWL)}: bowl only as {@code craftRemainder}, no {@code usingConvertsTo}. */
    private static Item legacyBowlFood() {
        FoodProperties food = new FoodProperties(6, 12.0F, false, 1.6F, Optional.empty(), List.of());
        return new Item(new Item.Properties().craftRemainder(Items.BOWL).food(food));
    }

    private static Item registerIfMissing(ResourceLocation id, Supplier<Item> factory) {
        if (!BuiltInRegistries.ITEM.containsKey(id)) {
            Registry.register(BuiltInRegistries.ITEM, id, factory.get());
        }
        return BuiltInRegistries.ITEM.getOptional(id).orElseThrow();
    }

    @Test
    void markedCookedRiceReturnsTerracottaBowlEvenWhenCookeryReportsAir() {
        // ItemUtils.getContainerItem(cooked_rice) == AIR: the FOOD branch returns before craftRemainder is consulted.
        ItemStack marked = CeramicBowls.mark(new ItemStack(cookedRice));
        KitchenIngredientBowls.Resolution resolution = KitchenIngredientBowls.resolve(marked, Items.AIR);
        assertTrue(resolution.ceramicBowl());
        assertTrue(resolution.stripMarker());
        assertSame(terracottaBowl, resolution.container());
        assertTrue(CeramicBowls.isMarked(marked), "resolve must not mutate the ingredient");
    }

    @Test
    void unmarkedCookedRiceGetsNoBowlBack() {
        KitchenIngredientBowls.Resolution resolution =
                KitchenIngredientBowls.resolve(new ItemStack(cookedRice), Items.AIR);
        assertSame(Items.AIR, resolution.container());
        assertFalse(resolution.ceramicBowl());
        assertFalse(resolution.stripMarker());
    }

    @Test
    void anyFoodWithABowlCraftingRemainderFollowsTheSameRule() {
        ItemStack marked = CeramicBowls.mark(new ItemStack(bowlRemainderFood));
        KitchenIngredientBowls.Resolution ceramic = KitchenIngredientBowls.resolve(marked, Items.AIR);
        assertSame(terracottaBowl, ceramic.container());
        assertTrue(ceramic.ceramicBowl());
        assertTrue(ceramic.stripMarker());

        KitchenIngredientBowls.Resolution wooden =
                KitchenIngredientBowls.resolve(new ItemStack(bowlRemainderFood), Items.AIR);
        assertSame(Items.AIR, wooden.container());
        assertFalse(wooden.ceramicBowl());
        assertFalse(wooden.stripMarker());
    }

    @Test
    void woodenBowlServingsStayDisposableAndCeramicOnesReturnTheTerracottaBowl() {
        // MUSHROOM_STEW reports BOWL (usingConvertsTo) - the same raw answer cookery gives for single-arg BowlFoodOnlyItem.
        KitchenIngredientBowls.Resolution wooden =
                KitchenIngredientBowls.resolve(Items.MUSHROOM_STEW.getDefaultInstance(), Items.BOWL);
        assertSame(Items.AIR, wooden.container());
        assertFalse(wooden.ceramicBowl());
        assertFalse(wooden.stripMarker());

        ItemStack markedStew = CeramicBowls.mark(Items.MUSHROOM_STEW.getDefaultInstance());
        KitchenIngredientBowls.Resolution ceramic = KitchenIngredientBowls.resolve(markedStew, Items.BOWL);
        assertSame(terracottaBowl, ceramic.container());
        assertTrue(ceramic.ceramicBowl());
        assertTrue(ceramic.stripMarker());
    }

    @Test
    void nonBowlContainersAndPlainFoodsPassThroughUntouched() {
        KitchenIngredientBowls.Resolution bucket =
                KitchenIngredientBowls.resolve(Items.MILK_BUCKET.getDefaultInstance(), Items.BUCKET);
        assertSame(Items.BUCKET, bucket.container());
        assertFalse(bucket.ceramicBowl());
        assertFalse(bucket.stripMarker());

        KitchenIngredientBowls.Resolution bottle =
                KitchenIngredientBowls.resolve(Items.HONEY_BOTTLE.getDefaultInstance(), Items.GLASS_BOTTLE);
        assertSame(Items.GLASS_BOTTLE, bottle.container());
        assertFalse(bottle.ceramicBowl());

        KitchenIngredientBowls.Resolution apple =
                KitchenIngredientBowls.resolve(Items.APPLE.getDefaultInstance(), Items.AIR);
        assertSame(Items.AIR, apple.container());
        assertFalse(apple.ceramicBowl());

        // A stray marker on a non-bowl food must not grant a bowl, nor be stripped by this policy.
        KitchenIngredientBowls.Resolution markedApple =
                KitchenIngredientBowls.resolve(CeramicBowls.mark(Items.APPLE.getDefaultInstance()), Items.AIR);
        assertSame(Items.AIR, markedApple.container());
        assertFalse(markedApple.ceramicBowl());
        assertFalse(markedApple.stripMarker());
    }

    @Test
    void emptyIngredientIsNeverBowlServed() {
        KitchenIngredientBowls.Resolution empty = KitchenIngredientBowls.resolve(ItemStack.EMPTY, Items.AIR);
        assertSame(Items.AIR, empty.container());
        assertFalse(empty.ceramicBowl());
        assertFalse(KitchenIngredientBowls.isBowlServed(ItemStack.EMPTY, Items.AIR));
        assertTrue(KitchenIngredientBowls.isBowlServed(Items.APPLE.getDefaultInstance(), Items.BOWL));
    }
}