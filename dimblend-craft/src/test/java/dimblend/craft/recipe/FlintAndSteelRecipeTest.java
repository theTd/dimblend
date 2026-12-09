package dimblend.craft.recipe;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.minecraft.resources.ResourceLocation;

/**
 * 打火石合成（{@code minecraft:flint_and_steel}）「铁锭改铁粒、产物 1 份」的规则口径
 * （2026-12-10 需求）。
 *
 * <p>原版 1.21.1 的 {@code data/minecraft/recipe/flint_and_steel.json}（
 * {@code versions/1.21.1/1.21.1.jar} 逐字核实）是 {@code minecraft:crafting_shapeless}，
 * {@code category = equipment}，材料只有 {@code minecraft:iron_ingot} + {@code minecraft:flint}，
 * 产物 {@code minecraft:flint_and_steel} x1。本测试钉死三件事：</p>
 *
 * <ol>
 *   <li>材料表整段重写成「铁粒 + 燧石」——铁锭一个不剩、燧石原样；</li>
 *   <li>产物字段一个不动（{@code count} 本来就是 1，需求「产物 1 份」无需改写）；</li>
 *   <li>不得走全局材料替换：铁锭是全包最常用材料之一，全局替换会改写上千条无关配方。</li>
 * </ol>
 *
 * <p>字段编辑用生产 {@code RecipeJsonEditor#writePath} 写进原版 fixture，
 * 与 {@code HugeDieselEngineRecipeRuleTest} 同一手法（Codec 往返本身只能实机验证）。</p>
 */
class FlintAndSteelRecipeTest {

    private static final ResourceLocation RECIPE_ID =
            ResourceLocation.parse("minecraft:flint_and_steel");

    private static final ResourceLocation IRON_INGOT = ResourceLocation.parse("minecraft:iron_ingot");
    private static final ResourceLocation IRON_NUGGET = ResourceLocation.parse("minecraft:iron_nugget");
    private static final ResourceLocation FLINT = ResourceLocation.parse("minecraft:flint");

    /** 原版 1.21.1 配方原文（只做缩进整理，字段与值未改动）。 */
    private static final String VANILLA = """
            {
              "type": "minecraft:crafting_shapeless",
              "category": "equipment",
              "ingredients": [
                { "item": "minecraft:iron_ingot" },
                { "item": "minecraft:flint" }
              ],
              "result": { "count": 1, "id": "minecraft:flint_and_steel" }
            }
            """;

    private static final Method EDITOR_WRITE_PATH = editorWritePath();

    /** 规则只改材料表：铁锭 -> 铁粒，燧石原样，两项材料不多不少。 */
    @Test
    void ruleReplacesIronIngotWithNuggetAndKeepsFlint() {
        RecipeEdit.ModifyRecipeFields rule = fieldRuleFor(RECIPE_ID);

        assertEquals("打火石铁锭改铁粒", rule.label(), "规则名必须与需求对应");
        assertEquals(Set.of("ingredients"), rule.fieldEdits().keySet(),
                "打火石只允许改材料表，实际 " + rule.fieldEdits().keySet());
        assertTrue(rule.requiredItems().isEmpty(),
                "铁粒与燧石都是原版物品，不需要 requiredItems 守卫");

        JsonArray ingredients = ingredientsOf(rule);
        assertEquals(2, ingredients.size(), "原版材料正好两项（铁锭 + 燧石），实际 " + ingredients);
        assertEquals(IRON_NUGGET.toString(), itemOf(ingredients.get(0)),
                "第一格材料必须是铁粒");
        assertEquals(FLINT.toString(), itemOf(ingredients.get(1)),
                "第二格燧石必须原样保留");
        assertFalse(ingredients.get(0).getAsJsonObject().has("tag"),
                "整值覆盖后不得残留 tag 字段：" + ingredients.get(0));
        assertFalse(ingredients.get(0).getAsJsonObject().has("count"),
                "材料不携带数量：" + ingredients.get(0));
    }

    /** 产物必须原样：仍是 {@code minecraft:flint_and_steel} 且数量 1。 */
    @Test
    void resultStaysFlintAndSteelAtOne() {
        JsonObject before = JsonParser.parseString(VANILLA).getAsJsonObject();
        JsonObject after = applyFieldEdits(before, fieldRuleFor(RECIPE_ID).fieldEdits());

        assertEquals(before.get("result"), after.get("result"),
                "产物 ID 与数量必须原样（需求「产物 1 份」= 原版 count 1，不另写）");
        JsonObject result = after.getAsJsonObject("result");
        assertEquals("minecraft:flint_and_steel", result.get("id").getAsString(),
                "产物必须仍是打火石");
        assertEquals(1, result.get("count").getAsInt(), "一次合成必须只出 1 个打火石");

        assertFalse(fieldRuleFor(RECIPE_ID).fieldEdits().containsKey("result.count"),
                "规则不应显式改写产物数量：原版就是 1，改写只会掩盖上游变化");

        // 配方类型与分类保持原样：无序合成的形状不能被字段编辑破坏。
        assertEquals(before.get("type"), after.get("type"), "配方类型不得变化");
        assertEquals(before.get("category"), after.get("category"), "category 必须原样");

        JsonArray reworked = after.getAsJsonArray("ingredients");
        assertEquals(2, reworked.size(), "重写后仍是两项材料，实际 " + reworked);
        for (JsonElement element : reworked) {
            assertFalse(IRON_INGOT.toString().equals(itemOf(element)),
                    "铁锭必须全部被换成铁粒，实际 " + reworked);
        }
    }

    /** 硬约束：不得用全局材料替换改铁锭，也不得让别的规则删掉 / 改写这条配方。 */
    @Test
    void ironIngotIsNotGloballyReplacedAndNoOtherRuleConsumesTheRecipe() {
        for (RecipeEdit edit : RecipeEditRules.edits()) {
            if (edit instanceof RecipeEdit.ReplaceIngredient replace) {
                assertFalse(replace.from().equals(RecipeEdit.IngredientTarget.item(IRON_INGOT.toString())),
                        "规则「" + replace.label() + "」用全局材料替换命中铁锭："
                                + "铁锭是全包常见材料，只能按配方 ID 改打火石这一条");
            }
            if (edit instanceof RecipeEdit.DeleteByRecipeId delete) {
                assertFalse(delete.recipeIds().contains(RECIPE_ID),
                        "规则「" + delete.label() + "」删掉了打火石的合成配方");
            }
            if (edit instanceof RecipeEdit.ModifyShapedGrid grid) {
                assertFalse(grid.resultTargets().contains(RECIPE_ID),
                        "打火石是 crafting_shapeless，网格规则对它永远不生效，"
                                + "规则「" + grid.label() + "」属于空转");
            }
        }

        // 执行器命中第一条字段规则后直接 continue：同一配方只能有一条字段规则。
        int fieldRules = 0;
        for (RecipeEdit edit : RecipeEditRules.edits()) {
            if (edit instanceof RecipeEdit.FieldModify fields && fields.matchesId(RECIPE_ID)) {
                fieldRules++;
            }
        }
        assertEquals(1, fieldRules, "同一配方只能有一条字段规则，否则后者被饿死");
    }

    // —— helpers ——

    /** 取出精确命中给定配方 ID 的字段规则；缺失即失败。 */
    private static RecipeEdit.ModifyRecipeFields fieldRuleFor(ResourceLocation recipeId) {
        RecipeEdit.ModifyRecipeFields found = null;
        for (RecipeEdit edit : RecipeEditRules.edits()) {
            if (edit instanceof RecipeEdit.ModifyRecipeFields fields && fields.matchesId(recipeId)) {
                if (found != null) {
                    throw new AssertionError("配方 " + recipeId + " 有多条字段规则："
                            + found.label() + " / " + fields.label());
                }
                found = fields;
            }
        }
        if (found == null) {
            throw new AssertionError("规则表中缺少对 " + recipeId + " 的字段改写规则");
        }
        return found;
    }

    private static JsonArray ingredientsOf(RecipeEdit.ModifyRecipeFields rule) {
        JsonElement raw = rule.fieldEdits().get("ingredients");
        assertNotNull(raw, "规则「" + rule.label() + "」未改写 ingredients 字段");
        assertTrue(raw.isJsonArray(), "规则「" + rule.label() + "」的 ingredients 必须是 JSON 数组");
        return raw.getAsJsonArray();
    }

    private static String itemOf(JsonElement ingredient) {
        JsonObject object = ingredient.getAsJsonObject();
        JsonElement item = object.get("item");
        return item == null ? "<no-item:" + object + ">" : item.getAsString();
    }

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

    /** 用生产 {@code RecipeJsonEditor.writePath} 把字段编辑写进 fixture 的深拷贝。 */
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
}
