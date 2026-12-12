package dimblend.experience.food;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeInput;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.Test;

/**
 * 1212 批次 SOL 满饥饿度策略的纯规则契约：
 * 显式豁免 / 豆汁 / 烤串、自然掉落分类、放置类食物自掉落剔除、
 * 空真不受限、标签任一直达、自引用排除、多配方、战利品 JSON 递归。
 */
class SolFoodPolicyTest {
    private static final ResourceLocation FRIED_EGG = id("kaleidoscope_cookery:fried_egg");
    private static final ResourceLocation TOMATO = id("kaleidoscope_cookery:tomato");
    private static final ResourceLocation COOKED_RICE = id("kaleidoscope_cookery:cooked_rice");
    private static final ResourceLocation TOMATO_SEED = id("kaleidoscope_cookery:tomato_seed");
    private static final ResourceLocation EGG = id("minecraft:egg");
    private static final ResourceLocation WHEAT = id("minecraft:wheat");

    private static final Set<ResourceLocation> EDIBLE = Set.of(FRIED_EGG, TOMATO, COOKED_RICE);
    private static final Set<ResourceLocation> TIER_ONE = Set.of(TOMATO);
    private static final Predicate<ResourceLocation> IS_EDIBLE = EDIBLE::contains;
    private static final Predicate<ResourceLocation> IS_TIER_ONE = TIER_ONE::contains;

    private static ResourceLocation id(String value) {
        return ResourceLocation.parse(value);
    }

    @Test
    void explicitExemptionsCoverVanillaFourPlusDouzhi() {
        for (String exempt : List.of(
                "minecraft:golden_apple", "minecraft:enchanted_golden_apple",
                "minecraft:chorus_fruit", "minecraft:suspicious_stew",
                "kaleidoscope_chinesefood:douzhi")) {
            assertTrue(SolFoodPolicy.isExplicitExempt(id(exempt)), exempt);
        }
        assertFalse(SolFoodPolicy.isExplicitExempt(id("minecraft:apple")));
        assertFalse(SolFoodPolicy.isExplicitExempt(null));
    }

    @Test
    void skewersKeepTheirOwnFullHungerRuleAndOtherModsAreNotExempt() {
        assertTrue(SolFoodPolicy.isSkewer(id("kaleidoscope_grilling:grilled_beef_skewer")));
        assertTrue(SolFoodPolicy.isSkewer(id("kaleidoscope_grilling:ordinary_skewer")));
        assertFalse(SolFoodPolicy.isSkewer(id("kaleidoscope_grilling:wedding_candy")),
                "蜜糖不算烤串，必须仍按普通 AE 食物处理");
        assertFalse(SolFoodPolicy.isSkewer(id("kaleidoscope_cookery:skewer_plate")),
                "只看 kaleidoscope_grilling 命名空间");
        assertFalse(SolFoodPolicy.isSkewer(null));
    }

    @Test
    void naturalDropTablesOnlyCoverBlocksEntitiesFishingAndShearing() {
        assertTrue(SolFoodPolicy.isNaturalDropTable(id("minecraft:blocks/stone")));
        assertTrue(SolFoodPolicy.isNaturalDropTable(id("kaleidoscope_cookery:blocks/tomato_crop")));
        assertTrue(SolFoodPolicy.isNaturalDropTable(id("minecraft:entities/cow")));
        assertTrue(SolFoodPolicy.isNaturalDropTable(id("minecraft:gameplay/fishing/fish")));
        assertTrue(SolFoodPolicy.isNaturalDropTable(id("minecraft:shearing/sheep")));

        assertFalse(SolFoodPolicy.isNaturalDropTable(id("minecraft:chests/simple_dungeon")));
        assertFalse(SolFoodPolicy.isNaturalDropTable(id("minecraft:archaeology/desert_pyramid")));
        assertFalse(SolFoodPolicy.isNaturalDropTable(id("minecraft:pots/trial_chambers")));
        assertFalse(SolFoodPolicy.isNaturalDropTable(id("minecraft:dispensers/mansion")));
        assertFalse(SolFoodPolicy.isNaturalDropTable(id("deeperdarker:blocks/ancient_vase")));
        assertFalse(SolFoodPolicy.isNaturalDropTable(id("minecraft:blocks/suspicious_sand")));
        assertFalse(SolFoodPolicy.isNaturalDropTable(id("minecraft:gameplay/hero_of_the_village")),
                "gameplay 下只有 fishing 算自然掉落");
        assertFalse(SolFoodPolicy.isNaturalDropTable(null));
    }

    @Test
    void placedFoodSelfDropsAreIgnoredButCropsStayDirect() {
        Set<ResourceLocation> dishDrops = Set.of(COOKED_RICE);
        Set<ResourceLocation> placedFoodItems = Set.of(COOKED_RICE);
        assertTrue(SolFoodPolicy.withoutPlacedFoodSelfDrops(dishDrops, placedFoodItems).isEmpty(),
                "放下去的菜敲掉掉自己，不算自然掉落");

        Set<ResourceLocation> cropDrops = Set.of(TOMATO);
        assertEquals(cropDrops, SolFoodPolicy.withoutPlacedFoodSelfDrops(cropDrops, placedFoodItems),
                "tomato_crop -> tomato 是作物，不是放置类食物方块，必须保持直接掉落");

        Set<ResourceLocation> mixed = Set.of(COOKED_RICE, TOMATO);
        assertEquals(Set.of(TOMATO), SolFoodPolicy.withoutPlacedFoodSelfDrops(mixed, placedFoodItems));
    }

    @Test
    void zeroEdibleIngredientsIsVacuousAndDoesNotRestrict() {
        List<Set<ResourceLocation>> recipe = List.of(Set.of(TOMATO_SEED), Set.of(WHEAT));
        assertFalse(SolFoodPolicy.recipeRestricts(FRIED_EGG, recipe, IS_TIER_ONE, IS_EDIBLE),
                "用户锁定：0 可食原料不受限");
    }

    @Test
    void ingredientsMadeOnlyOfIntermediateFoodsDoNotRestrict() {
        List<Set<ResourceLocation>> recipe = List.of(Set.of(TOMATO), Set.of(COOKED_RICE));
        assertFalse(SolFoodPolicy.recipeRestricts(FRIED_EGG, recipe, IS_TIER_ONE, IS_EDIBLE),
                "任一可食材料不直达 → 整道菜保持 alwaysEdible");
    }

    @Test
    void allEdibleIngredientsDirectRestrictsTheResult() {
        List<Set<ResourceLocation>> recipe = List.of(Set.of(TOMATO, TOMATO_SEED));
        assertTrue(SolFoodPolicy.recipeRestricts(FRIED_EGG, recipe, IS_TIER_ONE, IS_EDIBLE));
    }

    @Test
    void tagIngredientsUseAnyDirectMember() {
        // 同一个材料里既有直达的番茄又有非直达的米饭：标签是替代关系，任一成员直达即可。
        List<Set<ResourceLocation>> recipe = List.of(Set.of(COOKED_RICE, TOMATO));
        assertTrue(SolFoodPolicy.recipeRestricts(FRIED_EGG, recipe, IS_TIER_ONE, IS_EDIBLE));
    }

    @Test
    void selfReferenceInsideATagIsExcludedBeforeTheEdibleCheck() {
        // fried_egg 的配方用 #c:eggs，而 #c:eggs 里又包含 fried_egg 自己；
        // 排除自身后鸡蛋不是可食材料 → 0 可食材料 → 不受限。
        List<Set<ResourceLocation>> recipe = List.of(Set.of(EGG, FRIED_EGG));
        assertFalse(SolFoodPolicy.recipeRestricts(FRIED_EGG, recipe, IS_TIER_ONE, IS_EDIBLE));
    }

    @Test
    void anyRestrictingRecipeWinsAcrossMultipleRecipes() {
        List<List<Set<ResourceLocation>>> recipes = List.of(
                List.of(Set.of(TOMATO)),
                List.of(Set.of(COOKED_RICE)));
        assertTrue(SolFoodPolicy.tierTwoRestricted(FRIED_EGG, recipes, IS_TIER_ONE, IS_EDIBLE));

        List<List<Set<ResourceLocation>>> onlyLooseRecipes = List.of(List.of(Set.of(COOKED_RICE)));
        assertFalse(SolFoodPolicy.tierTwoRestricted(FRIED_EGG, onlyLooseRecipes, IS_TIER_ONE, IS_EDIBLE));
    }

    @Test
    void lootJsonCollectsItemsTagsNestedTablesAndChildren() {
        JsonElement json = JsonParser.parseString("""
                {"pools":[
                  {"entries":[
                    {"type":"minecraft:item","name":"minecraft:apple"},
                    {"type":"minecraft:tag","name":"c:eggs"},
                    {"type":"minecraft:loot_table","value":"minecraft:entities/cow"},
                    {"type":"minecraft:alternatives","children":[
                      {"type":"minecraft:item","name":"minecraft:bread"}
                    ]}
                  ]}
                ]}""");
        Set<ResourceLocation> collected = new HashSet<>();
        SolFoodPolicy.collectLootItemIds(json, collected,
                tag -> Set.of(EGG),
                nested -> Set.of(id("minecraft:beef")));
        assertEquals(Set.of(id("minecraft:apple"), EGG, id("minecraft:beef"), id("minecraft:bread")),
                collected);
    }

    @Test
    void lootJsonIgnoresNonStringNamesAndEmptyTables() {
        Set<ResourceLocation> collected = new HashSet<>();
        SolFoodPolicy.collectLootItemIds(JsonParser.parseString("{\"pools\":[]}"), collected,
                tag -> Set.of(), nested -> Set.of());
        assertTrue(collected.isEmpty());
        SolFoodPolicy.collectLootItemIds(JsonParser.parseString("{}"), collected,
                tag -> Set.of(), nested -> Set.of());
        assertTrue(collected.isEmpty());
    }

    @Test
    void fullHungerBlocksOnlyRestrictedFoods() {
        assertTrue(SolFoodPolicy.blocksEating(false, true), "满饥饿度 + 受限 → 拦");
        assertFalse(SolFoodPolicy.blocksEating(true, true), "还需要进食/创造模式 → 放行");
        assertFalse(SolFoodPolicy.blocksEating(false, false), "不受限的食物保持原行为");
    }

    /**
     * {@code isSpecial() == true} 但材料固定的配方（森罗厨房的锅/炖锅）必须照常进条目 2。
     *
     * <p>回归点：原来 {@code groupRecipesByResult} 用 {@code recipe.isSpecial()} 一刀切跳过，
     * 而 {@code BaseRecipe#isSpecial()} 恒为 true，于是糖醋里脊这类数据驱动的锅菜全被漏掉，
     * 满饥饿度下可以无限吃。判据改成"材料表是否为空"后，只有真正的动态配方（材料表为空）才跳过。</p>
     */
    @Test
    void specialRecipesWithFixedIngredientsAreStillIndexed() {
        FakeRecipe fixed = new FakeRecipe(NonNullList.withSize(1, Ingredient.of()), ItemStack.EMPTY, true);
        assertTrue(fixed.isSpecial(), "森罗厨房的 BaseRecipe 就是恒 true");
        assertFalse(fixed.getIngredients().isEmpty());
        assertTrue(SolFoodPolicy.hasFixedIngredients(fixed),
                "isSpecial 不影响判定：材料固定的锅菜必须被条目 2 评估");

        FakeRecipe dynamic = new FakeRecipe(NonNullList.create(), ItemStack.EMPTY, true);
        assertTrue(dynamic.isSpecial());
        assertFalse(SolFoodPolicy.hasFixedIngredients(dynamic),
                "suspicious_stew / 无固定材料的 CustomRecipe 仍然跳过");
    }

    /** 只实现判定用得到的部分：材料表 + isSpecial + 产物；其余方法不会被这些规则碰到。 */
    private record FakeRecipe(NonNullList<Ingredient> ingredients, ItemStack result, boolean special)
            implements Recipe<RecipeInput> {

        @Override
        public NonNullList<Ingredient> getIngredients() {
            return this.ingredients;
        }

        @Override
        public boolean isSpecial() {
            return this.special;
        }

        @Override
        public ItemStack getResultItem(HolderLookup.Provider registries) {
            return this.result;
        }

        @Override
        public ItemStack assemble(RecipeInput input, HolderLookup.Provider registries) {
            return this.result;
        }

        @Override
        public boolean matches(RecipeInput input, Level level) {
            return false;
        }

        @Override
        public boolean canCraftInDimensions(int width, int height) {
            return false;
        }

        @Override
        public RecipeSerializer<?> getSerializer() {
            return null;
        }

        @Override
        public RecipeType<?> getType() {
            return null;
        }
    }
}
