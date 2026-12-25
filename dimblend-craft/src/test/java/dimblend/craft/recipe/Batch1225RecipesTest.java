package dimblend.craft.recipe;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * 2026-12-25 批次的随包配方自检：物品抽屉工作台升级配方 2 条。
 *
 * <ul>
 *   <li>1 格抽屉 + 1 个物品舱口（位于其上）→ 2 格抽屉：
 *       {@code item_drawer_double_from_single.json}，pattern {@code ["H", "D"]}；</li>
 *   <li>2 格抽屉 + 2 个物品舱口（一上一下）→ 4 格抽屉：
 *       {@code item_drawer_quad_from_double.json}，pattern {@code ["H", "D", "H"]}。</li>
 * </ul>
 *
 * <p>schema 对着 NeoForge 21.1.249 源码写（{@code neoforge-21.1.249-sources.jar}）：</p>
 * <ul>
 *   <li>原版 {@code ShapedRecipePattern.Data.MAP_CODEC} 的 {@code key} 用
 *       {@code Ingredient.CODEC_NONEMPTY}（{@code ShapedRecipePattern.java:269}），
 *       NeoForge 补丁的 {@code CraftingHelper.makeIngredientCodec/makeIngredientMapCodec}
 *       按 JSON 的 {@code type} 字段派发到 {@code NeoForgeRegistries.INGREDIENT_TYPES}；</li>
 *   <li>{@code NeoForgeMod.java:365} 把 {@code DataComponentIngredient.CODEC} 注册为
 *       {@code neoforge:components}（{@code INGREDIENT_TYPES.register("components", ...)}）；</li>
 *   <li>{@code DataComponentIngredient.java:35-41} 的字段是 {@code items}（
 *       {@code HolderSetCodec.create(..., disallowInline=false)}：单个物品 ID 字符串合法）、
 *       {@code components}（{@code DataComponentPredicate.CODEC}）和可选 {@code strict}（默认 false）；</li>
 *   <li>{@code DataComponentPredicate.CODEC}（{@code DataComponentPredicate.java:16}）是
 *       {@code DataComponentType.VALUE_MAP_CODEC}（{@code DataComponentType.java:26}），
 *       {@code {}} 解出空谓词、{@code asPatch()} 得 {@code DataComponentPatch.EMPTY}；
 *       {@code strict=true} 时 {@code test} 走 {@code ItemStack.isSameItemSameComponents(stack, stack2)}
 *       （{@code DataComponentIngredient.java:59-62}），只认和「全新裸抽屉」组件完全一致的物品——
 *       带库存/升级（{@code minecraft:block_entity_data}）的抽屉会被拒收。</li>
 * </ul>
 */
class Batch1225RecipesTest {

    private static final String DIR = "data/dimblend_craft/recipe/";
    private static final String HATCH = "create:item_hatch";
    private static final String COMPONENT_INGREDIENT = "neoforge:components";

    // —— 1. 文件必须随包存在 ——

    @Test
    void drawerUpgradeRecipesExistOnClasspath() {
        assertTrue(exists("item_drawer_double_from_single.json"),
                "缺少 1 格 → 2 格抽屉升级配方：" + DIR + "item_drawer_double_from_single.json");
        assertTrue(exists("item_drawer_quad_from_double.json"),
                "缺少 2 格 → 4 格抽屉升级配方：" + DIR + "item_drawer_quad_from_double.json");
    }

    // —— 2. 1 格版本 + 1 物品舱口（位于其上）→ 2 格版本 ——

    @Test
    void singleDrawerWithHatchAboveCraftsDoubleDrawer() throws Exception {
        JsonObject recipe = pack("item_drawer_double_from_single.json");
        assertDrawerUpgrade(recipe,
                new String[] { "H", "D" },
                "create_item_drawers:item_drawer_single",
                "create_item_drawers:item_drawer_double");
    }

    // —— 3. 2 格版本 + 2 物品舱口（一上一下）→ 4 格版本 ——

    @Test
    void doubleDrawerWithTwoHatchesCraftsQuadDrawer() throws Exception {
        JsonObject recipe = pack("item_drawer_quad_from_double.json");
        assertDrawerUpgrade(recipe,
                new String[] { "H", "D", "H" },
                "create_item_drawers:item_drawer_double",
                "create_item_drawers:item_drawer_quad");
    }

    // —— 辅助 ——

    private static void assertDrawerUpgrade(JsonObject recipe, String[] expectedPattern,
            String expectedSourceDrawer, String expectedResult) {
        assertEquals("minecraft:crafting_shaped", recipe.get("type").getAsString(),
                "必须是工作台有序合成");
        assertEquals("misc", recipe.get("category").getAsString());

        JsonArray pattern = recipe.getAsJsonArray("pattern");
        assertNotNull(pattern, "配方缺少 pattern");
        assertEquals(expectedPattern.length, pattern.size(), "pattern 行数不对：" + pattern);
        for (int i = 0; i < expectedPattern.length; i++) {
            assertEquals(expectedPattern[i], pattern.get(i).getAsString(),
                    "pattern 第 " + (i + 1) + " 行不对：" + pattern);
        }

        JsonObject key = recipe.getAsJsonObject("key");
        assertNotNull(key, "配方缺少 key");
        assertEquals(Set.of("H", "D"), key.keySet(), "key 只应含 H（物品舱口）与 D（被升级的抽屉）");

        JsonObject hatch = key.getAsJsonObject("H");
        assertEquals(Set.of("item"), hatch.keySet(), "H 必须是普通物品材料（不带组件谓词）：" + hatch);
        assertEquals(HATCH, hatch.get("item").getAsString(), "物品舱口是 Create 的 " + HATCH);

        assertStrictBlankDrawer(key.getAsJsonObject("D"), expectedSourceDrawer);
        assertFalse(recipe.has("group"), "不分组（与上游 item_drawer_* 一致）");

        JsonObject result = recipe.getAsJsonObject("result");
        assertNotNull(result, "配方缺少 result");
        assertEquals(expectedResult, result.get("id").getAsString(), "产物 ID 不对");
        assertEquals(1, result.get("count").getAsInt(), "每次升级只产出 1 个抽屉");
        assertEquals(Set.of("id", "count"), result.keySet(), "result 不应带多余字段：" + result);

        assertEquals(Set.of("create", "create_item_drawers"), requiredMods(recipe),
                "neoforge:conditions 必须同时要求 create 与 create_item_drawers");
    }

    /**
     * 防呆（决议 drawer-upgrade-nonempty 默认口径）：被升级的抽屉必须是「全新裸抽屉」。
     * 严格模式 + 空组件谓词 → 只匹配与默认组件完全一致的抽屉物品，带库存/升级
     * （{@code minecraft:block_entity_data}）的抽屉物品不匹配，避免静默吞掉库存。
     */
    private static void assertStrictBlankDrawer(JsonObject ingredient, String expectedDrawer) {
        assertNotNull(ingredient, "key.D 不存在");
        assertEquals(Set.of("type", "items", "components", "strict"), ingredient.keySet(),
                "key.D 必须是 neoforge:components 严格空组件材料：" + ingredient);
        assertEquals(COMPONENT_INGREDIENT, ingredient.get("type").getAsString(),
                "组件材料类型必须是 NeoForge 注册的 " + COMPONENT_INGREDIENT);

        JsonElement items = ingredient.get("items");
        assertTrue(items.isJsonPrimitive(), "items 为单个物品 ID 字符串（HolderSetCodec disallowInline=false）：" + items);
        assertEquals(expectedDrawer, items.getAsString(), "被升级的抽屉 ID 不对");

        JsonElement components = ingredient.get("components");
        assertTrue(components.isJsonObject(), "components 必须是 JSON 对象：" + components);
        assertEquals(0, components.getAsJsonObject().size(),
                "components 必须为空对象 {}（空谓词 → asPatch() 为空 → 只比对默认组件）");

        JsonElement strict = ingredient.get("strict");
        assertTrue(strict.isJsonPrimitive() && strict.getAsJsonPrimitive().isBoolean(),
                "strict 必须是布尔字面量：" + strict);
        assertTrue(strict.getAsBoolean(), "strict 必须为 true（否则退化成只比物品 ID、不防非空抽屉）");
    }

    /** 汇总 {@code neoforge:mod_loaded} 声明的 modid，用于钉死加载条件。 */
    private static Set<String> requiredMods(JsonObject recipe) {
        JsonArray conditions = recipe.getAsJsonArray("neoforge:conditions");
        assertNotNull(conditions, "配方缺少 neoforge:conditions");
        assertEquals(2, conditions.size(), "只应有一条 create + 一条 create_item_drawers 条件：" + conditions);
        Set<String> mods = new HashSet<>();
        for (JsonElement element : conditions) {
            JsonObject condition = element.getAsJsonObject();
            assertEquals(Set.of("type", "modid"), condition.keySet(), "条件只能是 mod_loaded：" + condition);
            assertEquals("neoforge:mod_loaded", condition.get("type").getAsString());
            mods.add(condition.get("modid").getAsString());
        }
        return mods;
    }

    private static JsonObject pack(String fileName) throws Exception {
        try (InputStream in = Batch1225RecipesTest.class.getClassLoader()
                .getResourceAsStream(DIR + fileName)) {
            assertNotNull(in, "缺少随包配方资源：" + DIR + fileName);
            return JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8))
                    .getAsJsonObject();
        }
    }

    private static boolean exists(String fileName) {
        try (InputStream in = Batch1225RecipesTest.class.getClassLoader()
                .getResourceAsStream(DIR + fileName)) {
            return in != null;
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }
}