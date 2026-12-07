package dimblend.craft.recipe;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * 「填充过的地图 → 空地图」随包配方的结构自检（2026-12-07 批次，需求 3）。
 *
 * <p>原版只有 {@code minecraft:map_cloning}（1 张 filled_map + ≥1 张空地图 → 填充图副本）与
 * {@code minecraft:map_extending}（8 张纸 + 1 张 filled_map 的 3×3 → 放大图）。本配方刻意选
 * <b>1 张 filled_map 的无序合成</b>：</p>
 *
 * <ul>
 *   <li>{@code MapCloningRecipe#matches}（{@code E:\misc\mcsrc-1.21.1\net\minecraft\world\item\crafting\MapCloningRecipe.java:13-37}）
 *       在空地图数为 0 时返回 false，因此 1 张填充图不会命中克隆；</li>
 *   <li>{@code MapExtendingRecipe}（同目录 {@code MapExtendingRecipe.java:13-41}）要求 8 张纸的
 *       3×3 图案，1 张填充图的 2×2 无序配方不会命中放大。</li>
 * </ul>
 *
 * <p>同时钉死「不许改成 filled_map + 空地图 / 纸」的两种冲突写法：那些输入会与原版 special
 * 配方重叠，命中顺序取决于 {@code RecipeManager} 的内部排序，结果不可靠。</p>
 *
 * <p>本测试只验证 JSON 结构；真实 {@code RecipeManager} 解码与合成台行为由 GameTest / 实机确认。</p>
 */
class EmptyMapRecipeTest {

    private static final String RESOURCE = "data/dimblend_craft/recipe/empty_map_from_filled_map.json";

    @Test
    void isASingleFilledMapShapelessRecipeProducingOneEmptyMap() {
        JsonObject recipe = packResource();
        assertEquals(json("\"minecraft:crafting_shapeless\""), recipe.get("type"));
        assertEquals(json("\"misc\""), recipe.get("category"));
        assertEquals(json("""
                [{"item": "minecraft:filled_map"}]
                """), recipe.get("ingredients"), "只允许 1 张填充地图，不能混入空地图或纸");
        assertEquals(json("""
                {"id": "minecraft:map", "count": 1}
                """), recipe.get("result"));
        assertFalse(recipe.has("pattern"), "无序合成不能带 pattern");
    }

    @Test
    void ingredientCountIsOneSoVanillaMapSpecialRecipesCannotAlsoMatch() {
        JsonObject recipe = packResource();
        assertEquals(1, recipe.getAsJsonArray("ingredients").size(),
                "MapCloningRecipe 需要至少 1 张空地图，MapExtendingRecipe 需要 8 张纸；"
                        + "材料数一旦大于 1 就可能与原版 special 配方重叠");
        JsonObject ingredient = recipe.getAsJsonArray("ingredients").get(0).getAsJsonObject();
        assertEquals(json("\"minecraft:filled_map\""), ingredient.get("item"));
        assertFalse(ingredient.has("tag"), "不得改成 #minecraft:... 标签，标签会把空地图/纸也放进来");
    }

    private static JsonObject packResource() {
        try (InputStream in = EmptyMapRecipeTest.class.getClassLoader().getResourceAsStream(RESOURCE)) {
            assertNotNull(in, "缺少随包配方资源：" + RESOURCE);
            return JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8))
                    .getAsJsonObject();
        } catch (Exception e) {
            throw new AssertionError("读取随包配方失败：" + RESOURCE, e);
        }
    }

    private static JsonElement json(String text) {
        return JsonParser.parseString(text);
    }
}
