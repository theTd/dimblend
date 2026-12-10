package dimblend.craft.recipe;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

class FilterCoreRecipeTest {

    private static final String RECIPE_DIR = "data/dimblend_craft/recipe/";
    private static final String CLAY_BOWL = "yet_another_thirst:clay_bowl";

    /**
     * YAT 1.5.2 {@code data/yet_another_thirst/recipe/clay_bowl.json} 原文（取自 jar，
     * 此处只把多行数组/对象压成单行，字段与取值一字未改）：
     * 3 粘土球 =&gt; 4 碗。需求只把产物数量压到 1，图案与材料一律不动。
     */
    private static final String CLAY_BOWL_JSON = """
            {
              "type": "minecraft:crafting_shaped",
              "pattern": ["# #", " # "],
              "key": { "#": { "item": "minecraft:clay_ball" } },
              "result": { "id": "yet_another_thirst:clay_bowl", "count": 4 }
            }
            """;

    @Test
    void fabricUsesFourStringsAndOneWool() {
        assertRecipe("fabric_filter_core", List.of(" S ", "SWS", " S "),
                "{\"S\":{\"item\":\"minecraft:string\"},\"W\":{\"tag\":\"minecraft:wool\"}}");
    }

    @Test
    void sandUsesTwoSandTwoGravelAndOneFabricCore() {
        assertRecipe("sand_filter_core", List.of(" S ", "GFG", " S "),
                """
                {"S":{"tag":"c:sands"},"G":{"tag":"c:gravels"},"F":{"item":"yet_another_thirst:fabric_filter_core"}}
                """);
    }

    // —— Batch 1210 Part 3：黏土碗产物 4 -> 1 ——

    /**
     * 规则只写 {@code result.count}：真实上游 JSON 走生产的 {@code RecipeJsonEditor.writePath}
     * 之后，{@code result.id} 必须原样保留（末段写入是字段合并，不是整体替换），
     * {@code pattern} / {@code key} 一字不差。
     */
    @Test
    void clayBowlKeepsResultIdPatternAndKeyAndDropsCountToOne() throws Exception {
        ResourceLocation id = ResourceLocation.parse(CLAY_BOWL);
        RecipeEdit.ModifyRecipeFields rule = fieldRuleFor(CLAY_BOWL);
        assertEquals("黏土碗产量", rule.label(), "规则名必须与需求一致");
        assertEquals(Set.of(id), rule.recipeIds(), "规则只能命中 clay_bowl 这一条配方，实际 "
                + rule.recipeIds());
        assertEquals(Set.of("result.count"), rule.fieldEdits().keySet(),
                "只允许改产物数量；整段重写 result / pattern / key 都不在需求内，实际 "
                        + rule.fieldEdits().keySet());
        assertEquals(1, rule.fieldEdits().get("result.count").getAsInt(), "产物 4 -> 1");
        assertTrue(rule.requiredItems().contains(id),
                "必须声明物品前置守卫：YAT 缺席时跳过本规则而不是写坏配方");

        JsonObject before = JsonParser.parseString(CLAY_BOWL_JSON).getAsJsonObject();
        JsonObject edited = applyFieldEdits(before, rule.fieldEdits());
        assertEquals(CLAY_BOWL, edited.getAsJsonObject("result").get("id").getAsString(),
                "产物 ID 必须保留，丢掉 id 整条配方解码失败");
        assertEquals(1, edited.getAsJsonObject("result").get("count").getAsInt(), "产量 4 -> 1");
        assertEquals(before.get("pattern"), edited.get("pattern"), "图案 \"# #\"/\" # \" 不变");
        assertEquals(before.get("key"), edited.get("key"), "材料（粘土球）不变");
    }

    /** 新规则不得与删除规则或别的字段规则撞车，规则名也不得重复。 */
    @Test
    void clayBowlRuleDoesNotCollideWithOtherRules() {
        ResourceLocation recipeId = ResourceLocation.parse(CLAY_BOWL);
        List<RecipeEdit> edits = RecipeEditRules.edits();
        int sameLabel = 0;
        int fieldRules = 0;
        for (RecipeEdit edit : edits) {
            if ("黏土碗产量".equals(edit.label())) {
                sameLabel++;
            }
            if (edit instanceof RecipeEdit.DeleteByRecipeId delete) {
                assertFalse(delete.recipeIds().contains(recipeId),
                        "clay_bowl 配方已被删除规则「" + delete.label() + "」删除，产量改写永远空转");
            }
            if (edit instanceof RecipeEdit.DeleteByResultId delete) {
                assertFalse(delete.resultIds().matches(recipeId),
                        "clay_bowl 已按产物被删除规则「" + delete.label() + "」删除");
            }
            if (edit instanceof RecipeEdit.DeleteByIngredientId delete) {
                assertFalse(delete.ingredientId().equals(recipeId),
                        "clay_bowl 已被原料删除规则「" + delete.label() + "」当成原料");
            }
            if (edit instanceof RecipeEdit.ModifyRecipeFields fields && fields.matchesId(recipeId)) {
                fieldRules++;
            }
        }
        assertEquals(1, sameLabel, "规则名「黏土碗产量」在规则表里必须唯一，实际出现 " + sameLabel + " 次");
        assertEquals(1, fieldRules, "同一条配方只能被一条精确字段规则命中，实际 " + fieldRules + " 条");
    }

    // —— Batch 1210 Part 3：堵塞滤芯拆解 ——

    /** 三条拆解配方：单输入、单产物、数量精确，且都带 yet_another_thirst 的 mod_loaded 门控。 */
    @Test
    void cloggedFilterSalvageRecipesAreExact() throws Exception {
        assertSalvage("clogged_fabric_filter_salvage.json",
                "yet_another_thirst:clogged_fabric_filter", "minecraft:string", 2);
        assertSalvage("clogged_sand_filter_salvage.json",
                "yet_another_thirst:clogged_sand_filter", "minecraft:dirt", 2);
        assertSalvage("clogged_carbon_filter_salvage.json",
                "yet_another_thirst:clogged_carbon_filter", "minecraft:charcoal", 1);
    }

    private static void assertSalvage(String fileName, String inputItem, String outputItem, int outputCount)
            throws Exception {
        JsonObject recipe = packResource(RECIPE_DIR + fileName);

        assertEquals("minecraft:crafting_shapeless", recipe.get("type").getAsString(),
                fileName + " 必须是 crafting_shapeless（单输入单产物，JEI/EMI 可直接预览）");

        JsonElement rawConditions = recipe.get("neoforge:conditions");
        assertNotNull(rawConditions, fileName + " 必须带 neoforge:conditions 门控");
        JsonArray conditions = rawConditions.getAsJsonArray();
        assertEquals(1, conditions.size(), fileName + " 只依赖 yet_another_thirst 一个 mod");
        JsonObject condition = conditions.get(0).getAsJsonObject();
        assertEquals("neoforge:mod_loaded", condition.get("type").getAsString(),
                fileName + " 的门控条件类型必须是 neoforge:mod_loaded");
        assertEquals("yet_another_thirst", condition.get("modid").getAsString(),
                fileName + " 必须按 yet_another_thirst 门控（缺席时不加载，不引用未注册物品）");

        JsonArray ingredients = recipe.getAsJsonArray("ingredients");
        assertNotNull(ingredients, fileName + " 缺少 ingredients");
        assertEquals(1, ingredients.size(), fileName + " 必须是单输入配方");
        assertEquals(inputItem, ingredients.get(0).getAsJsonObject().get("item").getAsString(),
                fileName + " 的输入物品不对");

        JsonObject result = recipe.getAsJsonObject("result");
        assertNotNull(result, fileName + " 缺少 result");
        assertEquals(outputItem, result.get("id").getAsString(), fileName + " 的产物不对");
        assertEquals(outputCount, result.get("count").getAsInt(), fileName + " 的产物数量不对");
    }

    // —— helpers ——

    private static void assertRecipe(String name, List<String> pattern, String key) {
        RecipeEdit.ModifyRecipeFields rule = fieldRuleFor("yet_another_thirst:" + name);
        JsonArray rows = rule.fieldEdits().get("pattern").getAsJsonArray();
        assertEquals(pattern, rows.asList().stream().map(JsonElement::getAsString).toList());
        assertEquals(JsonParser.parseString(key), rule.fieldEdits().get("key"));
        assertEquals(1, rule.fieldEdits().get("result.count").getAsInt());
    }

    /** 取精确命中给定配方 ID 的唯一字段规则；零命中或多命中都直接失败。 */
    private static RecipeEdit.ModifyRecipeFields fieldRuleFor(String recipeId) {
        ResourceLocation id = ResourceLocation.parse(recipeId);
        List<RecipeEdit.ModifyRecipeFields> matches = RecipeEditRules.edits().stream()
                .filter(RecipeEdit.ModifyRecipeFields.class::isInstance)
                .map(RecipeEdit.ModifyRecipeFields.class::cast)
                .filter(edit -> edit.matchesId(id))
                .toList();
        assertEquals(1, matches.size(), "配方 " + recipeId + " 应恰好被一条字段规则命中，实际 "
                + matches.size());
        return matches.get(0);
    }

    private static final Method EDITOR_WRITE_PATH = editorWritePath();

    /**
     * 反射取生产 {@link RecipeJsonEditor#writePath} 的私有方法：测试直接跑产品代码的路径写入，
     * 不复制一套算法（与 {@link RecipeEditRulesTest} 同一做法）。完整 serializer 往返需要
     * 游戏注册表，离线跑不了，这里只验证「路径写得进去且只改目标字段」。
     */
    private static Method editorWritePath() {
        try {
            Method method = RecipeJsonEditor.class.getDeclaredMethod(
                    "writePath", JsonObject.class, String.class, JsonElement.class);
            method.setAccessible(true);
            return method;
        } catch (ReflectiveOperationException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private static JsonObject applyFieldEdits(JsonObject fixture, Map<String, JsonElement> fieldEdits) {
        JsonObject edited = fixture.deepCopy();
        for (Map.Entry<String, JsonElement> edit : fieldEdits.entrySet()) {
            boolean written;
            try {
                written = Boolean.TRUE.equals(EDITOR_WRITE_PATH.invoke(null, edited, edit.getKey(), edit.getValue()));
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("无法调用 RecipeJsonEditor.writePath", e);
            }
            assertTrue(written, "生产 RecipeJsonEditor.writePath 拒绝路径 " + edit.getKey()
                    + "：真实配方 JSON 的形状与规则假设不符");
        }
        return edited;
    }

    private static JsonObject packResource(String path) throws Exception {
        try (InputStream in = FilterCoreRecipeTest.class.getClassLoader().getResourceAsStream(path)) {
            assertNotNull(in, "缺少随包配方资源：" + path);
            return JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8))
                    .getAsJsonObject();
        }
    }
}
