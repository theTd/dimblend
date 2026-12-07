package dimblend.craft.recipe;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;

/**
 * 脆冰全量替换的纯 JSON 自检（2026-12-07 批次，需求 7b）。
 *
 * <p>fixture 取自整合包真实配方（每个用例注释写明 jar 与路径），覆盖四类写法：
 * 合成台材料（{@code item}）、机器配方结果池（{@code results[].id} / {@code result.id}）、
 * block-state 结果（{@code result.block}，Aether 冰石）、1.20 字符串产物（{@code result} 直写）。
 * 只验证 JSON 层的精确命中与计数，不引导 {@code Bootstrap}；真实 Codec 解码与配方表替换需 GameTest / 实机确认。</p>
 */
class FragileIceRecipeSwapTest {

    private static final String ICE = "minecraft:ice";
    private static final String FRAGILE = "dimblend_blocks:fragile_ice";

    /** atmospheric-1.21.1-7.0.1.jar :: data/atmospheric/recipe/orange_sorbet.json */
    private static final String SHAPELESS_WITH_ICE = """
            {
              "neoforge:conditions": [
                {
                  "type": "neoforge:not",
                  "value": {"type": "neoforge:mod_loaded", "modid": "neapolitan"}
                }
              ],
              "type": "minecraft:crafting_shapeless",
              "category": "misc",
              "ingredients": [
                {"item": "minecraft:bowl"},
                {"tag": "c:foods/orange"},
                {"item": "minecraft:ice"},
                {"item": "minecraft:sugar"}
              ],
              "result": {"count": 1, "id": "atmospheric:orange_sorbet"}
            }
            """;

    /** ecologics-1.21.1-2.3.7.jar :: data/ecologics/recipe/ice_bricks.json */
    private static final String SHAPED_KEY_WITH_ICE = """
            {
              "type": "minecraft:crafting_shaped",
              "category": "building",
              "key": {"S": {"item": "minecraft:ice"}},
              "pattern": ["SS", "SS"],
              "result": {"count": 4, "id": "ecologics:ice_bricks"}
            }
            """;

    /** kaleidoscope_world_liquor-1.1.8 :: data/kaleidoscope_world_liquor/recipe/freezer/ice.json */
    private static final String FREEZER_RESULT_WITH_COUNT = """
            {
              "type": "kaleidoscope_world_liquor:freezer",
              "fluid": "minecraft:water",
              "fluid_amount": 1000,
              "ingredients": [],
              "result": {"id": "minecraft:ice", "count": 3},
              "craft_time": 1800,
              "texture": "kaleidoscope_world_liquor:block/ice"
            }
            """;

    /** create-1.21.1-6.0.10.jar :: data/create/recipe/compacting/ice.json（只保留首尾材料，语义不变） */
    private static final String COMPACTING_RESULT = """
            {
              "type": "create:compacting",
              "ingredients": [
                {"item": "minecraft:snow_block"},
                {"item": "minecraft:snow_block"}
              ],
              "results": [{"id": "minecraft:ice"}]
            }
            """;

    /** aether-1.21.1-1.5.10-neoforge.jar :: data/aether/recipe/icestone_freeze_water.json */
    private static final String AETHER_BLOCK_RESULT = """
            {
              "type": "aether:icestone_freezable",
              "ingredient": {"block": "minecraft:water"},
              "result": {"block": "minecraft:ice"}
            }
            """;

    /** aether-1.21.1-1.5.10-neoforge.jar :: data/aether/recipe/ice_from_bucket_freezing.json */
    private static final String AETHER_ID_RESULT = """
            {
              "type": "aether:freezing",
              "category": "freezable_blocks",
              "cookingtime": 200,
              "experience": 0.1,
              "ingredient": {"tag": "c:buckets/water"},
              "result": {"count": 1, "id": "minecraft:ice"}
            }
            """;

    @Test
    void shapelessIngredientIsSwappedAndEverythingElseStays() {
        JsonElement before = json(SHAPELESS_WITH_ICE);
        FragileIceRecipeSwap.Rewrite rewrite = FragileIceRecipeSwap.rewrite(before);
        assertEquals(1, rewrite.hits());
        assertEquals(FRAGILE, itemAt(rewrite.json(), 2));
        // 其余材料（含标签）、条件、产物一律原样。
        assertEquals(json("{\"item\": \"minecraft:bowl\"}"), ingredients(rewrite.json()).get(0));
        assertEquals(json("{\"tag\": \"c:foods/orange\"}"), ingredients(rewrite.json()).get(1));
        assertEquals(json("{\"item\": \"minecraft:sugar\"}"), ingredients(rewrite.json()).get(3));
        assertEquals(before.getAsJsonObject().get("neoforge:conditions"),
                rewrite.json().getAsJsonObject().get("neoforge:conditions"));
        assertEquals(json("{\"count\": 1, \"id\": \"atmospheric:orange_sorbet\"}"),
                rewrite.json().getAsJsonObject().get("result"));
    }

    @Test
    void shapedKeyIsSwappedButResultStays() {
        FragileIceRecipeSwap.Rewrite rewrite = FragileIceRecipeSwap.rewrite(json(SHAPED_KEY_WITH_ICE));
        assertEquals(1, rewrite.hits());
        assertEquals(json("{\"item\": \"dimblend_blocks:fragile_ice\"}"),
                rewrite.json().getAsJsonObject().getAsJsonObject("key").get("S"));
        assertEquals(json("{\"count\": 4, \"id\": \"ecologics:ice_bricks\"}"),
                rewrite.json().getAsJsonObject().get("result"));
        assertEquals(json("[\"SS\", \"SS\"]"), rewrite.json().getAsJsonObject().get("pattern"));
    }

    @Test
    void machineResultKeepsItsCountAndFluidIdIsUntouched() {
        FragileIceRecipeSwap.Rewrite rewrite = FragileIceRecipeSwap.rewrite(json(FREEZER_RESULT_WITH_COUNT));
        assertEquals(1, rewrite.hits());
        assertEquals(json("{\"id\": \"dimblend_blocks:fragile_ice\", \"count\": 3}"),
                rewrite.json().getAsJsonObject().get("result"),
                "产物数量必须保留 3（锁定口径：只换 ID，不改产量）");
        assertEquals(json("\"minecraft:water\""), rewrite.json().getAsJsonObject().get("fluid"),
                "流体 ID 绝不能改");
        assertEquals(json("\"kaleidoscope_world_liquor:block/ice\""),
                rewrite.json().getAsJsonObject().get("texture"), "展示纹理不是物品 ID，不得改写");
    }

    @Test
    void createCompactingResultIsSwappedWithoutInventingACount() {
        FragileIceRecipeSwap.Rewrite rewrite = FragileIceRecipeSwap.rewrite(json(COMPACTING_RESULT));
        assertEquals(1, rewrite.hits());
        assertEquals(json("[{\"id\": \"dimblend_blocks:fragile_ice\"}]"),
                rewrite.json().getAsJsonObject().get("results"), "结果池里不得凭空补 count 字段");
        assertEquals(json("[{\"item\": \"minecraft:snow_block\"}, {\"item\": \"minecraft:snow_block\"}]"),
                rewrite.json().getAsJsonObject().get("ingredients"));
    }

    @Test
    void aetherBlockResultIsSwapped() {
        FragileIceRecipeSwap.Rewrite rewrite = FragileIceRecipeSwap.rewrite(json(AETHER_BLOCK_RESULT));
        assertEquals(1, rewrite.hits());
        assertEquals(json("{\"block\": \"dimblend_blocks:fragile_ice\"}"),
                rewrite.json().getAsJsonObject().get("result"));
        assertEquals(json("{\"block\": \"minecraft:water\"}"),
                rewrite.json().getAsJsonObject().get("ingredient"), "作为材料的水方块不得改写");
    }

    @Test
    void aetherIdResultIsSwapped() {
        FragileIceRecipeSwap.Rewrite rewrite = FragileIceRecipeSwap.rewrite(json(AETHER_ID_RESULT));
        assertEquals(1, rewrite.hits());
        assertEquals(json("{\"count\": 1, \"id\": \"dimblend_blocks:fragile_ice\"}"),
                rewrite.json().getAsJsonObject().get("result"));
        assertEquals(json("{\"tag\": \"c:buckets/water\"}"),
                rewrite.json().getAsJsonObject().get("ingredient"));
    }

    @Test
    void legacyStringResultIsSwapped() {
        FragileIceRecipeSwap.Rewrite rewrite = FragileIceRecipeSwap.rewrite(
                json("{\"type\": \"minecraft:crafting_shaped\", \"result\": \"minecraft:ice\", \"count\": 5}"));
        assertEquals(1, rewrite.hits());
        assertEquals(json("\"dimblend_blocks:fragile_ice\""), rewrite.json().getAsJsonObject().get("result"));
        assertEquals(json("5"), rewrite.json().getAsJsonObject().get("count"));
    }

    /** 4 个独立的冰材料对象 = 命中 4 处；产物里的浮冰不计数。 */
    @Test
    void everyOccurrenceIsCounted() {
        JsonElement recipe = json("""
                {
                  "type": "test:custom",
                  "ingredients": [
                    {"item": "minecraft:ice"},
                    {"item": "minecraft:ice"},
                    {"item": "minecraft:ice"},
                    {"item": "minecraft:ice"}
                  ],
                  "result": {"id": "minecraft:packed_ice"}
                }
                """);
        FragileIceRecipeSwap.Rewrite rewrite = FragileIceRecipeSwap.rewrite(recipe);
        assertEquals(4, rewrite.hits());
        assertEquals(json("{\"id\": \"minecraft:packed_ice\"}"),
                rewrite.json().getAsJsonObject().get("result"), "浮冰产物不在本需求内");
        for (JsonElement ingredient : ingredients(rewrite.json())) {
            assertEquals("dimblend_blocks:fragile_ice",
                    ingredient.getAsJsonObject().get("item").getAsString());
        }
    }

    @Test
    void packedBlueFrostedTagsAndFluidsAreNeverTouched() {
        JsonElement untouched = json("""
                {
                  "type": "test:custom",
                  "ingredients": [
                    {"tag": "minecraft:ice"},
                    {"item": "minecraft:packed_ice"},
                    {"item": "minecraft:blue_ice"},
                    {"item": "minecraft:frosted_ice"},
                    {"fluid": "minecraft:ice"},
                    {"item": "mod:ice"}
                  ],
                  "result": {"id": "minecraft:packed_ice"},
                  "data": {"block": "minecraft:water", "note": "minecraft:ice"}
                }
                """);
        FragileIceRecipeSwap.Rewrite rewrite = FragileIceRecipeSwap.rewrite(untouched);
        assertEquals(0, rewrite.hits());
        assertSame(untouched, rewrite.json(), "0 命中必须原样返回输入实例，不做深拷贝");
        assertEquals(json("{\"tag\": \"minecraft:ice\"}"), ingredients(untouched).get(0),
                "标签引用由标签本体维护，替换器不改 tag 字段");
        assertEquals(json("{\"item\": \"minecraft:packed_ice\"}"), ingredients(untouched).get(1));
        assertEquals(json("{\"item\": \"minecraft:blue_ice\"}"), ingredients(untouched).get(2));
        assertEquals(json("{\"item\": \"minecraft:frosted_ice\"}"), ingredients(untouched).get(3));
        assertEquals(json("{\"fluid\": \"minecraft:ice\"}"), ingredients(untouched).get(4));
    }

    @Test
    void rewriteIsIdempotent() {
        JsonElement once = FragileIceRecipeSwap.rewrite(json(FREEZER_RESULT_WITH_COUNT)).json();
        FragileIceRecipeSwap.Rewrite twice = FragileIceRecipeSwap.rewrite(once);
        assertEquals(0, twice.hits());
        assertSame(once, twice.json());
    }

    /** 产物方块实体数据里预装的冰块也必须换（否则会做出装着已不可获得物品的机器）。 */
    @Test
    void blockEntityDataItemIdsAreSwapped() {
        JsonElement recipe = json("""
                {
                  "type": "minecraft:crafting_shaped",
                  "key": {"P": {"item": "minecraft:paper"}},
                  "pattern": ["PPP", "P P", "PPP"],
                  "result": {
                    "id": "mod:cooler",
                    "count": 1,
                    "components": {
                      "minecraft:block_entity_data": {
                        "id": "mod:cooler",
                        "Items": [{"Slot": 0, "id": "minecraft:ice", "count": 8}]
                      }
                    }
                  }
                }
                """);
        FragileIceRecipeSwap.Rewrite rewrite = FragileIceRecipeSwap.rewrite(recipe);
        assertEquals(1, rewrite.hits());
        String json = rewrite.json().toString();
        assertTrue(json.contains("\"id\":\"mod:cooler\""), "方块实体类型 id 不得改写");
        assertTrue(json.contains("\"id\":\"dimblend_blocks:fragile_ice\""), "预装物品必须换脆冰");
        assertTrue(json.contains("\"count\":8"), "预装数量不得变");
    }

    private static JsonElement json(String text) {
        return JsonParser.parseString(text);
    }

    private static com.google.gson.JsonArray ingredients(JsonElement recipe) {
        return recipe.getAsJsonObject().getAsJsonArray("ingredients");
    }

    private static String itemAt(JsonElement recipe, int index) {
        return ingredients(recipe).get(index).getAsJsonObject().get("item").getAsString();
    }
}
