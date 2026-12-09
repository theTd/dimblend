package dimblend.craft.recipe;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * 随包配方 {@code dimblend_craft:totem_of_undying_from_electrum}：
 * 6 电金锭（Create Crafts &amp; Additions）+ 金块 + 下界之星 + 绿宝石块 -> 2 不死图腾。
 *
 * <p>配方只在 {@code createaddition} 在场时加载（电金锭是它的物品）；材料按 3×3
 * 行优先固定布局 {@code EGE / ENE / EME}。图腾本体来自原版，不需要任何额外条件。</p>
 */
class TotemOfUndyingRecipeTest {

    private static final String RECIPE = "data/dimblend_craft/recipe/totem_of_undying_from_electrum.json";
    private static final List<String> PATTERN = List.of("EGE", "ENE", "EME");
    private static final List<String> GRID = List.of(
            "createaddition:electrum_ingot", "minecraft:gold_block", "createaddition:electrum_ingot",
            "createaddition:electrum_ingot", "minecraft:nether_star", "createaddition:electrum_ingot",
            "createaddition:electrum_ingot", "minecraft:emerald_block", "createaddition:electrum_ingot");

    @Test
    void isShapedCraftingForTwoTotems() throws Exception {
        JsonObject recipe = packResource(RECIPE);

        assertEquals("minecraft:crafting_shaped", recipe.get("type").getAsString(),
                "必须是工作台有序合成");
        assertEquals("misc", recipe.get("category").getAsString(), "配方书分类沿用原版 misc");

        JsonObject result = recipe.getAsJsonObject("result");
        assertNotNull(result, "缺少 result 对象");
        assertEquals("minecraft:totem_of_undying", result.get("id").getAsString(), "产物必须是不死图腾");
        assertEquals(2, result.get("count").getAsInt(), "一次合成产出 2 个图腾");
    }

    @Test
    void requiresCreateAdditionElectrum() throws Exception {
        JsonArray conditions = packResource(RECIPE).getAsJsonArray("neoforge:conditions");
        assertNotNull(conditions, "必须带 neoforge:conditions 门槛");
        assertTrue(hasModLoadedCondition(conditions, "createaddition"),
                "电金锭来自 Create Crafts & Additions，缺少该模组时整条配方不得加载");
    }

    @Test
    void gridIsSixElectrumAroundGoldNetherStarAndEmerald() throws Exception {
        JsonObject recipe = packResource(RECIPE);

        JsonArray pattern = recipe.getAsJsonArray("pattern");
        assertNotNull(pattern, "缺少 pattern");
        assertEquals(3, pattern.size(), "必须是 3 行");
        for (int row = 0; row < PATTERN.size(); row++) {
            assertEquals(PATTERN.get(row), pattern.get(row).getAsString(),
                    "pattern 第 " + (row + 1) + " 行不符");
        }

        JsonObject key = recipe.getAsJsonObject("key");
        assertNotNull(key, "缺少 key");
        assertEquals("createaddition:electrum_ingot", key.getAsJsonObject("E").get("item").getAsString());
        assertEquals("minecraft:gold_block", key.getAsJsonObject("G").get("item").getAsString());
        assertEquals("minecraft:nether_star", key.getAsJsonObject("N").get("item").getAsString());
        assertEquals("minecraft:emerald_block", key.getAsJsonObject("M").get("item").getAsString());

        JsonArray rowValues = pattern.getAsJsonArray();
        int slot = 0;
        for (JsonElement row : rowValues) {
            for (char symbol : row.getAsString().toCharArray()) {
                JsonObject ingredient = key.getAsJsonObject(String.valueOf(symbol));
                assertEquals(GRID.get(slot), ingredient.get("item").getAsString(),
                        "3×3 行优先槽位 " + slot + " 材料不符");
                slot++;
            }
        }
        assertEquals(9, slot, "pattern 必须铺满 3×3");
    }

    private static boolean hasModLoadedCondition(JsonArray conditions, String modId) {
        for (JsonElement element : conditions) {
            JsonObject condition = element.getAsJsonObject();
            if ("neoforge:mod_loaded".equals(condition.get("type").getAsString())
                    && modId.equals(condition.get("modid").getAsString())) {
                return true;
            }
        }
        return false;
    }

    private static JsonObject packResource(String path) throws Exception {
        try (InputStream in = TotemOfUndyingRecipeTest.class.getClassLoader().getResourceAsStream(path)) {
            assertNotNull(in, "缺少随包配方资源: " + path);
            return JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8))
                    .getAsJsonObject();
        }
    }
}
