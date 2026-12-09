package dimblend.craft.recipe;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.minecraft.resources.ResourceLocation;

/**
 * 沥青块三条需求（2026-12-10 批次）的口径：
 *
 * <ol>
 *   <li>取消沥青块的工作台配方 —— {@code createdieselgenerators:crafting/asphalt_block}
 *       按配方 ID 删除（同产物的搅拌配方是另一条路径，不能被连带删掉）；</li>
 *   <li>搅拌配方追加木屑 —— {@code createdieselgenerators:mixing/asphalt_block} 的
 *       2 砾 + 2 沙 + 100mB {@code c:crude_oil} + {@code heated} + 4 块产物全部原样，
 *       材料表末尾追加 1 个 {@code createdieselgenerators:wood_chip}；</li>
 *   <li>沥青地板 —— 石切机与 {@code create:cutting} 两条随包配方资源都是
 *       {@code createdieselgenerators:asphalt_block} -&gt; {@code dimblend_blocks:asphalt_floor} x4，
 *       并带齐 {@code neoforge:mod_loaded} 条件。</li>
 * </ol>
 *
 * <p>上游两条 CDG 配方（crafting 与 mixing）的原文来自
 * {@code createdieselgenerators-1.21.1-1.3.15.jar}，逐字复制到 {@link #UPSTREAM_CRAFTING}
 * 与 {@link #UPSTREAM_MIXING}；规则字段编辑经生产 {@code RecipeJsonEditor#writePath} 写进 fixture，
 * 与 {@code HugeDieselEngineRecipeRuleTest} 同一手法（Codec 往返本身只能实机验证）。</p>
 */
class AsphaltBlockRecipesTest {

    private static final ResourceLocation ASPHALT_BLOCK =
            ResourceLocation.parse("createdieselgenerators:asphalt_block");
    private static final ResourceLocation ASPHALT_FLOOR =
            ResourceLocation.parse("dimblend_blocks:asphalt_floor");
    private static final ResourceLocation WOOD_CHIP =
            ResourceLocation.parse("createdieselgenerators:wood_chip");

    private static final ResourceLocation CRAFTING_RECIPE =
            ResourceLocation.parse("createdieselgenerators:crafting/asphalt_block");
    private static final ResourceLocation MIXING_RECIPE =
            ResourceLocation.parse("createdieselgenerators:mixing/asphalt_block");

    private static final String STONECUTTING_PATH =
            "data/dimblend_craft/recipe/asphalt_floor_from_asphalt_block_stonecutting.json";
    private static final String CUTTING_PATH =
            "data/dimblend_craft/recipe/asphalt_floor_from_asphalt_block_cutting.json";

    /** CDG 1.3.15 的 crafting/asphalt_block.json 原文（只做缩进整理）。 */
    private static final String UPSTREAM_CRAFTING = """
            {
              "type": "minecraft:crafting_shaped",
              "pattern": [
                "SSS",
                "SCG",
                "GGG"
              ],
              "key": {
                "C": { "item": "createdieselgenerators:crude_oil_bucket" },
                "S": { "item": "minecraft:sand" },
                "G": { "item": "minecraft:gravel" }
              },
              "result": { "id": "createdieselgenerators:asphalt_block", "count": 8 }
            }
            """;

    /** CDG 1.3.15 的 mixing/asphalt_block.json 原文（只做缩进整理，字段与值未改动）。 */
    private static final String UPSTREAM_MIXING = """
            {
              "type": "create:mixing",
              "ingredients": [
                { "item": "minecraft:gravel" },
                { "item": "minecraft:gravel" },
                { "item": "minecraft:sand" },
                { "item": "minecraft:sand" },
                { "type": "fluid_tag", "fluid_tag": "c:crude_oil", "amount": 100 }
              ],
              "heatRequirement": "heated",
              "results": [
                { "id": "createdieselgenerators:asphalt_block", "count": 4 }
              ]
            }
            """;

    private static final Method EDITOR_WRITE_PATH = editorWritePath();

    // —— 需求 2：取消沥青块的工作台配方 ——

    @Test
    void asphaltBlockCraftingRecipeIsDeletedById() {
        RecipeEdit.DeleteByRecipeId rule = deleteRuleByLabel("沥青块工作台配方");
        assertNotNull(rule, "缺少规则「沥青块工作台配方」");
        assertEquals(Set.of(CRAFTING_RECIPE), rule.recipeIds(),
                "只能删 createdieselgenerators:crafting/asphalt_block 这一条，实际 " + rule.recipeIds());
        assertFalse(rule.defensive(),
                "CDG 1.3.15 无条件提供这条配方，未命中说明上游结构变了，必须是硬规则");
    }

    /**
     * 删除必须按配方 ID，不能按产物：同产物还有 create:mixing 的搅拌配方（需求 3 要保留并加木屑），
     * 按产物删除会把搅拌路径一起杀掉，沥青块就彻底不可获得。
     */
    @Test
    void noResultBasedRuleKillsTheAsphaltMixingPath() {
        for (RecipeEdit edit : RecipeEditRules.edits()) {
            if (edit instanceof RecipeEdit.DeleteByResultId delete) {
                assertFalse(delete.resultIds().matches(ASPHALT_BLOCK),
                        "规则「" + delete.label() + "」按产物 " + ASPHALT_BLOCK + " 删除："
                                + "会把要保留的搅拌配方一起删掉");
            }
            if (edit instanceof RecipeEdit.DeleteByRecipeId byId) {
                assertFalse(byId.recipeIds().contains(MIXING_RECIPE),
                        "规则「" + byId.label() + "」删掉了要加木屑的搅拌配方");
            }
        }
    }

    // —— 需求 3：搅拌配方追加木屑 ——

    @Test
    void mixingRuleAppendsWoodChipAndKeepsTheFiveUpstreamEntries() {
        RecipeEdit.ModifyRecipeFields rule = fieldRuleFor(MIXING_RECIPE);
        assertEquals("沥青块混合搅拌加木屑", rule.label());
        assertEquals(Set.of("ingredients"), rule.fieldEdits().keySet(),
                "只允许改材料表；heatRequirement / results 一个都不能动，实际 " + rule.fieldEdits().keySet());
        assertTrue(rule.requiredItems().isEmpty(),
                "木屑来自 CDG 本体，CDG 是配方来源本身，不需要 requiredItems 守卫");

        JsonArray ingredients = ingredientsOf(rule);
        assertEquals(6, ingredients.size(),
                "原 5 条材料（2 砾 + 2 沙 + 流体）+ 木屑 1 条，实际 " + ingredients);

        assertEquals(2, countItem(ingredients, "minecraft:gravel"), "砾石必须保留 2 条");
        assertEquals(2, countItem(ingredients, "minecraft:sand"), "沙子必须保留 2 条");
        assertEquals(1, countItem(ingredients, WOOD_CHIP.toString()), "木屑必须恰好 1 条");

        // 流体条目原样：type=fluid_tag / fluid_tag=c:crude_oil / amount=100
        JsonObject fluid = null;
        for (JsonElement element : ingredients) {
            if (element.getAsJsonObject().has("fluid_tag")) {
                fluid = element.getAsJsonObject();
                break;
            }
        }
        assertNotNull(fluid, "100mB 原油流体条目丢失：" + ingredients);
        assertEquals("fluid_tag", fluid.get("type").getAsString(), "流体条目类型必须原样");
        assertEquals("c:crude_oil", fluid.get("fluid_tag").getAsString(), "原油标签必须原样");
        assertEquals(100, fluid.get("amount").getAsInt(), "原油用量必须仍是 100mB");

        // 木屑排在材料表末尾（追加语义，不打乱上游顺序）。
        assertEquals(WOOD_CHIP.toString(), itemOf(ingredients.get(ingredients.size() - 1)),
                "木屑必须追加在材料表末尾，实际 " + ingredients);
    }

    /** 规则落在真实上游 JSON 上：热档、产物与材料顺序必须全部保持，只多一条木屑。 */
    @Test
    void mixingFixtureKeepsHeatAndFourBlocksWhileGainingWoodChip() {
        JsonObject before = JsonParser.parseString(UPSTREAM_MIXING).getAsJsonObject();
        JsonObject after = applyFieldEdits(before, fieldRuleFor(MIXING_RECIPE).fieldEdits());

        assertEquals(before.get("heatRequirement"), after.get("heatRequirement"),
                "heatRequirement 必须是上游原样的 heated");
        assertEquals("heated", after.get("heatRequirement").getAsString(), "仍然是加热档");
        assertEquals(before.get("results"), after.get("results"),
                "产物必须仍是 4 个沥青块，数量与 chance 一律不动");
        JsonObject result = after.getAsJsonArray("results").get(0).getAsJsonObject();
        assertEquals(ASPHALT_BLOCK.toString(), result.get("id").getAsString(), "产物必须是沥青块");
        assertEquals(4, result.get("count").getAsInt(), "一次搅拌必须产出 4 块");

        JsonArray ingredients = after.getAsJsonArray("ingredients");
        assertEquals(6, ingredients.size(), "真实上游 5 条材料 + 木屑 = 6，实际 " + ingredients);
        assertEquals(before.getAsJsonArray("ingredients").get(0), ingredients.get(0),
                "砾石条目原样（追加不得打乱顺序）");
        assertEquals(before.getAsJsonArray("ingredients").get(4), ingredients.get(4),
                "流体条目原样");
        assertEquals(WOOD_CHIP.toString(), itemOf(ingredients.get(5)), "末尾必须是木屑");

        // 幂等：同一规则再写一次不得产生任何差异（字段写入是整值覆盖）。
        JsonObject twice = applyFieldEdits(after, fieldRuleFor(MIXING_RECIPE).fieldEdits());
        assertEquals(after, twice, "同一规则重复应用后 JSON 必须完全一致");
    }

    // —— 需求 4：沥青地板（石切机 / 动力切割） ——

    @Test
    void stonecuttingRecipeParsesAsOneBlockToFourFloors() throws Exception {
        JsonObject recipe = packResource(STONECUTTING_PATH);

        assertEquals("minecraft:stonecutting", recipe.get("type").getAsString(),
                "石切机配方类型必须是 minecraft:stonecutting");
        assertEquals(ASPHALT_BLOCK.toString(),
                recipe.getAsJsonObject("ingredient").get("item").getAsString(),
                "切石机输入必须是 1 个沥青块");
        JsonObject result = recipe.getAsJsonObject("result");
        assertEquals(ASPHALT_FLOOR.toString(), result.get("id").getAsString(),
                "产物必须是沥青地板");
        assertEquals(4, result.get("count").getAsInt(), "1 沥青块必须切出 4 块沥青地板");

        assertEquals(Set.of("createdieselgenerators", "dimblend_blocks"),
                modLoadedMods(recipe),
                "石切机配方必须同时要求沥青块来源与沥青地板来源两个 mod");
    }

    @Test
    void cuttingRecipeParsesAsOneBlockToFourFloors() throws Exception {
        JsonObject recipe = packResource(CUTTING_PATH);

        assertEquals("create:cutting", recipe.get("type").getAsString(),
                "动力切割配方类型必须是 create:cutting");
        JsonArray ingredients = recipe.getAsJsonArray("ingredients");
        assertEquals(1, ingredients.size(), "动力切割只吃 1 个沥青块，实际 " + ingredients);
        assertEquals(ASPHALT_BLOCK.toString(),
                ingredients.get(0).getAsJsonObject().get("item").getAsString(),
                "动力切割输入必须是沥青块");

        JsonArray results = recipe.getAsJsonArray("results");
        assertEquals(1, results.size(), "动力切割只有一条产物，实际 " + results);
        JsonObject result = results.get(0).getAsJsonObject();
        assertEquals(ASPHALT_FLOOR.toString(), result.get("id").getAsString(), "产物必须是沥青地板");
        assertEquals(4, result.get("count").getAsInt(), "1 沥青块必须切出 4 块沥青地板");

        assertEquals(200, recipe.get("processing_time").getAsInt(),
                "processing_time 必须显式写出（Create 的 cutting 配方可省略该字段，"
                        + "省略会让耗时随上游默认值漂移）");

        assertEquals(Set.of("create", "createdieselgenerators", "dimblend_blocks"),
                modLoadedMods(recipe),
                "动力切割配方必须同时要求 Create（create:cutting 序列化器）、"
                        + "沥青块来源与沥青地板来源");
    }

    /** 新配方是随包资源，不许被任何删除 / 改写规则命中（否则规则表会在重载时把它们抹掉）。 */
    @Test
    void newRecipesAreNotTouchedByAnyRule() {
        Set<ResourceLocation> newRecipeIds = Set.of(
                ResourceLocation.parse("dimblend_craft:asphalt_floor_from_asphalt_block_stonecutting"),
                ResourceLocation.parse("dimblend_craft:asphalt_floor_from_asphalt_block_cutting"));
        for (RecipeEdit edit : RecipeEditRules.edits()) {
            if (edit instanceof RecipeEdit.DeleteByRecipeId delete) {
                for (ResourceLocation id : newRecipeIds) {
                    assertFalse(delete.recipeIds().contains(id),
                            "规则「" + delete.label() + "」删掉了随包新配方 " + id);
                }
            }
            if (edit instanceof RecipeEdit.FieldModify fields) {
                for (ResourceLocation id : newRecipeIds) {
                    assertFalse(fields.matchesId(id),
                            "规则「" + fields.label() + "」改写了随包新配方 " + id);
                }
            }
        }
    }

    // —— helpers ——

    private static RecipeEdit.DeleteByRecipeId deleteRuleByLabel(String label) {
        for (RecipeEdit edit : RecipeEditRules.edits()) {
            if (edit instanceof RecipeEdit.DeleteByRecipeId delete && label.equals(delete.label())) {
                return delete;
            }
        }
        return null;
    }

    private static RecipeEdit.ModifyRecipeFields fieldRuleFor(ResourceLocation recipeId) {
        for (RecipeEdit edit : RecipeEditRules.edits()) {
            if (edit instanceof RecipeEdit.ModifyRecipeFields fields && fields.matchesId(recipeId)) {
                return fields;
            }
        }
        throw new AssertionError("规则表中缺少对 " + recipeId + " 的字段改写规则");
    }

    private static JsonArray ingredientsOf(RecipeEdit.ModifyRecipeFields rule) {
        JsonElement raw = rule.fieldEdits().get("ingredients");
        assertNotNull(raw, "规则「" + rule.label() + "」未改写 ingredients 字段");
        assertTrue(raw.isJsonArray(), "规则「" + rule.label() + "」的 ingredients 必须是 JSON 数组");
        return raw.getAsJsonArray();
    }

    private static int countItem(JsonArray ingredients, String item) {
        int found = 0;
        for (JsonElement element : ingredients) {
            JsonElement value = element.getAsJsonObject().get("item");
            if (value != null && item.equals(value.getAsString())) {
                found++;
            }
        }
        return found;
    }

    private static String itemOf(JsonElement ingredient) {
        JsonElement item = ingredient.getAsJsonObject().get("item");
        return item == null ? "<no-item:" + ingredient + ">" : item.getAsString();
    }

    /** 收集 neoforge:conditions 里的 mod_loaded 目标；同一个 mod 写两次会在这里暴露。 */
    private static Set<String> modLoadedMods(JsonObject recipe) {
        JsonElement rawConditions = recipe.get("neoforge:conditions");
        assertNotNull(rawConditions, "随包跨 mod 配方必须带 neoforge:conditions: " + recipe.keySet());
        assertTrue(rawConditions.isJsonArray(), "neoforge:conditions 必须是 JSON 数组");
        Set<String> mods = new LinkedHashSet<>();
        for (JsonElement element : rawConditions.getAsJsonArray()) {
            JsonObject condition = element.getAsJsonObject();
            assertEquals("neoforge:mod_loaded", condition.get("type").getAsString(),
                    "本批两条配方只用 mod_loaded 条件，实际 " + condition);
            assertTrue(mods.add(condition.get("modid").getAsString()),
                    "neoforge:conditions 里 mod 条目重复：" + condition);
        }
        return mods;
    }

    private static JsonObject packResource(String path) throws Exception {
        try (InputStream in = AsphaltBlockRecipesTest.class.getClassLoader().getResourceAsStream(path)) {
            assertNotNull(in, "缺少随包配方资源：" + path);
            return JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8))
                    .getAsJsonObject();
        }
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
