package dimblend.craft.recipe;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.minecraft.resources.ResourceLocation;

/**
 * 抽油机井口「配重改造」规则的自检（2026-12-07 批次，需求 10）。
 *
 * <p>fixture 逐字取自整合包 {@code createdieselgenerators-1.21.1-1.3.15.jar} 的
 * {@code data/createdieselgenerators/recipe/crafting/pumpjack_hole.json}：
 * 图案 {@code " P " / "cCc" / " P "}，{@code C = create:copper_casing}、
 * {@code c = minecraft:chain}、{@code P = create:fluid_pipe}、产物
 * {@code createdieselgenerators:pumpjack_hole ×1}。</p>
 *
 * <p>本类不引导 {@code Bootstrap}：只验证规则表结构与字段写入结果（与 {@link RecipeEditRulesTest}
 * 的 {@code writePath} 口径相同），真实 serializer 解码需在 GameTest / 实机里确认。</p>
 */
class PumpjackHoleRecipeRuleTest {

    private static final ResourceLocation RECIPE_ID =
            ResourceLocation.parse("createdieselgenerators:crafting/pumpjack_hole");
    private static final ResourceLocation RESULT_ID =
            ResourceLocation.parse("createdieselgenerators:pumpjack_hole");

    private static final String UPSTREAM_JSON = """
            {
              "type": "minecraft:crafting_shaped",
              "pattern": [
                " P ",
                "cCc",
                " P "
              ],
              "key": {
                "C": {
                  "item": "create:copper_casing"
                },
                "c": {
                  "item": "minecraft:chain"
                },
                "P": {
                  "item": "create:fluid_pipe"
                }
              },
              "result": {
                "id": "createdieselgenerators:pumpjack_hole",
                "count": 1
              }
            }
            """;

    @Test
    void ruleExistsWithTheExactPatternAndRequiredItems() {
        RecipeEdit.ModifyRecipeFields rule = fieldRule();
        assertEquals("抽油机井口配重改造", rule.label());
        assertEquals(Set.of(RECIPE_ID), rule.recipeIds());
        assertEquals(Set.of(
                ResourceLocation.parse("minecraft:chain"),
                ResourceLocation.parse("create:sturdy_sheet"),
                ResourceLocation.parse("create:copper_casing"),
                ResourceLocation.parse("create:fluid_pipe")),
                rule.requiredItems(), "四样写入物品都要过 requiredItems 守卫");
        assertEquals(Set.of("pattern", "key.c", "key.S", "key.C", "key.P"),
                rule.fieldEdits().keySet(), "规则必须同时改图案与四个符号，任何缺一项都会静默漏改");
        assertEquals(json("[\"cSc\", \"cCc\", \"cPc\"]"), rule.fieldEdits().get("pattern"));
    }

    @Test
    void upstreamFixtureTransformsToTheLockedNineSlotLayout() {
        JsonObject edited = applyRule(fixture());
        // 层 1：图案与符号表整段覆盖。
        assertEquals(json("[\"cSc\", \"cCc\", \"cPc\"]"), edited.get("pattern"));
        assertEquals(json("{\"item\": \"minecraft:chain\"}"), edited.getAsJsonObject("key").get("c"));
        assertEquals(json("{\"item\": \"create:sturdy_sheet\"}"), edited.getAsJsonObject("key").get("S"));
        assertEquals(json("{\"item\": \"create:copper_casing\"}"), edited.getAsJsonObject("key").get("C"));
        assertEquals(json("{\"item\": \"create:fluid_pipe\"}"), edited.getAsJsonObject("key").get("P"));
        // 层 2：按 pattern + key 展开成 9 格，逐格断言（不是断言规则字符串）。
        assertEquals(List.of(
                "minecraft:chain", "create:sturdy_sheet", "minecraft:chain",
                "minecraft:chain", "create:copper_casing", "minecraft:chain",
                "minecraft:chain", "create:fluid_pipe", "minecraft:chain"),
                expandGrid(edited));
        // 层 3：类型、产物 ID 与数量必须原样（这次只改材料与图案）。
        assertEquals(json("\"minecraft:crafting_shaped\""), edited.get("type"));
        assertEquals(json("""
                {"id": "createdieselgenerators:pumpjack_hole", "count": 1}
                """), edited.get("result"));
    }

    /** 图案里出现的符号集合必须恰好是符号表的全部键——多一个少一个都会让 ShapedRecipePattern 解码失败。 */
    @Test
    void everyKeySymbolIsUsedAndEveryPatternSlotIsFilled() {
        JsonObject edited = applyRule(fixture());
        Set<String> used = new java.util.LinkedHashSet<>();
        for (JsonElement row : edited.getAsJsonArray("pattern")) {
            for (char symbol : row.getAsString().toCharArray()) {
                assertTrue(symbol != ' ', "新图案不允许留空槽（锁定 9 格全用）");
                used.add(String.valueOf(symbol));
            }
        }
        assertEquals(edited.getAsJsonObject("key").keySet(), used,
                "key 符号表必须与图案实际使用的符号完全一致");
    }

    /** 同一产物不能被网格规则同时命中：字段规则会先消费配方，网格规则永远看不到它。 */
    @Test
    void noGridRuleAlsoTargetsTheSameResult() {
        for (RecipeEdit edit : RecipeEditRules.edits()) {
            if (edit instanceof RecipeEdit.ModifyShapedGrid grid) {
                assertTrue(!grid.resultTargets().contains(RESULT_ID),
                        "网格规则「" + grid.label() + "」也按产物命中抽油机井口，会在字段规则之后空转");
            }
        }
    }

    private static RecipeEdit.ModifyRecipeFields fieldRule() {
        for (RecipeEdit edit : RecipeEditRules.edits()) {
            if (edit instanceof RecipeEdit.ModifyRecipeFields fields && fields.matchesId(RECIPE_ID)) {
                return fields;
            }
        }
        throw new AssertionError("规则表中缺少抽油机井口规则 " + RECIPE_ID);
    }

    private static JsonObject fixture() {
        return JsonParser.parseString(UPSTREAM_JSON).getAsJsonObject();
    }

    private static JsonObject applyRule(JsonObject fixture) {
        JsonObject edited = fixture.deepCopy();
        for (Map.Entry<String, JsonElement> edit : fieldRule().fieldEdits().entrySet()) {
            boolean written;
            try {
                written = Boolean.TRUE.equals(
                        EDITOR_WRITE_PATH.invoke(null, edited, edit.getKey(), edit.getValue()));
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("无法调用 RecipeJsonEditor.writePath", e);
            }
            assertTrue(written, "生产 RecipeJsonEditor.writePath 拒绝路径 " + edit.getKey()
                    + "：真实配方 JSON 的形状与规则假设不符");
        }
        return edited;
    }

    /** 按 pattern + key 展开成 3×3 行优先材料 id 列表。 */
    private static List<String> expandGrid(JsonObject recipe) {
        JsonObject key = recipe.getAsJsonObject("key");
        List<String> slots = new ArrayList<>(9);
        for (JsonElement row : recipe.getAsJsonArray("pattern")) {
            for (char symbol : row.getAsString().toCharArray()) {
                JsonObject ingredient = key.getAsJsonObject(String.valueOf(symbol));
                assertNotNull(ingredient, "符号 " + symbol + " 在 key 里不存在");
                slots.add(ingredient.get("item").getAsString());
            }
        }
        return slots;
    }

    private static JsonElement json(String text) {
        return JsonParser.parseString(text);
    }

    private static final Method EDITOR_WRITE_PATH = editorWritePath();

    /** 反射取得生产 {@code RecipeJsonEditor.writePath}，测试不复制路径写入算法。 */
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
}
