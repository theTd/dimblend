package dimblend.craft.recipe;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
 * 巨型柴油机合成（{@code createdieselgenerators:crafting/huge_diesel_engine}）
 * 「两格黄铜板换原版活塞」的规则口径（2026-12-07 需求）。
 *
 * <p>上游配方已从 CDG 1.21.1-1.3.15 jar 逐字核实（见 {@link #UPSTREAM}）：
 * {@code pattern} 为 {@code "AFA"/"SES"/"PBP"}，{@code key.S = {"tag": "c:plates/brass"}}
 * 在图案里出现两格（第 4、6 槽），{@code key.B = {"tag": "c:storage_blocks/brass"}} 是黄铜块、
 * 不在本次需求内。</p>
 *
 * <p>本测试钉死三件事：
 * <ol>
 * <li>{@code key.S} 整值改写成互斥的 {@code {"item": "minecraft:piston"}}，<b>不残留 tag</b>；</li>
 * <li>其余键位（A/F/E/P/B）与 pattern 原样，{@code key.B} 的 tag 仍保留；</li>
 * <li>该配方只有一条字段规则命中、没有并存的网格规则——执行器字段规则命中即 continue，
 * 两条并存会让后一条饿死（A 位格金锭由同一条规则的 {@code key.A} 承担）。</li>
 * </ol></p>
 */
class HugeDieselEngineRecipeRuleTest {

    private static final ResourceLocation RECIPE_ID =
            ResourceLocation.parse("createdieselgenerators:crafting/huge_diesel_engine");

    /** 从 jar 复制的上游配方原文（不含任何本项目规则）。 */
    private static final String UPSTREAM = """
            {
              "type": "minecraft:crafting_shaped",
              "pattern": [
                "AFA",
                "SES",
                "PBP"
              ],
              "key": {
                "E": { "item": "create:steam_engine" },
                "B": { "tag": "c:storage_blocks/brass" },
                "S": { "tag": "c:plates/brass" },
                "F": { "item": "minecraft:flint_and_steel" },
                "A": { "item": "create:andesite_alloy" },
                "P": { "item": "create:fluid_pipe" }
              },
              "result": { "id": "createdieselgenerators:huge_diesel_engine" }
            }
            """;

    private static final Method EDITOR_WRITE_PATH;

    static {
        try {
            EDITOR_WRITE_PATH = RecipeJsonEditor.class
                    .getDeclaredMethod("writePath", JsonObject.class, String.class, JsonElement.class);
            EDITOR_WRITE_PATH.setAccessible(true);
        } catch (ReflectiveOperationException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    @Test
    void brassPlatesBecomeVanillaPistonsWithoutLeftoverTag() {
        JsonObject before = JsonParser.parseString(UPSTREAM).getAsJsonObject();
        JsonObject after = applyFieldEdits(before, ruleFor(RECIPE_ID));

        JsonObject piston = after.getAsJsonObject("key").getAsJsonObject("S");
        assertEquals("minecraft:piston", piston.get("item").getAsString(), "S 位必须是原版活塞");
        assertFalse(piston.has("tag"), "整值覆盖后不得残留 tag 字段: " + piston);
        assertFalse(piston.has("count"), "材料不携带数量: " + piston);

        // 图案两处 S 都改到了：第 4、6 槽
        List<String> slots = expandGrid(after);
        assertEquals("minecraft:piston", slots.get(3), "槽 4（第 2 行第 1 格）");
        assertEquals("minecraft:piston", slots.get(5), "槽 6（第 2 行第 3 格）");
        assertEquals("create:steam_engine", slots.get(4), "中间格保持蒸汽引擎");
    }

    @Test
    void otherKeysAndPatternStayUntouched() {
        JsonObject before = JsonParser.parseString(UPSTREAM).getAsJsonObject();
        JsonObject after = applyFieldEdits(before, ruleFor(RECIPE_ID));

        for (String symbol : new String[]{"F", "E", "P", "B"}) {
            assertEquals(before.getAsJsonObject("key").get(symbol),
                    after.getAsJsonObject("key").get(symbol),
                    "key." + symbol + " 不在本次需求内，不得改写");
        }
        assertEquals(before.getAsJsonArray("pattern"), after.getAsJsonArray("pattern"),
                "pattern 必须原样");
        assertEquals(before.get("result"), after.get("result"), "产物 ID 与数量必须原样");
        assertEquals(before.get("type"), after.get("type"), "配方类型不得变化");
    }

    @Test
    void andesiteAlloySlotsKeepTheExistingGolemSteelRequirement() {
        JsonObject before = JsonParser.parseString(UPSTREAM).getAsJsonObject();
        JsonObject after = applyFieldEdits(before, ruleFor(RECIPE_ID));

        // 3.5 段既有口径（原网格规则 slots 1、3）：两处 A 仍改格金锭。
        // 字段规则先于网格规则消费配方，所以它并入同一条规则，不得丢。
        assertEquals("eternal_starlight:golem_steel_ingot",
                after.getAsJsonObject("key").getAsJsonObject("A").get("item").getAsString());
        List<String> slots = expandGrid(after);
        assertEquals("eternal_starlight:golem_steel_ingot", slots.get(0));
        assertEquals("eternal_starlight:golem_steel_ingot", slots.get(2));
    }

    @Test
    void ruleCoversExactlyThisRecipeAndHasNoCompetingGridRule() {
        List<RecipeEdit> edits = RecipeEditRules.edits();
        List<RecipeEdit.ModifyRecipeFields> fieldRules = new ArrayList<>();
        for (RecipeEdit edit : edits) {
            if (edit instanceof RecipeEdit.ModifyRecipeFields fields && fields.recipeIds().contains(RECIPE_ID)) {
                fieldRules.add(fields);
            }
        }
        assertEquals(1, fieldRules.size(), "同一配方只能有一条字段规则，否则后者被饿死");

        RecipeEdit.ModifyRecipeFields rule = fieldRules.get(0);
        assertEquals(Set.of("key.A", "key.S"), rule.fieldEdits().keySet(),
                "字段规则只应改这两个符号");
        assertTrue(rule.requiredItems().contains(ResourceLocation.parse("eternal_starlight:golem_steel_ingot")),
                "格金锭来自可选 mod，必须声明 requiredItems 以免整条配方解码失败");

        for (RecipeEdit edit : edits) {
            if (edit instanceof RecipeEdit.ModifyShapedGrid grid) {
                assertFalse(grid.resultTargets().contains(ResourceLocation.parse("createdieselgenerators:huge_diesel_engine")),
                        "网格规则会被同配方的字段规则饿死，必须合并而不是并存");
            }
        }
    }

    /** 从生产规则表取出该配方的字段规则编辑表。 */
    private static Map<String, JsonElement> ruleFor(ResourceLocation recipeId) {
        for (RecipeEdit edit : RecipeEditRules.edits()) {
            if (edit instanceof RecipeEdit.ModifyRecipeFields fields && fields.recipeIds().contains(recipeId)) {
                return fields.fieldEdits();
            }
        }
        throw new AssertionError("规则表缺少 " + recipeId + " 的字段规则");
    }

    /** 用生产 {@code writePath} 把字段编辑写进 fixture 的深拷贝。 */
    private static JsonObject applyFieldEdits(JsonObject fixture, Map<String, JsonElement> fieldEdits) {
        JsonObject edited = fixture.deepCopy();
        for (Map.Entry<String, JsonElement> edit : fieldEdits.entrySet()) {
            boolean written;
            try {
                written = Boolean.TRUE.equals(EDITOR_WRITE_PATH.invoke(null, edited, edit.getKey(), edit.getValue()));
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("无法调用 RecipeJsonEditor.writePath", e);
            }
            assertTrue(written, "生产 RecipeJsonEditor.writePath 拒绝路径 " + edit.getKey());
        }
        return edited;
    }

    /** 按 pattern + key 展开成 3×3 行优先槽位（空位记 empty）。 */
    private static List<String> expandGrid(JsonObject recipe) {
        JsonObject key = recipe.getAsJsonObject("key");
        List<String> slots = new ArrayList<>(9);
        for (JsonElement row : recipe.getAsJsonArray("pattern")) {
            for (char symbol : row.getAsString().toCharArray()) {
                slots.add(symbol == ' ' ? "empty" : describeIngredient(key.getAsJsonObject(String.valueOf(symbol))));
            }
        }
        return slots;
    }

    private static String describeIngredient(JsonElement ingredient) {
        JsonObject object = ingredient.getAsJsonObject();
        if (object.has("tag")) {
            return "#" + object.get("tag").getAsString();
        }
        if (object.has("item")) {
            return object.get("item").getAsString();
        }
        return "<other:" + object + ">";
    }
}
