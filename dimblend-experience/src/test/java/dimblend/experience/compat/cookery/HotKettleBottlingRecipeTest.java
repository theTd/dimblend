package dimblend.experience.compat.cookery;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.SharedConstants;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.NonNullList;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.Ingredient;
import net.neoforged.fml.loading.LoadingModList;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * 热水壶 / 浑浊热水壶的手工瓶装配方：
 * 两道 {@code _manual_only} 配方 JSON 的编解码、产物（Purity=3 水瓶，数量 3 / 1）、
 * 余项（空茶壶替换热水壶）、{@code automation_ignore} 标签、以及浑浊配方掉泥土的纯逻辑。
 *
 * <p>Cookery 不在测试 classpath 上，所以 {@code kaleidoscope_cookery:teapot} 与两个热水壶物品
 * 在 {@code @BeforeAll} 里临时注册进 {@code BuiltInRegistries.ITEM}（按注册名查表是产品代码
 * 唯一的耦合方式），测试结束不卸载（JVM 进程级，无其它用例依赖这三个 id 的缺席）。</p>
 */
class HotKettleBottlingRecipeTest {

    private static final ResourceLocation HOT_ID = ResourceLocation.fromNamespaceAndPath("dimblend_experience", "hot_kettle");
    private static final ResourceLocation MUDDY_ID = ResourceLocation.fromNamespaceAndPath("dimblend_experience", "muddy_hot_kettle");
    private static final ResourceLocation TEAPOT_ID = ResourceLocation.fromNamespaceAndPath("kaleidoscope_cookery", "teapot");

    private static Item hotKettle;
    private static Item muddyHotKettle;
    private static Item teapot;

    @BeforeAll
    static void bootstrap() {
        if (LoadingModList.get() == null) {
            LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        }
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        registerFakeItems();
    }

    /** 把两个热水壶 + Cookery 空茶壶这三个注册名挂进原版物品注册表（解冻 → 注册 → 冻结）。 */
    @SuppressWarnings("unchecked")
    private static void registerFakeItems() {
        MappedRegistry<Item> registry = (MappedRegistry<Item>) (Object) BuiltInRegistries.ITEM;
        registry.unfreeze();
        try {
            hotKettle = registerIfMissing(HOT_ID);
            muddyHotKettle = registerIfMissing(MUDDY_ID);
            teapot = registerIfMissing(TEAPOT_ID);
        } finally {
            registry.freeze();
        }
    }

    private static Item registerIfMissing(ResourceLocation id) {
        // 注意 DefaultedRegistry#get 查不到时返回默认值（air）而不是 null，必须用 containsKey 判定
        if (!BuiltInRegistries.ITEM.containsKey(id)) {
            Registry.register(BuiltInRegistries.ITEM, id, new Item(new Item.Properties().stacksTo(1)));
        }
        return BuiltInRegistries.ITEM.getOptional(id).orElseThrow();
    }

    // ---------------------------------------------------------------- 注册名判定

    @Test
    void registryNamePredicatesOnlyAcceptTheKettles() {
        assertTrue(HotKettleBlocks.isHotKettle(new ItemStack(hotKettle)));
        assertTrue(HotKettleBlocks.isHotKettle(new ItemStack(muddyHotKettle)));
        assertFalse(HotKettleBlocks.isHotKettle(new ItemStack(teapot)));
        assertFalse(HotKettleBlocks.isHotKettle(new ItemStack(Items.GLASS_BOTTLE)));
        assertFalse(HotKettleBlocks.isHotKettle(ItemStack.EMPTY));

        assertTrue(HotKettleBlocks.isMuddyHotKettle(new ItemStack(muddyHotKettle)));
        assertFalse(HotKettleBlocks.isMuddyHotKettle(new ItemStack(hotKettle)));
        assertFalse(HotKettleBlocks.isMuddyHotKettle(new ItemStack(teapot)));
        assertFalse(HotKettleBlocks.isMuddyHotKettle(ItemStack.EMPTY));
    }

    @Test
    void teapotStackResolvesThroughTheRegistry() {
        ItemStack stack = HotKettleBlocks.teapotStack();
        assertEquals(teapot, stack.getItem());
        assertEquals(1, stack.getCount());
        assertEquals(TEAPOT_ID, BuiltInRegistries.ITEM.getKey(stack.getItem()));
    }

    // ---------------------------------------------------------------- 纯净水瓶

    @Test
    void purifiedWaterBottleIsAPotionOfWaterWithPurityThree() {
        ItemStack bottle = HotKettleBottlingRecipe.purifiedWaterBottle(3);
        assertEquals(Items.POTION, bottle.getItem());
        assertEquals(3, bottle.getCount());
        PotionContents contents = bottle.get(DataComponents.POTION_CONTENTS);
        assertNotNull(contents);
        assertTrue(contents.is(Potions.WATER));
        assertEquals(new PotionContents(Potions.WATER), contents);
        CustomData data = bottle.get(DataComponents.CUSTOM_DATA);
        assertNotNull(data);
        assertEquals(3, data.getUnsafe().getInt(HotKettlePourRules.PURITY_TAG));
        assertTrue(HotKettleBottlingRecipe.isPurifiedWaterBottle(bottle));

        assertTrue(HotKettleBottlingRecipe.purifiedWaterBottle(0).isEmpty());
        assertTrue(HotKettleBottlingRecipe.purifiedWaterBottle(-2).isEmpty());
    }

    @Test
    void purifiedWaterBottlePredicateRejectsPlainAndWeakerPotionWater() {
        ItemStack plainWater = PotionContents.createItemStack(Items.POTION, Potions.WATER);
        assertFalse(HotKettleBottlingRecipe.isPurifiedWaterBottle(plainWater), "没打 Purity 的原版水瓶不算纯净水");
        assertFalse(HotKettleBottlingRecipe.isPurifiedWaterBottle(new ItemStack(Items.GLASS_BOTTLE)));
        assertFalse(HotKettleBottlingRecipe.isPurifiedWaterBottle(ItemStack.EMPTY));
        assertFalse(HotKettleBottlingRecipe.isPurifiedWaterBottle(
                PotionContents.createItemStack(Items.POTION, Potions.HEALING)), "普通药水不算纯净水");

        ItemStack healingWithPurity = PotionContents.createItemStack(Items.POTION, Potions.HEALING);
        CustomData.update(DataComponents.CUSTOM_DATA, healingWithPurity,
                tag -> tag.putInt(HotKettlePourRules.PURITY_TAG, 3));
        assertFalse(HotKettleBottlingRecipe.isPurifiedWaterBottle(healingWithPurity),
                "带 Purity=3 的治疗药水也不算纯净水");

        ItemStack weak = HotKettleBottlingRecipe.purifiedWaterBottle(1);
        CustomData.update(DataComponents.CUSTOM_DATA, weak, tag -> tag.putInt(HotKettlePourRules.PURITY_TAG, 2));
        assertFalse(HotKettleBottlingRecipe.isPurifiedWaterBottle(weak), "Purity 低于 3 不算纯净");

        ItemStack stronger = HotKettleBottlingRecipe.purifiedWaterBottle(1);
        CustomData.update(DataComponents.CUSTOM_DATA, stronger, tag -> tag.putInt(HotKettlePourRules.PURITY_TAG, 4));
        assertTrue(HotKettleBottlingRecipe.isPurifiedWaterBottle(stronger), "Purity ≥ 3 都算纯净");
    }

    // ---------------------------------------------------------------- 配方 JSON 与编解码

    private static JsonObject readJson(String path) {
        try (InputStream stream = HotKettleBottlingRecipeTest.class.getResourceAsStream(path)) {
            assertNotNull(stream, "缺资源 " + path);
            return JsonParser.parseReader(new InputStreamReader(stream, UTF_8)).getAsJsonObject();
        } catch (IOException failure) {
            throw new AssertionError("读取 " + path + " 失败", failure);
        }
    }

    private static RegistryOps<com.google.gson.JsonElement> jsonOps() {
        RegistryAccess registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        return RegistryOps.create(JsonOps.INSTANCE, registries);
    }

    private static HotKettleBottlingRecipe parseRecipe(String path) {
        JsonObject json = readJson(path);
        return new HotKettleBottlingRecipe.Serializer().codec().codec()
                .parse(jsonOps(), json)
                .getOrThrow();
    }

    @Test
    void recipePathsAllUseTheManualOnlySuffix() {
        assertEquals("hot_kettle_bottling", HotKettleBottlingRecipe.SERIALIZER_NAME);
        assertEquals("_manual_only", HotKettleBottlingRecipe.MANUAL_ONLY_SUFFIX);
        assertEquals(List.of("hot_kettle_bottling_manual_only", "muddy_hot_kettle_bottling_manual_only"),
                HotKettleBottlingRecipe.recipePaths());
        for (String path : HotKettleBottlingRecipe.recipePaths()) {
            assertTrue(HotKettleBottlingRecipe.isManualOnlyId(path), path);
            JsonObject json = readJson("/data/dimblend_experience/recipe/" + path + ".json");
            assertEquals("dimblend_experience:hot_kettle_bottling", json.get("type").getAsString(), path);
        }
        assertFalse(HotKettleBottlingRecipe.isManualOnlyId("hot_kettle_bottling"));
        assertFalse(HotKettleBottlingRecipe.isManualOnlyId(null));
    }

    @Test
    void hotKettleRecipeTakesOneKettleAndThreeGlassBottlesForThreeBottlesOfWater() {
        JsonObject json = readJson("/data/dimblend_experience/recipe/hot_kettle_bottling_manual_only.json");
        var ingredients = json.getAsJsonArray("ingredients");
        assertEquals(4, ingredients.size());
        assertEquals("dimblend_experience:hot_kettle", ingredients.get(0).getAsJsonObject().get("item").getAsString());
        for (int i = 1; i < 4; i++) {
            assertEquals("minecraft:glass_bottle", ingredients.get(i).getAsJsonObject().get("item").getAsString(), "slot " + i);
        }
        JsonObject result = json.getAsJsonObject("result");
        assertEquals("minecraft:potion", result.get("id").getAsString());
        assertFalse(result.has("count"), "水瓶最大堆叠 1，JSON result 不能写 count 3；真实瓶数走 bottles 字段");
        assertEquals(3, json.get("bottles").getAsInt());

        HotKettleBottlingRecipe recipe = parseRecipe("/data/dimblend_experience/recipe/hot_kettle_bottling_manual_only.json");
        assertEquals(4, recipe.getIngredients().size());
        assertEquals(3, recipe.bottles());
        assertFalse(recipe.isSpecial());
        assertTrue(recipe.canCraftInDimensions(2, 2));

        List<ItemStack> slots = List.of(new ItemStack(hotKettle), new ItemStack(Items.GLASS_BOTTLE),
                new ItemStack(Items.GLASS_BOTTLE), new ItemStack(Items.GLASS_BOTTLE));
        CraftingInput input = CraftingInput.of(2, 2, slots);
        assertTrue(recipe.matches(input, null));
        // 少一个玻璃瓶就凑不齐
        assertFalse(recipe.matches(CraftingInput.of(2, 2, List.of(new ItemStack(hotKettle), new ItemStack(Items.GLASS_BOTTLE),
                new ItemStack(Items.GLASS_BOTTLE), ItemStack.EMPTY)), null));

        ItemStack crafted = recipe.assemble(input, RegistryAccess.EMPTY);
        assertEquals(3, crafted.getCount());
        assertTrue(HotKettleBottlingRecipe.isPurifiedWaterBottle(crafted));
        assertEquals(3, crafted.get(DataComponents.CUSTOM_DATA).getUnsafe().getInt(HotKettlePourRules.PURITY_TAG));
        assertEquals(new PotionContents(Potions.WATER), crafted.get(DataComponents.POTION_CONTENTS));

        ItemStack preview = recipe.getResultItem(RegistryAccess.EMPTY);
        assertEquals(3, preview.getCount());
        assertTrue(HotKettleBottlingRecipe.isPurifiedWaterBottle(preview));
    }

    @Test
    void muddyHotKettleRecipeTakesOneKettleAndOneGlassBottleForOneBottleOfWater() {
        JsonObject json = readJson("/data/dimblend_experience/recipe/muddy_hot_kettle_bottling_manual_only.json");
        var ingredients = json.getAsJsonArray("ingredients");
        assertEquals(2, ingredients.size());
        assertEquals("dimblend_experience:muddy_hot_kettle", ingredients.get(0).getAsJsonObject().get("item").getAsString());
        assertEquals("minecraft:glass_bottle", ingredients.get(1).getAsJsonObject().get("item").getAsString());
        JsonObject result = json.getAsJsonObject("result");
        assertEquals("minecraft:potion", result.get("id").getAsString());
        assertFalse(result.has("count"));
        assertEquals(1, json.get("bottles").getAsInt());

        HotKettleBottlingRecipe recipe = parseRecipe("/data/dimblend_experience/recipe/muddy_hot_kettle_bottling_manual_only.json");
        assertEquals(2, recipe.getIngredients().size());
        assertEquals(1, recipe.bottles());
        assertTrue(recipe.canCraftInDimensions(2, 1));
        assertFalse(recipe.canCraftInDimensions(1, 1));

        CraftingInput input = CraftingInput.of(2, 1, List.of(new ItemStack(muddyHotKettle), new ItemStack(Items.GLASS_BOTTLE)));
        assertTrue(recipe.matches(input, null));
        assertFalse(recipe.matches(CraftingInput.of(2, 1, List.of(new ItemStack(hotKettle), new ItemStack(Items.GLASS_BOTTLE))), null),
                "热水壶不能顶替浑浊热水壶的配方");

        ItemStack crafted = recipe.assemble(input, RegistryAccess.EMPTY);
        assertEquals(1, crafted.getCount());
        assertTrue(HotKettleBottlingRecipe.isPurifiedWaterBottle(crafted));
        assertEquals(1, recipe.getResultItem(RegistryAccess.EMPTY).getCount());
    }

    @Test
    void remainingItemsSwapTheKettleSlotForAnEmptyTeapot() {
        HotKettleBottlingRecipe hot = parseRecipe("/data/dimblend_experience/recipe/hot_kettle_bottling_manual_only.json");
        NonNullList<ItemStack> hotLeft = hot.getRemainingItems(CraftingInput.of(2, 2,
                List.of(new ItemStack(hotKettle), new ItemStack(Items.GLASS_BOTTLE),
                        new ItemStack(Items.GLASS_BOTTLE), new ItemStack(Items.GLASS_BOTTLE))));
        assertEquals(4, hotLeft.size());
        assertEquals(teapot, hotLeft.get(0).getItem(), "热水壶那一格要换回空茶壶");
        assertEquals(1, hotLeft.get(0).getCount());
        for (int i = 1; i < 4; i++) {
            assertTrue(hotLeft.get(i).isEmpty(), "玻璃瓶没有余项，slot " + i);
        }

        HotKettleBottlingRecipe muddy = parseRecipe("/data/dimblend_experience/recipe/muddy_hot_kettle_bottling_manual_only.json");
        NonNullList<ItemStack> muddyLeft = muddy.getRemainingItems(CraftingInput.of(2, 1,
                List.of(new ItemStack(muddyHotKettle), new ItemStack(Items.GLASS_BOTTLE))));
        assertEquals(2, muddyLeft.size());
        assertEquals(teapot, muddyLeft.get(0).getItem(), "浑浊热水壶那一格也要换回空茶壶");
        assertTrue(muddyLeft.get(1).isEmpty());
        // 空网格 / 无热水壶的网格：没有任何余项被凭空造出来
        NonNullList<ItemStack> bottlesOnly = hot.getRemainingItems(CraftingInput.of(2, 2,
                List.of(new ItemStack(Items.GLASS_BOTTLE), new ItemStack(Items.GLASS_BOTTLE),
                        new ItemStack(Items.GLASS_BOTTLE), new ItemStack(Items.GLASS_BOTTLE))));
        for (ItemStack stack : bottlesOnly) {
            assertTrue(stack.isEmpty());
        }
    }

    @Test
    void remainingItemsFollowTheKettleSlotRegardlessOfGridOrder() {
        HotKettleBottlingRecipe hot = parseRecipe("/data/dimblend_experience/recipe/hot_kettle_bottling_manual_only.json");
        // 无序配方：热水壶放在最后一格也要在那一格换回空茶壶
        CraftingInput shuffled = CraftingInput.of(2, 2, List.of(
                new ItemStack(Items.GLASS_BOTTLE), new ItemStack(Items.GLASS_BOTTLE),
                new ItemStack(Items.GLASS_BOTTLE), new ItemStack(hotKettle)));
        assertTrue(hot.matches(shuffled, null));
        NonNullList<ItemStack> left = hot.getRemainingItems(shuffled);
        assertEquals(4, left.size());
        for (int i = 0; i < 3; i++) {
            assertTrue(left.get(i).isEmpty(), "玻璃瓶格不该有余项，slot " + i);
        }
        assertEquals(teapot, left.get(3).getItem(), "热水壶那一格要换回空茶壶");
        assertEquals(1, left.get(3).getCount());

        // 浑浊配方同样支持乱序（瓶子在前、壶在后）
        HotKettleBottlingRecipe muddy = parseRecipe("/data/dimblend_experience/recipe/muddy_hot_kettle_bottling_manual_only.json");
        CraftingInput muddyShuffled = CraftingInput.of(2, 1,
                List.of(new ItemStack(Items.GLASS_BOTTLE), new ItemStack(muddyHotKettle)));
        assertTrue(muddy.matches(muddyShuffled, null));
        NonNullList<ItemStack> muddyLeft = muddy.getRemainingItems(muddyShuffled);
        assertTrue(muddyLeft.get(0).isEmpty());
        assertEquals(teapot, muddyLeft.get(1).getItem());
    }

    @Test
    void recipeCodecRoundTripsThroughJson() {
        HotKettleBottlingRecipe recipe = parseRecipe("/data/dimblend_experience/recipe/hot_kettle_bottling_manual_only.json");
        var encoded = new HotKettleBottlingRecipe.Serializer().codec().codec()
                .encodeStart(jsonOps(), recipe).getOrThrow();
        JsonObject json = encoded.getAsJsonObject();
        assertEquals("minecraft:potion", json.getAsJsonObject("result").get("id").getAsString());
        assertEquals(3, json.get("bottles").getAsInt());
        assertEquals(4, json.getAsJsonArray("ingredients").size());

        HotKettleBottlingRecipe reparsed = new HotKettleBottlingRecipe.Serializer().codec().codec()
                .parse(jsonOps(), json).getOrThrow();
        assertEquals(3, reparsed.bottles());
        assertEquals(3, reparsed.getResultItem(RegistryAccess.EMPTY).getCount());
        assertEquals(4, reparsed.getIngredients().size());
    }

    @Test
    void serializerExposesBothCodecs() {
        // 网络流编解码要 NeoForge 运行期的同步注册表（RegistryManager），单测环境只验证两者都已接好；
        // JSON 编解码已在 recipeCodecRoundTripsThroughJson 里实跑。
        HotKettleBottlingRecipe.Serializer serializer = new HotKettleBottlingRecipe.Serializer();
        assertNotNull(serializer.codec());
        assertNotNull(serializer.streamCodec());
    }

    // ---------------------------------------------------------------- Create 自动化黑名单

    @Test
    void automationIgnoreTagListsOurSerializerWithoutReplacingCreateDefaults() {
        JsonObject tag = readJson("/data/create/tags/recipe_serializer/automation_ignore.json");
        assertFalse(tag.get("replace").getAsBoolean(), "replace 必须为 false，否则会顶掉 Create 自己的黑名单条目");
        List<String> values = new ArrayList<>();
        tag.getAsJsonArray("values").forEach(element -> values.add(element.getAsString()));
        assertTrue(values.contains("dimblend_experience:hot_kettle_bottling"),
                "自定义序列化器 id 必须在 create:recipe_serializer/automation_ignore 里: " + values);
        assertTrue(values.contains("dimblend_experience:hot_kettle_bottling"));
    }

    // ---------------------------------------------------------------- 浑浊配方掉泥土的纯逻辑

    private static ItemStack mudKettle() {
        return new ItemStack(muddyHotKettle);
    }

    @Test
    void muddyBottlingDropsOneDirtPerCraftIncludingShiftBulkCrafts() {
        ItemStack purified = HotKettleBottlingRecipe.purifiedWaterBottle(1);
        List<ItemStack> muddyGrid = List.of(mudKettle(), new ItemStack(Items.GLASS_BOTTLE));

        // 普通点击结果格：crafted = 1 瓶纯净水
        assertEquals(1, HotKettleCraftingEvents.dirtDrops(purified, muddyGrid));
        // Shift 批量合成：事件里 crafted 已被搬空（空栈），但合成格里仍是浑浊热水壶
        assertEquals(1, HotKettleCraftingEvents.dirtDrops(ItemStack.EMPTY, muddyGrid));
        // 多格浑浊热水壶按格数计（配方本身只放一格）
        assertEquals(2, HotKettleCraftingEvents.dirtDrops(purified, List.of(mudKettle(), mudKettle())));
        // 产物非空且是 3 瓶（若配方数量变成 3）：按产物数量计
        assertEquals(3, HotKettleCraftingEvents.dirtDrops(HotKettleBottlingRecipe.purifiedWaterBottle(3), muddyGrid));
    }

    @Test
    void hotKettleOrForeignCraftNeverDropsDirt() {
        ItemStack purified = HotKettleBottlingRecipe.purifiedWaterBottle(1);
        // 普通热水壶配方：不掉土
        assertEquals(0, HotKettleCraftingEvents.dirtDrops(purified,
                List.of(new ItemStack(hotKettle), new ItemStack(Items.GLASS_BOTTLE))));
        assertEquals(0, HotKettleCraftingEvents.dirtDrops(ItemStack.EMPTY,
                List.of(new ItemStack(hotKettle), new ItemStack(Items.GLASS_BOTTLE))));
        // 产物不是纯净水瓶（别的配方，哪怕格子里混着浑浊热水壶）：不掉土
        assertEquals(0, HotKettleCraftingEvents.dirtDrops(new ItemStack(Items.GLASS_BOTTLE),
                List.of(mudKettle(), new ItemStack(Items.GLASS_BOTTLE))));
        assertEquals(0, HotKettleCraftingEvents.dirtDrops(PotionContents.createItemStack(Items.POTION, Potions.WATER),
                List.of(mudKettle(), new ItemStack(Items.GLASS_BOTTLE))));
        // 空转 / null 保护
        assertEquals(0, HotKettleCraftingEvents.dirtDrops(purified, List.of()));
        assertEquals(0, HotKettleCraftingEvents.dirtDrops(null, List.of(mudKettle())));
        assertEquals(0, HotKettleCraftingEvents.dirtDrops(purified, null));
    }
}