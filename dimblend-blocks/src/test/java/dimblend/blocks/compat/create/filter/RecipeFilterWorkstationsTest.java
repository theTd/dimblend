package dimblend.blocks.compat.create.filter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import net.minecraft.SharedConstants;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CookingBookCategory;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeInput;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SmeltingRecipe;
import net.minecraft.world.item.crafting.SmithingTransformRecipe;
import net.minecraft.world.level.Level;
import net.neoforged.fml.loading.LoadingModList;

/**
 * 工作站分档表的口径测试：三档互斥、原版手工站点认全、"内容过多"优先于"手工"。
 *
 * <p>分档错了的后果不是崩溃，而是玩家右键出一个<b>错误的白名单</b>——把 Create 机械能全自动做的
 * 配方当成"这站要的材料"记下来，或者把工作台上万个配方塞进一个过滤器。所以这层只做纯函数
 * （喂方块 id → 档位），不碰世界。</p>
 */
class RecipeFilterWorkstationsTest {

    @BeforeAll
    static void bootstrapRegistries() {
        if (LoadingModList.get() == null) {
            LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        }
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static ResourceLocation id(String value) {
        return ResourceLocation.parse(value);
    }

    /** 原版手工站点：工作台之外都按各自炉子/切片机的配方类型走手工档。 */
    @Test
    void vanillaManualStationsAreManualExceptTheCraftingTable() {
        for (String block : List.of("minecraft:smithing_table", "minecraft:furnace", "minecraft:blast_furnace",
                "minecraft:smoker", "minecraft:campfire", "minecraft:stonecutter", "minecraft:brewing_stand")) {
            assertEquals(RecipeFilterWorkstations.Kind.MANUAL, RecipeFilterWorkstations.classify(id(block)),
                    block + " 应该是手工站点");
        }
        assertEquals(RecipeFilterWorkstations.Kind.TOO_MANY_RECIPES,
                RecipeFilterWorkstations.classify(id("minecraft:crafting_table")),
                "工作台的配方表列不完，按用户口径改成'内容过多 无法采集'");
        assertEquals(RecipeFilterWorkstations.Kind.TOO_MANY_RECIPES,
                RecipeFilterWorkstations.classify(id("minecraft:crafter")),
                "合成器同样是自动配方表，采集没有意义");
    }

    /** 原版手工站点引用的配方类型必须真的注册过（写错 id 会让采集永远空表）。 */
    @Test
    void vanillaManualStationsPointAtRegisteredRecipeTypes() {
        for (String block : List.of("minecraft:smithing_table", "minecraft:furnace", "minecraft:blast_furnace",
                "minecraft:smoker", "minecraft:campfire", "minecraft:stonecutter")) {
            List<ResourceLocation> types = RecipeFilterWorkstations.recipeTypesFor(id(block));
            assertFalse(types.isEmpty(), block + " 必须至少挂一条配方类型");
            for (ResourceLocation type : types) {
                assertTrue(BuiltInRegistries.RECIPE_TYPE.containsKey(type),
                        block + " 指向的配方类型没注册: " + type);
            }
        }
        assertEquals(Set.of(id("minecraft:campfire_cooking")),
                new HashSet<>(RecipeFilterWorkstations.recipeTypesFor(id("minecraft:campfire"))));
        assertEquals(Set.of(id("minecraft:smelting")),
                new HashSet<>(RecipeFilterWorkstations.recipeTypesFor(id("minecraft:furnace"))),
                "熔炉只烧 smelting，混进 blasting/smoking 会列出站点做不了的材料");
        assertEquals(Set.of(id("minecraft:smithing")),
                new HashSet<>(RecipeFilterWorkstations.recipeTypesFor(id("minecraft:smithing_table"))));
        assertEquals(RecipeType.SMITHING, BuiltInRegistries.RECIPE_TYPE.get(id("minecraft:smithing")));
    }

    /** 森罗物语的站点：厨房/酒馆/国味/世界名酒，国味冰箱一台吃两条类型。 */
    @Test
    void kaleidoscopeStationsCarryTheirOwnRecipeTypes() {
        assertEquals(RecipeFilterWorkstations.Kind.MANUAL,
                RecipeFilterWorkstations.classify(id("kaleidoscope_cookery:pot")));
        assertEquals(List.of(id("kaleidoscope_cookery:pot"), id("kaleidoscope_cookery:flex_pot")),
                RecipeFilterWorkstations.recipeTypesFor(id("kaleidoscope_cookery:pot")),
                "厨房的 pot / flex_pot 是两套 JSON 结构，两条都要扫（详见 kaleidoscopeStationsMapToTheirSerializers）");
        assertEquals(Set.of(id("kaleidoscope_chinesefood:freezing"), id("kaleidoscope_chinesefood:refrigerating")),
                new HashSet<>(RecipeFilterWorkstations.recipeTypesFor(id("kaleidoscope_chinesefood:freezer"))),
                "国味的冷藏/冷冻是两条类型，缺一条就少一半素材");
        assertEquals(RecipeFilterWorkstations.Kind.MANUAL,
                RecipeFilterWorkstations.classify(id("kaleidoscope_world_liquor:freezer")));
    }

    /** TaCZ：配件台可采（用户点名要加），枪械台配方上千条 → 内容过多。 */
    @Test
    void taczTablesSplitBetweenManualAndTooMany() {
        assertEquals(RecipeFilterWorkstations.Kind.MANUAL,
                RecipeFilterWorkstations.classify(id("tacz:workbench_c")),
                "枪械配件台（做弹匣/瞄准镜的那个）必须能采集");
        assertTrue(RecipeFilterWorkstations.manualWorkstations().contains(id("tacz:workbench_c")));
        assertEquals(RecipeFilterWorkstations.Kind.TOO_MANY_RECIPES,
                RecipeFilterWorkstations.classify(id("tacz:gun_smith_table")));
    }

    /** Create 机械一律"自动化合成站不可采集"；Design n Decor 的磨盘同档。 */
    @Test
    void createMachinesAreRejectedAsAutomated() {
        for (String block : List.of("create:mechanical_press", "create:mechanical_mixer", "create:millstone",
                "create:encased_fan", "create:deployer", "create:spout", "create:basin",
                "create:mechanical_crafter", "dndecor:iron_millstone")) {
            assertEquals(RecipeFilterWorkstations.Kind.AUTOMATED_CREATE, RecipeFilterWorkstations.classify(id(block)),
                    block + " 应该归自动化档");
        }
        assertEquals(RecipeFilterWorkstations.Kind.AUTOMATED_CREATE,
                RecipeFilterWorkstations.classify(id("dndecor:any_name_millstone")),
                "Design n Decor 的 22 台磨盘靠 *_millstone 后缀兜底");
        assertEquals(RecipeFilterWorkstations.Kind.UNSUPPORTED,
                RecipeFilterWorkstations.classify(id("minecraft:stone")),
                "不认识就明确 UNSUPPORTED，右键让回给方块本身");
    }

    /** 拆解类工作台（Chipped）同样是"内容过多"。 */
    @Test
    void chippedWorkbenchesAreTooMany() {
        assertEquals(RecipeFilterWorkstations.Kind.TOO_MANY_RECIPES,
                RecipeFilterWorkstations.classify(id("chipped:botanist_workbench")));
    }

    /** 三档互斥：不可能既是手工站点又要求"内容过多"，或既是手工又归自动化。 */
    @Test
    void theThreeTiersAreDisjoint() {
        for (ResourceLocation block : RecipeFilterWorkstations.manualWorkstations()) {
            assertFalse(RecipeFilterWorkstations.tooManyWorkstations().contains(block),
                    block + " 同时出现在手工与'内容过多'两张表里");
            assertFalse(RecipeFilterWorkstations.classify(block) == RecipeFilterWorkstations.Kind.AUTOMATED_CREATE,
                    block + " 同时被当成手工与自动化");
            assertEquals(RecipeFilterWorkstations.Kind.MANUAL, RecipeFilterWorkstations.classify(block));
        }
        for (ResourceLocation block : RecipeFilterWorkstations.tooManyWorkstations()) {
            assertEquals(RecipeFilterWorkstations.Kind.TOO_MANY_RECIPES, RecipeFilterWorkstations.classify(block));
        }
    }

    /**
     * 手工站点与自动化类型的交集只能是原版烟熏/熔炼这两条。
     *
     * <p>{@code create:*} 的加工类型是"机器全自动"的判据，绝不该同时是手工站点要扫的表；唯一的
     * 例外是 {@code minecraft:smoking} / {@code minecraft:blasting}——烟熏炉、高炉自己就是手工站点，
     * 而鼓风机吹批量走的是同样两条原版类型，两边都成立。</p>
     */
    @Test
    void manualRecipeTypesOverlapAutomatedOnlyOnVanillaCooking() {
        Set<ResourceLocation> automated = RecipeFilterWorkstations.automatedRecipeTypes();

        Set<ResourceLocation> shared = new HashSet<>();
        for (ResourceLocation block : RecipeFilterWorkstations.manualWorkstations()) {
            for (ResourceLocation type : RecipeFilterWorkstations.recipeTypesFor(block)) {
                if (automated.contains(type)) {
                    shared.add(type);
                }
            }
        }
        assertEquals(Set.of(id("minecraft:smoking"), id("minecraft:blasting")), shared,
                "除了烟熏/熔炼这两条原版类型，手工表与自动化表不许有任何交集");

        for (ResourceLocation type : shared) {
            assertFalse("create".equals(type.getNamespace()), "create:* 类型不许出现在手工表里");
        }
        // 孤例：工作台/锻造/切片全在手工这边，不属于自动化
        assertFalse(automated.contains(id("minecraft:crafting")));
        assertFalse(automated.contains(id("minecraft:smithing")));
        assertFalse(automated.contains(id("minecraft:stonecutting")));
    }

    /**
     * 森罗全系的站点 → 序列化器映射（2026-12-14 按 jar 字节码与配方 JSON 逐个核对）。
     *
     * <p>炒锅/汤锅各挂两条序列化器：普通版与 flex 版是两套 JSON 结构，缺一条就漏掉半个菜谱表；
     * 暮色的炎锅/炎汤锅没有自己的配方类型，直接吃厨房的；沙威玛烤叉吃原版营火。</p>
     */
    @Test
    void kaleidoscopeStationsMapToTheirSerializers() {
        assertEquals(List.of(id("kaleidoscope_cookery:pot"), id("kaleidoscope_cookery:flex_pot")),
                RecipeFilterWorkstations.recipeTypesFor(id("kaleidoscope_cookery:pot")),
                "炒锅要同时扫 pot 与 flex_pot");
        assertEquals(List.of(id("kaleidoscope_cookery:stockpot"), id("kaleidoscope_cookery:flex_stockpot")),
                RecipeFilterWorkstations.recipeTypesFor(id("kaleidoscope_cookery:stockpot")),
                "汤锅要同时扫 stockpot 与 flex_stockpot");
        assertEquals(List.of(id("kaleidoscope_cookery:pot"), id("kaleidoscope_cookery:flex_pot")),
                RecipeFilterWorkstations.recipeTypesFor(id("kaleidoscope_twilight:fiery_pot")),
                "炎锅沿用厨房的 pot/flex_pot（暮色自己的配方 JSON 里 type 就写 kaleidoscope_cookery:pot）");
        assertEquals(List.of(id("kaleidoscope_cookery:stockpot"), id("kaleidoscope_cookery:flex_stockpot")),
                RecipeFilterWorkstations.recipeTypesFor(id("kaleidoscope_twilight:fiery_stockpot")));
        for (String block : List.of("chopping_board", "millstone", "steamer", "teapot")) {
            assertEquals(List.of(id("kaleidoscope_cookery:" + block)),
                    RecipeFilterWorkstations.recipeTypesFor(id("kaleidoscope_cookery:" + block)),
                    block + " 的序列化器 id 与方块 path 同名");
        }
        assertEquals(Set.of(id("minecraft:campfire_cooking")),
                new HashSet<>(RecipeFilterWorkstations.recipeTypesFor(id("kaleidoscope_cookery:shawarma_spit"))),
                "沙威玛烤叉走原版营火配方（ShawarmaSpitBlockEntity 内部 RecipeType.CAMPFIRE_COOKING）");
        for (String block : List.of("barrel", "pressing_tub", "shaker")) {
            assertEquals(RecipeFilterWorkstations.Kind.MANUAL,
                    RecipeFilterWorkstations.classify(id("kaleidoscope_tavern:" + block)));
            assertEquals(List.of(id("kaleidoscope_tavern:" + block)),
                    RecipeFilterWorkstations.recipeTypesFor(id("kaleidoscope_tavern:" + block)));
        }
        assertEquals(RecipeFilterWorkstations.Kind.MANUAL,
                RecipeFilterWorkstations.classify(id("kaleidoscope_world_liquor:freezer")),
                "世界名酒的冰箱同时注册了 RECIPE_TYPE 与序列化器");
        // 1.1.8 里没有 bamboo_barrel 方块、也没有 bamboo_ferment 序列化器（只有一个 type 写成它的
        // 非法示例 JSON），所以不许给它建映射；将来真加了方块，这条会红，提醒重新取证。
        assertEquals(RecipeFilterWorkstations.Kind.UNSUPPORTED,
                RecipeFilterWorkstations.classify(id("kaleidoscope_world_liquor:bamboo_barrel")));
    }

    /**
     * 根因回归：<b>类型没注册、序列化器注册了</b>的配方必须能被救回来。
     *
     * <p>森罗全系的 {@code RecipeType} 只是 {@code RecipeType.simple(id)} 静态字段，从未进
     * {@code Registries.RECIPE_TYPE}，旧实现只反查类型 → 整站 0 条配方。这里用"未注册类型 +
     * 已注册序列化器"的伪配方复刻同一条路径。</p>
     */
    @Test
    void recipesWithUnregisteredTypeAreMatchedThroughTheirSerializer() {
        ResourceLocation fakeTypeId = id("dimblend_blocks:test_unregistered_type");
        RecipeType<FakeRecipe> unregistered = RecipeType.simple(fakeTypeId);
        assertNull(BuiltInRegistries.RECIPE_TYPE.getKey(unregistered),
                "前置条件：这个类型没进 RECIPE_TYPE 注册表（森罗全系的真实处境）");

        Recipe<?> recipe = new FakeRecipe(unregistered, RecipeSerializer.SMELTING_RECIPE, NonNullList.create());
        assertTrue(RecipeFilterWorkstations.matchesRecipe(recipe, Set.of(id("minecraft:smelting"))),
                "类型查不到时必须回退按序列化器 id 匹配");
        assertFalse(RecipeFilterWorkstations.matchesRecipe(recipe, Set.of(id("minecraft:blasting"))),
                "序列化器不在清单里就不算命中");
        assertFalse(RecipeFilterWorkstations.matchesRecipe(recipe, Set.of()),
                "空清单恒不命中");
    }

    /**
     * 回退不许弄坏已注册类型：熔炉仍按 {@code minecraft:smelting} 命中、锻造台仍按
     * {@code minecraft:smithing} 命中，且别的站点的清单不会把它们的配方拉进来。
     */
    @Test
    void registeredVanillaTypesStillMatchByType() {
        SmeltingRecipe smelting = new SmeltingRecipe("", CookingBookCategory.MISC,
                Ingredient.of(Items.RAW_IRON), new ItemStack(Items.IRON_INGOT), 0.7F, 200);
        assertTrue(RecipeFilterWorkstations.matchesRecipe(smelting, Set.of(id("minecraft:smelting"))));
        assertFalse(RecipeFilterWorkstations.matchesRecipe(smelting, Set.of(id("minecraft:blasting"))),
                "熔炉不该把高炉配方算进来");

        SmithingTransformRecipe smithing = new SmithingTransformRecipe(
                Ingredient.of(Items.NETHERITE_UPGRADE_SMITHING_TEMPLATE),
                Ingredient.of(Items.DIAMOND_SWORD),
                Ingredient.of(Items.NETHERITE_INGOT),
                new ItemStack(Items.NETHERITE_SWORD));
        assertTrue(RecipeFilterWorkstations.matchesRecipe(smithing, Set.of(id("minecraft:smithing"))),
                "锻造台的清单写的是配方类型 minecraft:smithing");
        assertFalse(RecipeFilterWorkstations.matchesRecipe(smithing, Set.of(id("minecraft:smelting"))),
                "别的站点的清单不许把锻造配方拉进来");
        // 说明：清单里的 id 既可以是类型 id 也可以是序列化器 id，所以显式写
        // minecraft:smithing_transform 也会命中——这不是 bug，是"两条路都认"的必然结果；
        // 现在的站点表里没有任何站点写它，故锻造台实际仍只按类型命中。
        assertTrue(RecipeFilterWorkstations.matchesRecipe(smithing, Set.of(id("minecraft:smithing_transform"))));
    }

    /** 缝纫台：手工档，但没有配方类型（配方由 ColdSweat 的 INSULATION_ITEMS 动态生成）。 */
    @Test
    void sewingTableIsManualWithoutRecipeTypes() {
        assertEquals(RecipeFilterWorkstations.Kind.MANUAL,
                RecipeFilterWorkstations.classify(id("cold_sweat:sewing_table")));
        assertTrue(RecipeFilterWorkstations.manualWorkstations().contains(id("cold_sweat:sewing_table")));
        assertTrue(RecipeFilterWorkstations.recipeTypesFor(id("cold_sweat:sewing_table")).isEmpty(),
                "缝纫台没有 RecipeType/RecipeSerializer，采集走专用提取器，不能退回扫配方表");
    }

    /** 只有 id + 类型 + 序列化器的伪配方：只用来问 {@link RecipeFilterWorkstations#matchesRecipe}。 */
    private record FakeRecipe(RecipeType<?> type, RecipeSerializer<?> serializer, NonNullList<Ingredient> ingredients)
            implements Recipe<RecipeInput> {

        @Override
        public boolean matches(RecipeInput input, Level level) {
            return false;
        }

        @Override
        public ItemStack assemble(RecipeInput input, HolderLookup.Provider registries) {
            return ItemStack.EMPTY;
        }

        @Override
        public boolean canCraftInDimensions(int width, int height) {
            return false;
        }

        @Override
        public ItemStack getResultItem(HolderLookup.Provider registries) {
            return ItemStack.EMPTY;
        }

        @Override
        public NonNullList<Ingredient> getIngredients() {
            return this.ingredients;
        }

        @Override
        public RecipeSerializer<?> getSerializer() {
            return this.serializer;
        }

        @Override
        public RecipeType<?> getType() {
            return this.type;
        }
    }
}
