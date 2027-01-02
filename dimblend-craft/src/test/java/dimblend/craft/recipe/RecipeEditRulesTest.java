package dimblend.craft.recipe;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.minecraft.resources.ResourceLocation;

/**
 * 规则表自检：规则之间不得互相矛盾，且黄铜两条配方的口径必须与需求一致。
 *
 * <p>背景：2026-10-31 早先一轮把黄铜改成「仅超级加热可产出」，为此删掉了
 * {@code create:mixing/brass_ingot}。同一天用户改口为「保留两者、不改优先度、
 * 普通加热配方改为 8 铜粒 + 8 锌粒 = 1 黄铜锭」，于是删除规则必须撤掉、
 * 改为对该配方的字段改写。本类把这条口径钉死，防止删除规则又被加回来
 * （那种矛盾在运行期只留一条 WARN 日志，游戏里完全看不出异常）。</p>
 *
 * <p>2026-11-03 批次 M1 / T-01 起，本类还覆盖五条新增运行时规则（拆解台特殊配方、
 * 森罗生面团、疣猪兽皮、末影袋、经验泵），并禁止把末影珍珠 / 末影之眼写成全局材料替换。</p>
 */
class RecipeEditRulesTest {

    private static final ResourceLocation HEATED_BRASS = ResourceLocation.parse("create:mixing/brass_ingot");
    private static final ResourceLocation SUPERHEATED_BRASS =
            ResourceLocation.parse("dimblend_craft:brass_ingot_from_superheated_mixing");
    private static final ResourceLocation UPSTREAM_LEVITITE = ResourceLocation.parse("aeronautics:mixing/levitite_blend");
    private static final ResourceLocation SUPERHEATED_LEVITITE =
            ResourceLocation.parse("dimblend_craft:levitite_blend_from_superheated_mixing");
    private static final ResourceLocation RAILWAY_CASING = ResourceLocation.parse("create:railway_casing");
    private static final ResourceLocation TRAIN_DOOR = ResourceLocation.parse("create:crafting/kinetics/train_door");
    private static final ResourceLocation TRAIN_TRAPDOOR =
            ResourceLocation.parse("create:crafting/kinetics/train_trapdoor");
    private static final ResourceLocation TRAIN_CONTROLS =
            ResourceLocation.parse("create:crafting/kinetics/controls");

    // —— 2026-11-03 批次 M1 / T-01 的目标 ——

    private static final Set<ResourceLocation> TWILIGHT_UNCRAFTING_SPECIAL = Set.of(
            ResourceLocation.parse("twilightforest:uncrafting/tipped_arrow"),
            ResourceLocation.parse("twilightforest:uncrafting/written_book"),
            ResourceLocation.parse("twilightforest:relinquish_keepsakes"));
    private static final ResourceLocation RAW_DOUGH = ResourceLocation.parse("kaleidoscope_cookery:raw_dough");
    private static final ResourceLocation HOGLIN_HIDE_SPICY =
            ResourceLocation.parse("kaleidoscope_nether:hoglin_hide");
    private static final ResourceLocation HOGLIN_HIDE_COLD = ResourceLocation.parse("cold_sweat:hoglin_hide");
    private static final ResourceLocation ENDER_POUCH = ResourceLocation.parse("enderstorage:ender_pouch");
    private static final ResourceLocation XP_PUMP_UPGRADE =
            ResourceLocation.parse("sophisticatedbackpacks:xp_pump_upgrade");
    private static final ResourceLocation ENDER_EYE = ResourceLocation.parse("minecraft:ender_eye");
    private static final ResourceLocation ENDER_PEARLS = ResourceLocation.parse("c:ender_pearls");
    private static final ResourceLocation VOID_CORE = ResourceLocation.parse("voidscape:machine_core");

    @Test
    void sturdyAssemblyChangesOnlyTheLoopCount() {
        var id = ResourceLocation.parse("creatorsword:sequenced_assembly/sturdy");
        RecipeEdit.FieldModify rule = fieldRuleFor(RecipeEditRules.edits(), id);
        assertEquals(Set.of("loops"), rule.fieldEdits().keySet());
        assertEquals(5, rule.fieldEdits().get("loops").getAsInt());
        assertEquals(Set.of(ResourceLocation.parse("creatorsword:incomplete_sturdy_book")),
                ((RecipeEdit.ModifyRecipeFields) rule).requiredItems());
    }

    /** 需求（2026-10-31 用户口径）：保留 Create 自带的加热搅拌，不得再删除它。 */
    @Test
    void heatedBrassMixingIsNoLongerDeleted() {
        assertFalse(deliberatelyDeleted(RecipeEditRules.edits()).contains(HEATED_BRASS),
                "create:mixing/brass_ingot 仍被删除规则命中；新口径要求加热版保留");
    }

    /**
     * 需求：普通加热配方改为「8 铜粒 + 8 锌粒 => 1 黄铜锭」。
     *
     * <p>材料用标签而不是写死物品 ID：{@code c:nuggets/copper} 与 {@code c:nuggets/zinc}
     * 由 Create 6.0.10 随包定义（{@code data/c/tags/item/nuggets/copper.json}、
     * {@code nuggets/zinc.json}），暮色森林与 Steam 'n' Rails 分别往这两个标签里
     * 追加了自己的铜粒 / 锌粒，写死 {@code create:copper_nugget} 会把它们排除掉。</p>
     */
    @Test
    void heatedBrassMixingIsRewrittenToEightPlusEightNuggets() {
        RecipeEdit.FieldModify rule = fieldRuleFor(RecipeEditRules.edits(), HEATED_BRASS);
        JsonObject ingredients = ingredientsOf(rule, HEATED_BRASS);

        assertEquals(16, ingredients.getAsJsonArray("__list").size(),
                "规则「" + rule.label() + "」的材料数应为 16（8 铜粒 + 8 锌粒），实际 "
                        + ingredients.getAsJsonArray("__list").size());
        assertEquals(8, countTag(ingredients.getAsJsonArray("__list"), "c:nuggets/copper"),
                "规则「" + rule.label() + "」中 c:nuggets/copper 必须恰好出现 8 次");
        assertEquals(8, countTag(ingredients.getAsJsonArray("__list"), "c:nuggets/zinc"),
                "规则「" + rule.label() + "」中 c:nuggets/zinc 必须恰好出现 8 次");

        JsonElement countElement = rule.fieldEdits().get("results.0.count");
        assertNotNull(countElement, "规则「" + rule.label() + "」未改写 " + HEATED_BRASS + " 的 results.0.count");
        assertEquals(1, countElement.getAsInt(), "加热版产物数量必须改为 1（原版是 2）");

        // 产物 ID 与 chance 不得被重写：只改数量，上游以后给 results 加字段也不会被抹掉。
        assertFalse(rule.fieldEdits().containsKey("results"),
                "规则「" + rule.label() + "」不应整段重写 results（只改 results.0.count）");
        assertFalse(rule.fieldEdits().containsKey("results.0.id"),
                "规则「" + rule.label() + "」不应改写产物 ID，加热版产物仍应是 create:brass_ingot");

        // 需求说的是「普通加热配方」，热度档必须保持上游原来的 heated，不得改成 superheated。
        assertFalse(rule.fieldEdits().containsKey("heat_requirement"),
                "规则「" + rule.label() + "」不应改写 heat_requirement（加热版必须仍是普通加热）");
    }

    /** 需求：不更改优先度 —— 黄铜两条配方都不得被排序规则移动。 */
    @Test
    void brassPriorityIsNotChanged() {
        for (RecipeEdit edit : RecipeEditRules.edits()) {
            if (edit instanceof RecipeEdit.MoveRecipeBefore move) {
                assertFalse(move.recipeId().equals(HEATED_BRASS), "不得给加热版黄铜加排序规则（需求：不改优先度）");
                assertFalse(move.anchorId().equals(HEATED_BRASS), "不得把加热版黄铜当排序锚点（需求：不改优先度）");
                assertFalse(move.recipeId().equals(SUPERHEATED_BRASS), "超热黄铜配方不应再依赖排序决定命中");
                assertFalse(move.anchorId().equals(SUPERHEATED_BRASS), "超热黄铜配方不应被当作排序锚点");
            }
        }
    }

    @Test
    void upstreamLevititeMixingIsDeletedById() {
        RecipeEdit.DeleteByRecipeId rule = deleteRuleByLabel("浮空混合物原加热配方");
        assertNotNull(rule);
        assertEquals(Set.of(UPSTREAM_LEVITITE), rule.recipeIds());
        assertFalse(rule.defensive());
        List<RecipeEdit> edits = RecipeEditRules.edits();
        assertFalse(deliberatelyDeleted(edits).contains(SUPERHEATED_LEVITITE));
        for (RecipeEdit edit : edits) {
            if (edit instanceof RecipeEdit.FieldModify fields) {
                assertFalse(fields.matchesId(UPSTREAM_LEVITITE));
                assertFalse(fields.matchesId(SUPERHEATED_LEVITITE));
            }
            if (edit instanceof RecipeEdit.MoveRecipeBefore move) {
                assertFalse(move.recipeId().equals(SUPERHEATED_LEVITITE));
                assertFalse(move.anchorId().equals(SUPERHEATED_LEVITITE));
            }
        }
    }

    @Test
    void levititeMixingUsesSuperheatAndProduces500Millibuckets() throws Exception {
        JsonObject recipe = packResource("data/dimblend_craft/recipe/" + SUPERHEATED_LEVITITE.getPath() + ".json");
        assertEquals(Set.of("type", "heat_requirement", "ingredients", "results", "neoforge:conditions"),
                recipe.keySet());
        assertEquals(json("\"create:mixing\""), recipe.get("type"));
        assertEquals(json("\"superheated\""), recipe.get("heat_requirement"));

        JsonArray ingredients = recipe.getAsJsonArray("ingredients");
        assertEquals(18, ingredients.size());
        JsonElement powder = json("""
                {"item": "aeronautics:end_stone_powder"}
                """);
        for (int index = 0; index < 16; index++) {
            assertEquals(powder, ingredients.get(index), "末地石粉末材料条目 " + index);
        }
        assertEquals(json("""
                {"item": "voidscape:voidic_crystal"}
                """), ingredients.get(16));
        assertEquals(json("""
                {"type": "neoforge:tag", "amount": 1000, "tag": "c:water"}
                """), ingredients.get(17));
        assertEquals(json("""
                [{"id": "aeronautics:levitite_blend", "amount": 500}]
                """), recipe.get("results"));
        assertEquals(json("""
                [
                  {"type": "neoforge:mod_loaded", "modid": "create"},
                  {"type": "neoforge:mod_loaded", "modid": "aeronautics"},
                  {"type": "neoforge:mod_loaded", "modid": "voidscape"}
                ]
                """), recipe.get("neoforge:conditions"));
    }

    /** 硬不变量：一条配方不允许既被显式删除、又被别的规则改写或当作排序锚点。 */
    @Test
    void noRuleTouchesARecipeAnotherRuleDeletes() {
        List<RecipeEdit> edits = RecipeEditRules.edits();
        Set<ResourceLocation> deleted = deliberatelyDeleted(edits);
        for (RecipeEdit edit : edits) {
            if (edit instanceof RecipeEdit.ModifyRecipeFields fields) {
                for (ResourceLocation id : fields.recipeIds()) {
                    assertFalse(deleted.contains(id), "规则「" + fields.label() + "」改写的配方 " + id
                            + " 已被另一条规则删除，该改写永远空转");
                }
            }
            if (edit instanceof RecipeEdit.MoveRecipeBefore move) {
                assertFalse(deleted.contains(move.recipeId()), "排序规则「" + move.label() + "」的目标 "
                        + move.recipeId() + " 已被删除，排序永远无法应用");
                assertFalse(deleted.contains(move.anchorId()), "排序规则「" + move.label() + "」的锚点 "
                        + move.anchorId() + " 已被删除，排序永远无法应用");
            }
        }
    }

    /**
     * 2026-12-07 需求 14：动力桥接器不得再出现在 {@link RecipeEditRules#edits()} 的任何无条件删除
     * 规则里。它现在只由 {@link ShearPinRecipeGate} 按 {@code shearPinRecipes} 开关裁剪，
     * 否则「默认关」之外的语义会再次被旧需求覆盖。
     */
    @Test
    void kineticBridgeIsNoLongerUnconditionallyDeleted() {
        ResourceLocation bridgeRecipe =
                ResourceLocation.parse("create_connected:crafting/kinetics/kinetic_bridge");
        ResourceLocation bridgeItem = ResourceLocation.parse("create_connected:kinetic_bridge");
        for (RecipeEdit edit : RecipeEditRules.edits()) {
            if (edit instanceof RecipeEdit.DeleteByResultId delete) {
                assertFalse(delete.resultIds().matches(bridgeItem),
                        "动力桥接器不能按产物无条件删除（规则：" + delete.label() + "）");
            }
            if (edit instanceof RecipeEdit.DeleteByRecipeId delete) {
                assertFalse(delete.recipeIds().contains(bridgeRecipe),
                        "动力桥接器的配方 ID 不能出现在无条件删除集合里");
            }
        }
        // 门控目标里必须能看到它（与 ShearPinRecipeGateTest 互为镜像，防止两边只改一处）。
        assertTrue(ShearPinRecipeGate.TARGETS.stream()
                .anyMatch(target -> target.recipeId().equals(bridgeRecipe)
                        && target.resultId().equals(bridgeItem)));
    }

    @Test
    void twilightCharmOfKeeping3RecipeIsDeletedDefensively() {
        RecipeEdit.DeleteByRecipeId rule = deleteRuleByLabel("暮色保管符咒 III 合成");
        assertNotNull(rule);
        assertEquals(Set.of(ResourceLocation.parse("twilightforest:charm_of_keeping_3")), rule.recipeIds());
        assertTrue(rule.defensive());
    }

    @Test
    void tonicWaterPotionIngredientIsRewrittenToAwkwardPotion() {
        ResourceLocation recipeId = ResourceLocation.parse("kaleidoscope_world_liquor:tonic_water");
        RecipeEdit.FieldModify rule = fieldRuleFor(RecipeEditRules.edits(), recipeId);
        JsonObject upstream = json("""
                {
                  "type": "minecraft:crafting_shapeless",
                  "ingredients": [
                    { "item": "minecraft:potion" },
                    { "item": "minecraft:sugar" },
                    { "item": "minecraft:vine" }
                  ],
                  "result": { "id": "kaleidoscope_world_liquor:tonic_water", "count": 1 }
                }
                """).getAsJsonObject();
        JsonObject edited = applyFieldEdits(upstream, rule.fieldEdits());
        assertResultUnchanged(upstream, edited);
        JsonArray ingredients = edited.getAsJsonArray("ingredients");
        assertEquals(3, ingredients.size());
        assertEquals(json("""
                {
                  "type": "neoforge:components",
                  "items": "minecraft:potion",
                  "components": {
                    "minecraft:potion_contents": {
                      "potion": "minecraft:awkward"
                    }
                  }
                }
                """), ingredients.get(0));
        assertEquals(upstream.getAsJsonArray("ingredients").get(1), ingredients.get(1));
        assertEquals(upstream.getAsJsonArray("ingredients").get(2), ingredients.get(2));
    }

    /** 超热黄铜配方保持原样：随包数据仍声明超级加热与 x2，且不被任何规则改写。 */
    @Test
    void superheatedBrassRecipeIsStandaloneAndStillSuperheated() throws Exception {
        for (RecipeEdit edit : RecipeEditRules.edits()) {
            if (edit instanceof RecipeEdit.ModifyRecipeFields fields) {
                assertFalse(fields.recipeIds().contains(SUPERHEATED_BRASS), "超热黄铜配方不应被字段规则改写");
            }
            if (edit instanceof RecipeEdit.MoveRecipeBefore move) {
                assertFalse(move.recipeId().equals(SUPERHEATED_BRASS), "超热黄铜配方不应再依赖排序决定命中");
            }
        }
        JsonObject json = packResource("data/dimblend_craft/recipe/brass_ingot_from_superheated_mixing.json");
        assertEquals("create:mixing", json.get("type").getAsString());
        assertEquals("superheated", json.get("heat_requirement").getAsString());
        JsonObject result = json.getAsJsonArray("results").get(0).getAsJsonObject();
        assertEquals("create:brass_ingot", result.get("id").getAsString());
        assertEquals(2, result.get("count").getAsInt(), "超热版维持 x2，加热版改口径不改变超热版产量");
    }

    /**
     * 需求 R10（2026-10-31）：恢复列车门 / 列车活板门两条配方。
     *
     * <p>两条配方都以 {@code create:railway_casing} 为原料，原本被「列车机壳参与的配方」
     * 整体删除；规则改为按配方 ID 豁免这两条。重载阶段
     * （{@link RecipeEditRules#ingredientEdits()}）与服务器启动后阶段
     * （{@link RecipeEditRules#lateEdits()}）各有一条同一规则，两处必须带同一份豁免集合，
     * 否则启动后阶段会把重载阶段刚保留的配方再删掉。</p>
     */
    @Test
    void trainDoorRecipesAreTheOnlyCasingDeletionExemptions() {
        for (List<RecipeEdit> edits : List.of(RecipeEditRules.ingredientEdits(), RecipeEditRules.lateEdits())) {
            RecipeEdit.DeleteByIngredientId rule = casingRule(edits);
            assertEquals(Set.of(TRAIN_DOOR, TRAIN_TRAPDOOR, TRAIN_CONTROLS), rule.exemptRecipeIds(),
                    "机壳原料删除规则只豁免列车门、列车活板门与列车驾驶台（规则：" + rule.label() + "）");
        }
    }

    /**
     * 豁免之外，其余以机壳为原料的配方仍必须被删除。
     *
     * <p>2026-10-31 按整合包 {@code TrainTripWorld/mods} 的配方文件逐 jar 枚举：
     * 以 {@code create:railway_casing} 为原料的配方共 9 条 —— Create 6.0.10 七条
     * （controls、track_observer、track_observer_from_other_plates、track_signal、
     * track_station、train_door、train_trapdoor），Steam 'n' Rails 0.2.0-beta.2 两条
     * （portable_fuel_interface、track_coupler）。豁免 train_door / train_trapdoor 后，
     * 下面 7 条必须继续被原料规则命中。规则按真实 {@code Ingredient} 匹配原料，
     * 本单测在纯 JVM 下无法构造配方注册表，因此只断言「这 7 条不在豁免集合内」；
     * 实际删除由 {@code RecipeInputMatcher} 保证，需在游戏内 {@code [配方]} 日志确认。</p>
     */
    @Test
    void otherCasingRecipesAreNotExemptFromDeletion() {
        Set<ResourceLocation> stillDeleted = Set.of(
                ResourceLocation.parse("create:crafting/kinetics/track_observer"),
                ResourceLocation.parse("create:crafting/kinetics/track_observer_from_other_plates"),
                ResourceLocation.parse("create:crafting/kinetics/track_signal"),
                ResourceLocation.parse("create:crafting/kinetics/track_station"),
                ResourceLocation.parse("railways:crafting/portable_fuel_interface"),
                ResourceLocation.parse("railways:crafting/track_coupler"));
        assertEquals(6, stillDeleted.size(), "枚举的未豁免机壳配方应为 6 条");
        RecipeEdit.DeleteByIngredientId rule = casingRule(RecipeEditRules.ingredientEdits());
        for (ResourceLocation id : stillDeleted) {
            assertFalse(rule.isExempt(id), "配方 " + id + " 被误加进豁免集合，机壳原料删除对它失效");
        }
    }

    // —— 2026-11-03 批次 M1 / T-01：五条运行时配方规则 ——

    /** DoD 1：暮色拆解台的 3 条特殊拆解配方按配方 id 删除。 */
    @Test
    void twilightUncraftingSpecialRecipesAreDeletedById() {
        RecipeEdit.DeleteByRecipeId rule = deleteRuleByLabel("暮色拆解台特殊配方");
        assertNotNull(rule, "缺少规则「暮色拆解台特殊配方」");
        assertEquals(TWILIGHT_UNCRAFTING_SPECIAL, rule.recipeIds(),
                "规则「" + rule.label() + "」应删除 3 条特殊拆解配方，实际 " + rule.recipeIds());
        assertFalse(rule.defensive(), "三条配方今天都随暮色森林 4.8.3345 提供，不属于防御性规则");
    }

    /**
     * DoD 2：森罗生面团按产物删除。
     *
     * <p>8 条 {@code minecraft:flour_from_*_wheat} 都是 {@code minecraft:crafting_shapeless}，
     * 走 {@link RecipeEdit.DeleteByResultId} 的默认合成台通道即可，不需要额外指定配方类型。</p>
     */
    @Test
    void rawDoughRecipesAreDeletedByResult() {
        RecipeEdit.DeleteByResultId rule = resultDeleteRuleByLabel("森罗生面团");
        assertNotNull(rule, "缺少规则「森罗生面团」");
        assertEquals(Set.of(RAW_DOUGH), rule.resultIds().exactIds(),
                "规则「" + rule.label() + "」只删 kaleidoscope_cookery:raw_dough"
                        + "（create:dough 是「面团」，不在需求内），实际 " + rule.resultIds().exactIds());
        assertTrue(rule.resultIds().idPrefixes().isEmpty(), "产物删除必须按精确 ID，不能用前缀");
        assertTrue(rule.recipeTypeIds().isEmpty(),
                "8 条 flour_from_* 都是 crafting_shapeless，默认合成台通道已覆盖，不应额外指定配方类型");
        assertFalse(rule.defensive(), "8 条配方今天都存在，不属于防御性规则");
    }

    /**
     * DoD 3：材料里精确写成 {@code kaleidoscope_nether:hoglin_hide} 的替换为
     * {@code cold_sweat:hoglin_hide}。
     *
     * <p>5 条配方（皮革转换、石磨、三口锅）今天都直接写物品 ID，不属于防御性规则；
     * 替换是内容级变换，与配方类型无关，这里用无序合成与森罗锅两种真实写法各验一次。</p>
     */
    @Test
    void hoglinHideIsReplacedWithColdSweatHide() {
        RecipeEdit.ReplaceIngredient rule =
                ingredientRuleFrom(RecipeEdit.IngredientTarget.item(HOGLIN_HIDE_SPICY.toString()));
        assertNotNull(rule, "缺少 kaleidoscope_nether:hoglin_hide 的材料替换规则");
        assertEquals("森罗疣猪兽皮改冷汗疣猪兽皮", rule.label(), "规则名必须与 DoD 一致");
        assertEquals(RecipeEdit.IngredientTarget.item(HOGLIN_HIDE_COLD.toString()), rule.to(),
                "材料必须替换成 cold_sweat:hoglin_hide");
        assertFalse(rule.defensive(), "5 条配方今天都用它当材料，不属于防御性规则");

        // 真实写法 1：hoglin_hide_to_leather（minecraft:crafting_shapeless，材料只写物品 ID）。
        JsonElement shapeless = rule.transform(json("""
                {"type":"minecraft:crafting_shapeless",
                 "ingredients":[{"item":"kaleidoscope_nether:hoglin_hide"}],
                 "result":{"id":"minecraft:leather","count":3}}
                """));
        assertEquals("cold_sweat:hoglin_hide", firstIngredientItem(shapeless),
                "无序合成 hoglin_hide_to_leather 的材料未替换");
        assertEquals(3, shapeless.getAsJsonObject().getAsJsonObject("result").get("count").getAsInt(),
                "产物与数量必须原样");

        // 真实写法 2：森罗锅 pot（自定义类型，材料列表里混着水桶）。
        JsonElement pot = rule.transform(json("""
                {"type":"kaleidoscope_cookery:pot",
                 "ingredients":[{"item":"minecraft:water_bucket"},{"item":"kaleidoscope_nether:hoglin_hide"}],
                 "result":{"id":"kaleidoscope_cookery:oil","count":4},"time":200}
                """));
        assertEquals("cold_sweat:hoglin_hide",
                pot.getAsJsonObject().getAsJsonArray("ingredients").get(1).getAsJsonObject()
                        .get("item").getAsString(),
                "森罗锅配方（自定义类型）的材料未替换：替换必须与配方类型无关");
        assertEquals("minecraft:water_bucket",
                pot.getAsJsonObject().getAsJsonArray("ingredients").get(0).getAsJsonObject()
                        .get("item").getAsString(),
                "同一配方里的其它材料不得被改写");
        assertSame(pot, rule.transform(pot), "材料替换必须幂等：第二次应用不得再产生变化");
    }

    /**
     * 用户 2026-11-04：删除「疣猪兽皮 => 皮革」的两个配方。
     *
     * <p>全包扫描（所有 mod jar 的 recipe JSON）确认「材料含 hoglin_hide 且产物含 leather」
     * 的配方正好两条，与用户说的「两个」一致：合成台无序合成的
     * {@code hoglin_hide_to_leather}（1 皮 → 3 皮革）与石磨的
     * {@code millstone/hoglin_hide}（1 皮 → 5 皮革）。恶魂皮那条不在此列——那是恶魂皮。</p>
     */
    @Test
    void hoglinHideToLeatherRecipesAreDeletedById() {
        RecipeEdit.DeleteByRecipeId rule = deleteRuleByLabel("疣猪兽皮制皮革");
        assertNotNull(rule, "缺少规则「疣猪兽皮制皮革」");
        assertEquals(Set.of(ResourceLocation.parse("kaleidoscope_nether:hoglin_hide_to_leather"),
                ResourceLocation.parse("kaleidoscope_nether:millstone/hoglin_hide")), rule.recipeIds(),
                "必须正好删掉这两个把疣猪兽皮变成皮革的配方，实际 " + rule.recipeIds());
        assertFalse(rule.defensive(), "两条配方随森罗下界 1.1.2 提供且实测存在，不属于防御性规则");
        for (ResourceLocation id : rule.recipeIds()) {
            assertFalse(id.getPath().contains("ghast"),
                    "恶魂皮配方不得被误删：" + id);
        }
    }

    /**
     * 用户 2026-11-04：所有森罗生面团参与的配方改为 create 面团。
     *
     * <p>生产侧 8 条已在 3.18.2 删掉，所以生面团此后不可获得；还引用它的配方只有蒸笼一条，
     * 而它的四个材料**和**产物里的方块实体数据都写死了生面团。这条测试钉住两件事：
     * 材料改了、蒸笼里预装的东西也改了（正是 {@code ReplaceIngredient} 不覆盖的那部分），
     * 同时不能误改方块实体**类型** id 或显示模型 id。</p>
     */
    @Test
    void rawDoughIsUnifiedIntoCreateDoughIncludingSteamerContents() {
        RecipeEdit.ReplaceItemIdDeep rule = deepIdRule("森罗生面团换 create 面团");
        assertNotNull(rule, "缺少规则「森罗生面团换 create 面团」");
        assertEquals(RAW_DOUGH, rule.from());
        assertEquals(ResourceLocation.parse("create:dough"), rule.to(),
                "森罗生面团必须整体换成 create 面团");
        assertFalse(rule.defensive(), "蒸笼配方今天存在，不属于防御性规则");

        // 真实写法：kaleidoscope_cookery:raw_dough_steamer（crafting_shapeless，
        // 4 个生面团 + 蒸笼；产物把 4 个生面团预装进 block_entity_data）。
        JsonElement steamer = rule.transform(json("""
                {"type":"minecraft:crafting_shapeless",
                 "ingredients":[{"item":"kaleidoscope_cookery:steamer"},
                   {"item":"kaleidoscope_cookery:raw_dough"},{"item":"kaleidoscope_cookery:raw_dough"},
                   {"item":"kaleidoscope_cookery:raw_dough"},{"item":"kaleidoscope_cookery:raw_dough"}],
                 "result":{"id":"kaleidoscope_cookery:steamer","count":1,
                   "components":{"minecraft:block_entity_data":{
                     "id":"kaleidoscope_cookery:steamer",
                     "Items":[{"id":"kaleidoscope_cookery:raw_dough","Slot":0,"Count":1},
                              {"id":"kaleidoscope_cookery:raw_dough","Slot":1,"Count":1}]}}}}
                """));
        JsonObject out = steamer.getAsJsonObject();
        JsonArray ingredients = out.getAsJsonArray("ingredients");
        for (int i = 1; i <= 4; i++) {
            assertEquals("create:dough", ingredients.get(i).getAsJsonObject().get("item").getAsString(),
                    "第 " + i + " 个材料必须换成 create 面团");
        }
        assertEquals("kaleidoscope_cookery:steamer",
                ingredients.get(0).getAsJsonObject().get("item").getAsString(),
                "蒸笼本体不是生面团，不得被改写");

        JsonObject beData = out.getAsJsonObject("result").getAsJsonObject("components")
                .getAsJsonObject("minecraft:block_entity_data");
        JsonArray items = beData.getAsJsonArray("Items");
        for (int i = 0; i < items.size(); i++) {
            assertEquals("create:dough", items.get(i).getAsJsonObject().get("id").getAsString(),
                    "蒸笼预装的第 " + i + " 格必须换成 create 面团，否则玩家会拿到装着"
                            + "已不可获得物品的蒸笼");
        }
        assertEquals("kaleidoscope_cookery:steamer", beData.get("id").getAsString(),
                "方块实体类型 id 不得被改写（那是 BE 类型，不是物品）");

        assertSame(steamer, rule.transform(steamer), "深度替换必须幂等：第二次应用不得再产生变化");
    }

    /**
     * DoD 4：末影袋只改 {@code key.P} 字段，禁止全局替换 {@code #c:ender_pearls}。
     *
     * <p>配方取自 EnderStorage-1.21.1-2.13.0.191 的
     * {@code data/enderstorage/recipe/ender_pouch.json}：类型 {@code enderstorage:create_recipe}，
     * pattern {@code BLB/LPL/BWB}，{@code key.P} 是 {@code {"tag":"c:ender_pearls"}}。</p>
     */
    @Test
    void enderPouchPearlSlotIsRewrittenToVoidCore() {
        RecipeEdit.ModifyRecipeFields rule = fieldRuleById(ENDER_POUCH);
        assertNotNull(rule, "缺少对 enderstorage:ender_pouch 的字段改写规则");
        assertEquals("末影袋珍珠改虚空核心", rule.label(), "规则名必须与 DoD 一致");
        assertEquals(Set.of(ENDER_POUCH), rule.recipeIds(),
                "规则只能命中 enderstorage:ender_pouch 一条配方，实际 " + rule.recipeIds());
        assertEquals(1, rule.fieldEdits().size(),
                "只允许改 key.P 一个字段，实际改写字段 " + rule.fieldEdits().keySet());
        JsonElement pearlSlot = rule.fieldEdits().get("key.P");
        assertNotNull(pearlSlot, "缺少 key.P 字段改写");
        assertTrue(pearlSlot.isJsonObject(), "key.P 必须写成材料对象");
        assertEquals(VOID_CORE.toString(), pearlSlot.getAsJsonObject().get("item").getAsString(),
                "key.P 必须改成 voidscape:machine_core");
        assertFalse(pearlSlot.getAsJsonObject().has("tag"), "key.P 只能写 item，不得同时保留 tag");
    }

    /**
     * DoD 5：经验泵只改槽位 2 与 8，禁止全局替换 {@code minecraft:ender_eye}。
     *
     * <p>配方取自 sophisticatedbackpacks-1.21.1-3.25.44.1736 的
     * {@code data/sophisticatedbackpacks/recipe/xp_pump_upgrade.json}：
     * {@code minecraft:crafting_shaped}，pattern {@code RER/CPC/RER}，
     * {@code key.E = minecraft:ender_eye}，按行优先落在槽位 2 与 8。</p>
     */
    @Test
    void xpPumpEnderEyeSlotsAreRewrittenToVoidCore() {
        RecipeEdit.ModifyShapedGrid rule = gridRuleByResult(XP_PUMP_UPGRADE);
        assertNotNull(rule, "缺少产物为 sophisticatedbackpacks:xp_pump_upgrade 的网格改写规则");
        assertEquals("经验泵末影之眼改虚空核心", rule.label(), "规则名必须与 DoD 一致");
        assertEquals(Set.of(XP_PUMP_UPGRADE), rule.resultTargets(),
                "规则只能命中经验泵升级这一条配方，实际 " + rule.resultTargets());
        assertEquals(Set.of(2, 8), rule.slotEdits().keySet(),
                "RER/CPC/RER 中 E 位于行优先槽位 2 与 8，实际 " + rule.slotEdits().keySet());
        for (int slot : List.of(2, 8)) {
            assertEquals(RecipeIngredient.item(VOID_CORE.toString()), rule.slotEdits().get(slot),
                    "槽位 " + slot + " 必须改成 voidscape:machine_core");
        }
        assertNull(rule.newResultCount(), "只换材料，不得改产物数量");
    }

    /**
     * DoD 6 的后半句：末影珍珠与末影之眼不得走全局材料替换。
     *
     * <p>全局 {@code ReplaceIngredient} 会重写全包所有命中配方（末影珍珠是常见材料），
     * 这里对三个规则阶段一起扫描，防止以后有人把「只改指定配方」偷懒换成全局替换。</p>
     */
    @Test
    void noGlobalReplacementTargetsEnderPearlsOrEnderEyes() {
        List<RecipeEdit.IngredientTarget> forbidden = List.of(
                RecipeEdit.IngredientTarget.item(ENDER_EYE.toString()),
                RecipeEdit.IngredientTarget.tag(ENDER_PEARLS.toString()));
        for (List<RecipeEdit> edits : List.of(RecipeEditRules.edits(),
                RecipeEditRules.ingredientEdits(), RecipeEditRules.lateEdits())) {
            for (RecipeEdit edit : edits) {
                if (edit instanceof RecipeEdit.ReplaceIngredient replace) {
                    assertFalse(forbidden.contains(replace.from()),
                            "规则「" + replace.label() + "」用全局材料替换命中 " + replace.from().describe()
                                    + "：必须改为只改 enderstorage:ender_pouch 的 key.P 或经验泵的槽位 2/8");
                }
            }
        }
    }

    // —— 2026-11-11 过载离合器加重深银锭 → 2026-12-20 批次 1220（R1-E-1）恢复原配方 ——

    private static final ResourceLocation CC_OVERSTRESS_CLUTCH_RECIPE =
            ResourceLocation.parse("create_connected:crafting/kinetics/overstress_clutch");
    private static final ResourceLocation CC_OVERSTRESS_CLUTCH =
            ResourceLocation.parse("create_connected:overstress_clutch");
    private static final ResourceLocation OLD_BUNDLED_CLUTCH_RECIPE =
            ResourceLocation.parse("dimblend_craft:overstress_clutch_from_deepsilver");

    /**
     * 批次 1220（R1-E-1）：恢复过应力离合器原本的上游配方（4 材料无序合成）。
     *
     * <p>2026-11-11 的规则曾按配方 ID 无条件删除
     * {@code create_connected:crafting/kinetics/overstress_clutch} 并改由随包 6 材料配方
     * {@code dimblend_craft:overstress_clutch_from_deepsilver} 供货。现在两条旧痕迹都必须消失：
     * 规则表里不再有删除上游配方的 {@code DeleteByRecipeId}、也没有任何字段/网格改写碰它
     * （否则被门控放行后仍会被改坏）；随包 6 材料配方资源文件已移除。</p>
     *
     * <p>「能否合成依然受 tune 限制」的语义由 {@link ShearPinRecipeGate} 承载：门控对象就是上游
     * 配方 id，开关关闭（默认）时移除、开启时放行（见 {@link ShearPinRecipeGateTest}）。</p>
     */
    @Test
    void upstreamOverstressClutchRecipeIsRestoredAndNotDeletedByRules() throws Exception {
        assertFalse(deliberatelyDeleted(RecipeEditRules.edits()).contains(CC_OVERSTRESS_CLUTCH_RECIPE),
                "上游 create_connected:crafting/kinetics/overstress_clutch 不得再被无条件删除："
                        + "原配方已恢复，能否合成改由 ShearPinRecipeGate 按 tune 开关门控");
        assertNull(deleteRuleByLabel("过载离合器原配方（改由随包配方加重深银锭）"),
                "2026-11-11 的「过载离合器原配方（改由随包配方加重深银锭）」删除规则必须已移除");
        for (RecipeEdit edit : RecipeEditRules.edits()) {
            if (edit instanceof RecipeEdit.FieldModify fields) {
                assertFalse(fields.matchesId(CC_OVERSTRESS_CLUTCH_RECIPE),
                        "规则「" + fields.label() + "」不得改写已恢复的上游过载离合器配方");
            }
            if (edit instanceof RecipeEdit.ModifyShapedGrid grid) {
                assertFalse(grid.resultTargets().contains(CC_OVERSTRESS_CLUTCH)
                                || grid.resultTargets().contains(CC_OVERSTRESS_CLUTCH_RECIPE),
                        "规则「" + grid.label() + "」不得改写已恢复的上游过载离合器配方");
            }
        }
        // 随包 6 材料配方文件已随协调者移除：类路径上不应再能读到它。
        assertNull(RecipeEditRulesTest.class.getClassLoader().getResource(
                        "data/dimblend_craft/recipe/overstress_clutch_from_deepsilver.json"),
                "随包 6 材料配方 overstress_clutch_from_deepsilver.json 必须已移除，避免与上游原配方并存");
        // 旧随包配方 id 不应再出现在任何规则里（删除规则、字段改写等）。
        for (RecipeEdit edit : RecipeEditRules.edits()) {
            if (edit instanceof RecipeEdit.DeleteByRecipeId delete) {
                assertFalse(delete.recipeIds().contains(OLD_BUNDLED_CLUTCH_RECIPE),
                        "规则「" + delete.label() + "」还在引用已移除的随包配方 " + OLD_BUNDLED_CLUTCH_RECIPE);
            }
        }
    }

    // —— 2026-12-20 批次 1220（R1-E-2 / R1-E-3）：傀儡钢板条箱断源 / 弹簧铁棒 ——

    private static final ResourceLocation GOLEM_STEEL_CRATE_RECIPE =
            ResourceLocation.parse("eternal_starlight:golem_steel_crate");
    private static final ResourceLocation SPRING_RECIPE = ResourceLocation.parse("simulated:spring");
    private static final ResourceLocation IRON_ROD = ResourceLocation.parse("createaddition:iron_rod");

    /**
     * 批次 1220（R1-E-2）：取消傀儡钢板条箱（{@code eternal_starlight:golem_steel_crate}）的合成配方。
     *
     * <p>全整合包（含嵌套 JAR）产出该物品的配方只有 eternalstarlight-0.9.0 的
     * {@code data/eternal_starlight/recipe/golem_steel_crate.json}（crafting_shaped，
     * pattern SGS/SCS/SGS），配方 id 即 {@code eternal_starlight:golem_steel_crate}。
     * 需求只说「取消合成配方」，无 tune 说明 → 无条件硬删，不标防御性（mod 随包提供，未命中应 WARN）。</p>
     */
    @Test
    void golemSteelCrateCraftingRecipeIsDeletedById() {
        RecipeEdit.DeleteByRecipeId rule = deleteRuleByLabel("傀儡钢板条箱合成配方");
        assertNotNull(rule, "规则表中缺少「傀儡钢板条箱合成配方」删除规则");
        assertEquals(Set.of(GOLEM_STEEL_CRATE_RECIPE), rule.recipeIds(),
                "只按配方 ID 删 eternal_starlight:golem_steel_crate，实际 " + rule.recipeIds());
        assertFalse(rule.defensive(), "永恒星光 0.9.0 随包提供该配方，非防御性规则（未命中必须 WARN）");
        assertTrue(deliberatelyDeleted(RecipeEditRules.edits()).contains(GOLEM_STEEL_CRATE_RECIPE),
                "删除规则必须挂在重载阶段规则集 edits() 里");
        // 同一条配方不得再被字段/网格规则改写（删除 + 改写并存时改写规则永远空转）。
        for (RecipeEdit edit : RecipeEditRules.edits()) {
            if (edit instanceof RecipeEdit.FieldModify fields) {
                assertFalse(fields.matchesId(GOLEM_STEEL_CRATE_RECIPE),
                        "规则「" + fields.label() + "」还在改写被删除的傀儡钢板条箱配方");
            }
            if (edit instanceof RecipeEdit.ModifyShapedGrid grid) {
                assertFalse(grid.resultTargets().contains(GOLEM_STEEL_CRATE_RECIPE),
                        "规则「" + grid.label() + "」还在改写被删除的傀儡钢板条箱配方");
            }
        }
    }

    /** simulated 1.3.0 嵌套 JAR 里 {@code data/simulated/recipe/spring.json} 的原始形状（字段与值逐字核对）。 */
    private static final String SPRING_JSON = """
            {
              "type": "minecraft:crafting_shaped",
              "category": "misc",
              "pattern": ["S", "N", "S"],
              "key": {
                "S": {"item": "create:iron_sheet"},
                "N": {"item": "minecraft:iron_nugget"}
              },
              "result": {"count": 2, "id": "simulated:spring"}
            }
            """;

    /**
     * 批次 1220（R1-E-3）：弹簧（{@code simulated:spring}）制作配方里的铁粒改铁棒。
     *
     * <p>只改 {@code key.N}：{@code minecraft:iron_nugget} → {@code createaddition:iron_rod}（铁棒），
     * 并声明 {@code requiredItems} 注册表守卫（createaddition 是可选 mod）；pattern {@code S/N/S}、
     * {@code key.S = create:iron_sheet} 与产物数量 2 全部原样。用生产 {@code RecipeJsonEditor.writePath}
     * 把规则写进真实形状的 fixture，验证字段改写真的落在 N 位而不是别的符号上。</p>
     */
    @Test
    void springRecipeReplacesIronNuggetWithIronRod() {
        RecipeEdit.ModifyRecipeFields rule = fieldRuleById(SPRING_RECIPE);
        assertNotNull(rule, "规则表中缺少 simulated:spring 的字段改写");
        assertEquals("弹簧制作铁粒改铁棒", rule.label(), "规则名必须与需求一致");
        assertEquals(Set.of(SPRING_RECIPE), rule.recipeIds(), "规则只能命中 simulated:spring 这一条配方");
        assertEquals(Set.of("key.N"), rule.fieldEdits().keySet(),
                "只改铁粒位 key.N，实际 " + rule.fieldEdits().keySet());
        assertSingleItem(rule, "key.N", IRON_ROD);
        assertEquals(Set.of(IRON_ROD), rule.requiredItems(),
                "createaddition:iron_rod 是可选 mod 物品，必须声明为前置（缺 mod 时只跳过本规则）");

        JsonObject before = json(SPRING_JSON).getAsJsonObject();
        JsonObject after = applyFieldEdits(before, rule.fieldEdits());
        assertEquals(before.getAsJsonArray("pattern"), after.getAsJsonArray("pattern"),
                "pattern 必须保持 [\"S\", \"N\", \"S\"]");
        assertEquals(List.of("S", "N", "S"),
                List.of(after.getAsJsonArray("pattern").get(0).getAsString(),
                        after.getAsJsonArray("pattern").get(1).getAsString(),
                        after.getAsJsonArray("pattern").get(2).getAsString()));
        assertEquals(List.of("create:iron_sheet", "createaddition:iron_rod", "create:iron_sheet"),
                expandGrid(after), "S 仍是 create:iron_sheet，中间的 N 改成 createaddition:iron_rod");
        assertEquals(before.getAsJsonObject("key").get("S"), after.getAsJsonObject("key").get("S"),
                "key.S 未被改写");
        assertEquals("create:iron_sheet", after.getAsJsonObject("key").getAsJsonObject("S").get("item").getAsString());
        assertResultUnchanged(before, after);
        assertEquals(2, after.getAsJsonObject("result").get("count").getAsInt(), "产物数量保持 2");
        assertEquals("simulated:spring", after.getAsJsonObject("result").get("id").getAsString());

        // 注册表守卫：createaddition:iron_rod 缺席时执行器只跳过本规则，不写 JSON。
        List<RecipeEdit> edits = RecipeEditRules.edits();
        assertEquals(rule, RecipeEditApplicator.matchingFieldModify(SPRING_RECIPE, edits, id -> true),
                "铁棒在场时必须返回弹簧规则");
        assertNull(RecipeEditApplicator.matchingFieldModify(SPRING_RECIPE, edits,
                        id -> !id.equals(IRON_ROD)),
                "缺 createaddition:iron_rod 时必须跳过弹簧规则、保留上游原配方");
        assertNull(RecipeEditApplicator.matchingFieldModify(SPRING_RECIPE, edits, id -> false),
                "物品注册表全空时同样只跳过，不得抛异常");
    }

    // —— 2026-11-11 EnderStorage 标准合成 ——
    //
    // fixture 逐字取自整合包 EnderStorage-1.21.1-2.13.0.191.jar 的
    // data/enderstorage/recipe/*.json（只做缩进整理，字段与值未改动）。
    // 真实配方由 codechicken.enderstorage.recipe.CreateRecipe extends ShapedRecipe 承载，
    // serializer 的 Codec 是 ShapedRecipePattern.MAP_CODEC，所以「材料」在 JSON 里是
    // key 符号表，pattern 只是布局。单测通过反射调用生产 RecipeJsonEditor.writePath 把规则
    // 字段编辑写入 fixture 后按 pattern 展开，断言槽位；Codec 往返本身仍只能实机验证。

    private static final ResourceLocation ENDER_TANK = ResourceLocation.parse("enderstorage:ender_tank");
    private static final ResourceLocation ENDER_CHEST = ResourceLocation.parse("enderstorage:ender_chest");
    private static final ResourceLocation ENDER_TANK_RECOLOUR =
            ResourceLocation.parse("enderstorage:recolour_ender_tank");
    private static final ResourceLocation ENDER_CHEST_RECOLOUR =
            ResourceLocation.parse("enderstorage:recolour_ender_chest");

    private static final String ENDER_TANK_JSON = """
            {
              "type": "enderstorage:create_recipe",
              "key": {
                "B": { "item": "minecraft:blaze_rod" },
                "C": { "item": "minecraft:cauldron" },
                "O": { "tag": "c:obsidians" },
                "P": { "tag": "c:ender_pearls" },
                "W": { "tag": "c:wools" }
              },
              "pattern": [ "BWB", "OCO", "BPB" ],
              "result": { "count": 1, "id": "enderstorage:ender_tank" }
            }
            """;

    private static final String ENDER_CHEST_JSON = """
            {
              "type": "enderstorage:create_recipe",
              "key": {
                "B": { "item": "minecraft:blaze_rod" },
                "C": { "tag": "c:chests/wooden" },
                "O": { "tag": "c:obsidians" },
                "P": { "tag": "c:ender_pearls" },
                "W": { "tag": "c:wools" }
              },
              "pattern": [ "BWB", "OCO", "BPB" ],
              "result": { "count": 1, "id": "enderstorage:ender_chest" }
            }
            """;

    private static final String ENDER_TANK_RECOLOUR_JSON = """
            {
              "type": "enderstorage:recolour_recipe",
              "result": { "count": 1, "id": "enderstorage:ender_tank" }
            }
            """;

    private static final String ENDER_CHEST_RECOLOUR_JSON = """
            {
              "type": "enderstorage:recolour_recipe",
              "result": { "count": 1, "id": "enderstorage:ender_chest" }
            }
            """;

    /**
     * 2026-11-11：末影水缸只把末影珍珠位（key.P）换成虚空核心，四角烈焰棒保留。
     *
     * <p>pattern {@code BWB/OCO/BPB} 中 P 只在第三行中间出现一次；B 在四个角。
     * 断言按 3×3 行优先展开后的每个槽位，确认改的是珍珠位而不是四角。</p>
     */
    @Test
    void enderTankPearlSlotIsRewrittenToVoidCoreKeepingBlazeRodCorners() {
        RecipeEdit.ModifyRecipeFields rule = fieldRuleById(ENDER_TANK);
        assertNotNull(rule, "缺少对 enderstorage:ender_tank 的字段改写规则");
        assertEquals(Set.of(ENDER_TANK), rule.recipeIds(), "规则必须只命中 enderstorage:ender_tank");

        JsonObject fixture = json(ENDER_TANK_JSON).getAsJsonObject();
        assertEquals(List.of(
                "minecraft:blaze_rod", "#c:wools", "minecraft:blaze_rod",
                "#c:obsidians", "minecraft:cauldron", "#c:obsidians",
                "minecraft:blaze_rod", "#c:ender_pearls", "minecraft:blaze_rod"),
                expandGrid(fixture), "fixture 与 EnderStorage 2.13.0.191 的 ender_tank.json 不一致");

        JsonObject edited = applyFieldEdits(fixture, rule.fieldEdits());
        assertEquals(List.of(
                "minecraft:blaze_rod", "#c:wools", "minecraft:blaze_rod",
                "#c:obsidians", "minecraft:cauldron", "#c:obsidians",
                "minecraft:blaze_rod", "voidscape:machine_core", "minecraft:blaze_rod"),
                expandGrid(edited),
                "水缸只应把第三行中间（槽位 8）的末影珍珠换成虚空核心，四角烈焰棒与 C/O/W 原样");
        assertEquals("enderstorage:create_recipe", edited.get("type").getAsString(),
                "改材料不得改变自定义配方类型（CreateRecipe 的羊毛染色 assemble 依赖它）");
        assertSameKeySymbols(fixture, edited);
        assertResultUnchanged(fixture, edited);
        assertOtherKeysUnchanged(fixture, edited, "B", "C", "O", "W");
    }

    /**
     * 2026-11-14 修订：末影箱恢复原始配方中的四角烈焰棒（key.B 不变），
     * 并将末影珍珠位（key.P）换成虚空核心。
     *
     * <p>pattern {@code BWB/OCO/BPB} 中 B 位于 4 个角（槽位 1/3/7/9），
     * P 位于第三行中间（槽位 8）。C 仍是 {@code c:chests/wooden} 标签。</p>
     */
    @Test
    void enderChestPearlSlotIsRewrittenToVoidCoreKeepingBlazeRodCorners() {
        RecipeEdit.ModifyRecipeFields rule = fieldRuleById(ENDER_CHEST);
        assertNotNull(rule, "缺少对 enderstorage:ender_chest 的字段改写规则");
        assertEquals("末影箱珍珠改虚空核心", rule.label(), "规则名必须与需求一致");
        assertEquals(Set.of(ENDER_CHEST), rule.recipeIds(), "规则必须只命中 enderstorage:ender_chest");

        JsonObject fixture = json(ENDER_CHEST_JSON).getAsJsonObject();
        assertEquals(List.of(
                "minecraft:blaze_rod", "#c:wools", "minecraft:blaze_rod",
                "#c:obsidians", "#c:chests/wooden", "#c:obsidians",
                "minecraft:blaze_rod", "#c:ender_pearls", "minecraft:blaze_rod"),
                expandGrid(fixture), "fixture 与 EnderStorage 2.13.0.191 的 ender_chest.json 不一致");

        JsonObject edited = applyFieldEdits(fixture, rule.fieldEdits());
        assertEquals(List.of(
                "minecraft:blaze_rod", "#c:wools", "minecraft:blaze_rod",
                "#c:obsidians", "#c:chests/wooden", "#c:obsidians",
                "minecraft:blaze_rod", "voidscape:machine_core", "minecraft:blaze_rod"),
                expandGrid(edited),
                "末影箱只应把第三行中间（槽位 8）的末影珍珠换成虚空核心；四角烈焰棒与 C/W/O 不得变化");
        assertEquals("enderstorage:create_recipe", edited.get("type").getAsString(),
                "改材料不得改变自定义配方类型（CreateRecipe 的羊毛染色 assemble 依赖它）");
        assertSameKeySymbols(fixture, edited);
        assertResultUnchanged(fixture, edited);
        assertOtherKeysUnchanged(fixture, edited, "B", "C", "O", "W");
    }

    /**
     * 染色配方必须原样保留：{@code enderstorage:recolour_ender_tank} /
     * {@code ..._ender_chest} 与标准合成<b>共享同一个输出物品</b>，任何按产物匹配的
     * 删除或网格规则都会误伤它们；两条新规则必须严格按配方 ID 命中。
     *
     * <p>染色配方的 JSON 只有 type + result，没有 key/pattern。规则按精确配方 ID 命中，
     * 根本不会走到路径写入；即使以后误命中，{@code RecipeJsonEditor.writePath} 也会失败
     * 并让执行器保留原配方。</p>
     */
    @Test
    void enderStorageRecolourRecipesAreNeverTargeted() {
        RecipeEdit.ModifyRecipeFields tank = fieldRuleById(ENDER_TANK);
        RecipeEdit.ModifyRecipeFields chest = fieldRuleById(ENDER_CHEST);
        assertNotNull(tank);
        assertNotNull(chest);

        JsonObject recolourTank = json(ENDER_TANK_RECOLOUR_JSON).getAsJsonObject();
        JsonObject recolourChest = json(ENDER_CHEST_RECOLOUR_JSON).getAsJsonObject();
        assertEquals("enderstorage:recolour_recipe", recolourTank.get("type").getAsString());
        assertEquals("enderstorage:ender_tank", recolourTank.getAsJsonObject("result").get("id").getAsString());
        assertEquals("enderstorage:recolour_recipe", recolourChest.get("type").getAsString());
        assertEquals("enderstorage:ender_chest", recolourChest.getAsJsonObject("result").get("id").getAsString());

        for (ResourceLocation recolour : List.of(ENDER_TANK_RECOLOUR, ENDER_CHEST_RECOLOUR)) {
            assertFalse(tank.matchesId(recolour), "水缸规则不得命中染色配方 " + recolour);
            assertFalse(chest.matchesId(recolour), "末影箱规则不得命中染色配方 " + recolour);
        }

        // 三个规则阶段一起扫描：不得有任何按输出物品 / 配方 ID 命中末影水缸、末影箱
        // （或其染色配方）的删除、网格、产物替换或排序规则。
        Set<ResourceLocation> enderOutputs = Set.of(ENDER_TANK, ENDER_CHEST);
        Set<ResourceLocation> recolours = Set.of(ENDER_TANK_RECOLOUR, ENDER_CHEST_RECOLOUR);
        for (List<RecipeEdit> edits : List.of(RecipeEditRules.edits(),
                RecipeEditRules.ingredientEdits(), RecipeEditRules.lateEdits())) {
            for (RecipeEdit edit : edits) {
                if (edit instanceof RecipeEdit.DeleteByRecipeId delete) {
                    for (ResourceLocation id : delete.recipeIds()) {
                        assertFalse(recolours.contains(id), "规则「" + delete.label() + "」删除了染色配方 " + id);
                    }
                }
                if (edit instanceof RecipeEdit.DeleteByResultId delete) {
                    for (ResourceLocation output : enderOutputs) {
                        assertFalse(delete.resultIds().matches(output), "规则「" + delete.label()
                                + "」按产物 " + output + " 删除，会连带删掉共享该产物的染色配方");
                    }
                }
                if (edit instanceof RecipeEdit.ModifyShapedGrid grid) {
                    for (ResourceLocation output : enderOutputs) {
                        assertFalse(grid.resultTargets().contains(output), "规则「" + grid.label()
                                + "」按产物 " + output + " 做网格改写，会连带改写染色配方（且丢失 CreateRecipe 子类）");
                    }
                }
                if (edit instanceof RecipeEdit.ReplaceResultId replace) {
                    assertFalse(enderOutputs.contains(replace.from()) || enderOutputs.contains(replace.to()),
                            "规则「" + replace.label() + "」改写了末影水缸/末影箱的产物 ID，会影响标准合成与染色配方");
                }
                if (edit instanceof RecipeEdit.ReplaceItemIdDeep deep) {
                    assertFalse(enderOutputs.contains(deep.from()) || enderOutputs.contains(deep.to()),
                            "规则「" + deep.label() + "」深度替换了末影水缸/末影箱的物品 ID");
                }
                if (edit instanceof RecipeEdit.MoveRecipeBefore move) {
                    assertFalse(recolours.contains(move.recipeId()) || recolours.contains(move.anchorId()),
                            "规则「" + move.label() + "」把染色配方当排序目标或锚点");
                }
            }
        }
    }

    /**
     * 2026-11-13：哨戒动力臂的无序合成配方在保留原两项材料的基础上，追加 电子管 x1 + 深渊之心 x1；
     * 反向拆解配方 {@code sentrymechanicalarm:mechanical_arm_from_sentry} 不受影响。
     */
    @Test
    void sentryMechanicalArmAddsElectronTubeAndHeartOfTheDeep() {
        ResourceLocation recipeId = ResourceLocation.parse("sentrymechanicalarm:sentry_mechanical_arm");
        ResourceLocation recycleId = ResourceLocation.parse("sentrymechanicalarm:mechanical_arm_from_sentry");
        RecipeEdit.ModifyRecipeFields rule = fieldRuleById(recipeId);
        assertNotNull(rule, "缺少对 sentrymechanicalarm:sentry_mechanical_arm 的字段改写规则");
        assertEquals(Set.of(recipeId), rule.recipeIds(), "规则必须只命中 sentrymechanicalarm:sentry_mechanical_arm");
        assertNull(fieldRuleById(recycleId), "反向拆解配方不得受本次改写影响");

        JsonObject fixture = json("""
                {
                  "type": "minecraft:crafting_shapeless",
                  "category": "misc",
                  "ingredients": [
                    { "item": "create:mechanical_arm" },
                    { "item": "create:precision_mechanism" }
                  ],
                  "result": {
                    "count": 1,
                    "id": "sentrymechanicalarm:sentry_mechanical_arm"
                  }
                }
                """).getAsJsonObject();

        JsonObject edited = applyFieldEdits(fixture, rule.fieldEdits());
        assertEquals("minecraft:crafting_shapeless", edited.get("type").getAsString(),
                "无序配方类型必须保持不变");
        assertResultUnchanged(fixture, edited);

        List<String> ingredients = new ArrayList<>();
        for (JsonElement element : edited.getAsJsonArray("ingredients")) {
            ingredients.add(describeIngredient(element));
        }
        assertEquals(List.of(
                "create:mechanical_arm",
                "create:precision_mechanism",
                "create:electron_tube",
                "deeperdarker:heart_of_the_deep"),
                ingredients,
                "哨戒动力臂无序合成必须包含 动力臂/精密构件/电子管/深渊之心 各 1 个");
    }

    /**
     * 2026-11-18：红石阀门无序合成的材料 {@code #c:dusts/redstone} + {@code create:fluid_pipe}
     * 改为 {@code create:electron_tube} + {@code create:fluid_pipe}；三通阀不受影响。
     */
    @Test
    void redstoneValveUsesElectronTubeInsteadOfRedstoneDust() {
        ResourceLocation recipeId = ResourceLocation.parse("fluid:redstone_valve");
        ResourceLocation tripleValveId = ResourceLocation.parse("fluid:redstone_triple_valve");
        RecipeEdit.ModifyRecipeFields rule = fieldRuleById(recipeId);
        assertNotNull(rule, "缺少对 fluid:redstone_valve 的字段改写规则");
        assertEquals(Set.of(recipeId), rule.recipeIds(), "规则必须只命中 fluid:redstone_valve");
        assertNull(fieldRuleById(tripleValveId), "三通阀配方不得受本次改写影响");

        JsonObject fixture = json("""
                {
                  "type": "minecraft:crafting_shapeless",
                  "category": "misc",
                  "ingredients": [
                    { "tag": "c:dusts/redstone" },
                    { "item": "create:fluid_pipe" }
                  ],
                  "result": {
                    "count": 1,
                    "id": "fluid:redstone_valve"
                  }
                }
                """).getAsJsonObject();

        JsonObject edited = applyFieldEdits(fixture, rule.fieldEdits());
        assertEquals("minecraft:crafting_shapeless", edited.get("type").getAsString(),
                "无序配方类型必须保持不变");
        assertEquals("misc", edited.get("category").getAsString(), "category 不在本次需求内");
        assertResultUnchanged(fixture, edited);

        List<String> ingredients = new ArrayList<>();
        for (JsonElement element : edited.getAsJsonArray("ingredients")) {
            ingredients.add(describeIngredient(element));
        }
        assertEquals(List.of("create:electron_tube", "create:fluid_pipe"), ingredients,
                "红石阀门必须是 电子管 + 流体管道");
    }

    /**
     * 2026-11-14：补删 Create Recycle Everything 的蓝冰 / 浮冰 1->9 粉碎拆解配方；
     * 2026-11-18 随包 1->3 配方已移除，这条防御性删除规则继续保留。
     */
    @Test
    void recycleEverythingIceCrushingRecipesAreDefensivelyDeleted() {
        RecipeEdit.DeleteByRecipeId rule = deleteRuleByLabel("蓝冰与浮冰原拆解粉碎配方");
        assertNotNull(rule, "缺少规则「蓝冰与浮冰原拆解粉碎配方」");
        assertEquals(Set.of(
                ResourceLocation.parse("create_recycle_everything:crushing/vanilla/scrap_blue_ice"),
                ResourceLocation.parse("create_recycle_everything:crushing/vanilla/scrap_packed_ice"),
                ResourceLocation.parse("create:crushing/misc/scrap_blue_ice"),
                ResourceLocation.parse("create:crushing/misc/scrap_packed_ice")),
                rule.recipeIds());
        assertTrue(rule.defensive(), "create_recycle_everything 为玩家端可选附属，必须标防御性");
    }

    // —— 2026-11-25 批次：动力合成器 / 电动马达 / 铂机壳 / 幽匿酒桶 / 硬核夜视仪 ——

    private static final ResourceLocation MECHANICAL_CRAFTER =
            ResourceLocation.parse("create:mechanical_crafter");
    private static final ResourceLocation ELECTRIC_MOTOR =
            ResourceLocation.parse("createaddition:mechanical_crafting/electric_motor");
    private static final ResourceLocation PLATINUM_CASING_APPLICATION =
            ResourceLocation.parse("createpropulsion:item_application/platinum_casing");
    private static final ResourceLocation PLATINUM_CASING_DEPLOYING =
            ResourceLocation.parse("createpropulsion:deploying/platinum_casing");
    private static final ResourceLocation PLATINUM_NUGGET =
            ResourceLocation.parse("createpropulsion:platinum_nugget");
    private static final ResourceLocation SCULK_BREW =
            ResourceLocation.parse("kaleidoscope_sculk:barrel/sculk_brew");
    private static final ResourceLocation DIM_WINE_HOP =
            ResourceLocation.parse("kaleidoscope_dim_wine:hop");
    private static final ResourceLocation CREATE_GOGGLES = ResourceLocation.parse("create:goggles");

    /** 硬核夜视仪的 8 种颜色（同一个 hardcore_nvg jar 的 8 条 *_recipe 配方）。 */
    private static final Set<ResourceLocation> HARDCORE_NVG_OUTPUTS = Set.of(
            ResourceLocation.parse("hardcore_nvg:nvg"),
            ResourceLocation.parse("hardcore_nvg:blue_nvg"),
            ResourceLocation.parse("hardcore_nvg:orange_nvg"),
            ResourceLocation.parse("hardcore_nvg:pink_nvg"),
            ResourceLocation.parse("hardcore_nvg:purple_nvg"),
            ResourceLocation.parse("hardcore_nvg:red_nvg"),
            ResourceLocation.parse("hardcore_nvg:white_nvg"),
            ResourceLocation.parse("hardcore_nvg:yellow_nvg"));

    /** 需求：动力合成器一次产出 3 个 -> 1 个（材料不动）。 */
    @Test
    void mechanicalCrafterDropsToSingleOutput() {
        RecipeEdit.ModifyShapedGrid rule = gridRuleByResult(MECHANICAL_CRAFTER);
        assertNotNull(rule, "缺少产物为 create:mechanical_crafter 的网格规则");
        assertEquals("动力合成器", rule.label(), "规则名必须与需求一致");
        assertEquals(Set.of(MECHANICAL_CRAFTER), rule.resultTargets(),
                "规则只能命中动力合成器一条配方，实际 " + rule.resultTargets());
        assertTrue(rule.slotEdits().isEmpty(),
                "只改产量，不得改材料：" + rule.slotEdits().keySet());
        assertEquals(Integer.valueOf(1), rule.newResultCount(), "上游 B/C/R 竖排配方产出 3 个，必须降到 1 个");
    }

    /**
     * 需求：铂机壳的第二个材料铂锭 -> 铂粒，{@code item_application} 与 {@code deploying} 两条都改。
     *
     * <p>{@code ManualApplicationRecipe#asDeploying} 只在 JEI 展示时把 item_application
     * 转成 deploying 配方（{@code CreateJEI.java:265} 是唯一调用点），运行期部署器只认
     * 真正的 {@code create:deploying} 配方 —— 删掉那条会让机械臂再也做不出铂机壳。</p>
     */
    @Test
    void platinumCasingUsesNuggetInBothApplicationPaths() {
        RecipeEdit.ModifyRecipeFields rule = fieldRuleById(PLATINUM_CASING_APPLICATION);
        assertNotNull(rule, "缺少对 createpropulsion:item_application/platinum_casing 的字段改写规则");
        assertEquals("铂机壳铂锭改铂粒", rule.label(), "规则名必须与需求一致");
        assertEquals(Set.of(PLATINUM_CASING_APPLICATION, PLATINUM_CASING_DEPLOYING), rule.recipeIds(),
                "两条涂覆路径必须由同一条规则一起改，实际 " + rule.recipeIds());
        assertEquals(1, rule.fieldEdits().size(), "只允许改第二个材料一个字段，实际 " + rule.fieldEdits().keySet());

        JsonElement second = rule.fieldEdits().get("ingredients.1");
        assertNotNull(second, "缺少 ingredients.1 字段改写（第二条材料是铂锭）");
        assertTrue(second.isJsonObject(), "材料必须写成材料对象");
        assertEquals(PLATINUM_NUGGET.toString(), second.getAsJsonObject().get("item").getAsString(),
                "第二个材料必须改成 createpropulsion:platinum_nugget");
        assertFalse(second.getAsJsonObject().has("tag"), "材料只能写 item，不得同时保留 tag");
    }

    /**
     * 需求：电动马达的安山合金 -> 琥珀金锭。
     *
     * <p>该配方是 {@code create:mechanical_crafting}，图案 {@code "  A  "/" BSB "/"BSRSB"/" BCB "}
     * 共 4 行 5 列：网格编辑器会因超出 3×3 直接拒绝，而且重建出来的是普通 {@code ShapedRecipe}，
     * 会丢掉 MechanicalCraftingRecipe 类型（机械动力合成台只匹配它）。因此只能改 {@code key.A}。</p>
     */
    @Test
    void electricMotorReplacesAndesiteAlloyWithElectrumIngot() {
        RecipeEdit.ModifyRecipeFields rule = fieldRuleById(ELECTRIC_MOTOR);
        assertNotNull(rule, "缺少对 createaddition:mechanical_crafting/electric_motor 的字段改写规则");
        assertEquals(Set.of(ELECTRIC_MOTOR), rule.recipeIds(), "规则只能命中电动马达一条配方");
        JsonElement slotA = rule.fieldEdits().get("key.A");
        assertNotNull(slotA, "缺少 key.A 字段改写（安山合金位）");
        assertEquals("createaddition:electrum_ingot", slotA.getAsJsonObject().get("item").getAsString(),
                "key.A 必须改成琥珀金锭");
        assertEquals(1, rule.fieldEdits().size(),
                "只改 key.A：图案与其他材料（黄铜板/电容/铁杆/铜线轴）保持原样，实际 "
                        + rule.fieldEdits().keySet());
        for (RecipeEdit edit : RecipeEditRules.edits()) {
            if (edit instanceof RecipeEdit.ModifyShapedGrid grid) {
                assertFalse(grid.resultTargets().contains(ResourceLocation.parse("createaddition:electric_motor")),
                        "电动马达不得用网格规则改写（图案 4×5 超范围且会丢失 mechanical_crafting 类型）");
            }
        }
    }

    /** 需求：幽匿酒桶配方在保留幽匿块的基础上追加啤酒花（1 格材料 = 16 个）。 */
    @Test
    void sculkBrewKeepsSculkAndAddsHop() {
        RecipeEdit.ModifyRecipeFields rule = fieldRuleById(SCULK_BREW);
        assertNotNull(rule, "缺少对 kaleidoscope_sculk:barrel/sculk_brew 的字段改写规则");
        assertEquals(Set.of(SCULK_BREW), rule.recipeIds(), "规则只能命中幽匿酒桶一条配方");
        JsonElement ingredients = rule.fieldEdits().get("ingredients");
        assertNotNull(ingredients, "酒桶材料列表必须整段重写（字段编辑没有数组追加语义）");
        assertTrue(ingredients.isJsonArray(), "ingredients 必须是 JSON 数组");
        JsonArray list = ingredients.getAsJsonArray();
        assertEquals(2, list.size(), "原 1 条材料 + 啤酒花 = 2，实际 " + list);
        assertEquals("minecraft:sculk", list.get(0).getAsJsonObject().get("item").getAsString(),
                "第一条必须仍是幽匿块");
        assertEquals(DIM_WINE_HOP.toString(), list.get(1).getAsJsonObject().get("item").getAsString(),
                "第二条必须是啤酒花 kaleidoscope_dim_wine:hop");
    }

    /**
     * 需求：硬核夜视仪 8 色合成的第 2 格（第 1 行中间）皮革改工程师护目镜。
     *
     * <p>8 条 <em>_repair</em> 修复配方产出的物品与这 8 条完全相同，但它们是
     * {@code minecraft:crafting_shapeless}；执行器只在 {@code ShapedRecipe} 上应用网格规则，
     * 所以按产物匹配不会波及修复配方 —— 这正是本规则敢用产物匹配的前提。</p>
     */
    @Test
    void hardcoreNvgSlotTwoBecomesGoggles() {
        RecipeEdit.ModifyShapedGrid rule = gridRuleByResult(ResourceLocation.parse("hardcore_nvg:nvg"));
        assertNotNull(rule, "缺少产物为 hardcore_nvg:nvg 的网格规则");
        assertEquals("硬核夜视仪护目镜", rule.label(), "规则名必须与需求一致");
        assertEquals(HARDCORE_NVG_OUTPUTS, rule.resultTargets(),
                "8 种颜色必须用同一条规则覆盖，实际 " + rule.resultTargets());
        assertEquals(Set.of(2), rule.slotEdits().keySet(),
                "aba/cdc/b b 中第一行的 b（皮革）落在槽位 2，实际 " + rule.slotEdits().keySet());
        assertEquals(RecipeIngredient.item(CREATE_GOGGLES.toString()), rule.slotEdits().get(2),
                "槽位 2 必须改成 create:goggles");
        assertNull(rule.newResultCount(), "只换材料，不得改产物数量");
    }

    @Test
    void transmissionChainUsesIronNuggetsInAllEightOuterSlots() {
        ResourceLocation chain = ResourceLocation.parse("createtransmission:transmission_chain");
        RecipeEdit.ModifyShapedGrid rule = gridRuleByResult(chain);
        assertNotNull(rule, "缺少链条有序合成的网格规则");
        assertEquals(Set.of(chain), rule.resultTargets());
        Set<Integer> outerSlots = Set.of(1, 2, 3, 4, 6, 7, 8, 9);
        assertEquals(outerSlots, rule.slotEdits().keySet(), "只编辑外圈八格，保留第 5 格的传动杆");
        for (int slot : outerSlots) {
            assertEquals(RecipeIngredient.item("minecraft:iron_nugget"), rule.slotEdits().get(slot),
                    "槽位 " + slot + " 必须使用铁粒");
        }
        assertNull(rule.newResultCount(), "沿用原配方的链条产量");
        ResourceLocation deployer = ResourceLocation.parse("createtransmission:transmission_chain_deployer");
        RecipeEdit.DeleteByRecipeId deleteRule = deleteRuleByLabel("链条锁链机械手配方");
        assertNotNull(deleteRule, "缺少删除链条锁链机械手配方的规则");
        assertEquals(Set.of(deployer), deleteRule.recipeIds(), "只删原锁链机械手配方");
        assertFalse(deleteRule.defensive(), "该配方随 createtransmission 提供，非防御性规则");
        assertFalse(deleteRule.recipeIds().contains(chain), "不得误删链条有序合成配方");
    }

    // —— 2026-12-03 批次（需求 2 / 4 / 5 / 6 / 10） ——

    private static final ResourceLocation CABLE = ResourceLocation.parse("createpropulsion:crafting/cable");
    private static final ResourceLocation CABLE_ITEM = ResourceLocation.parse("createpropulsion:cable");
    private static final ResourceLocation CABLE_RELAY = ResourceLocation.parse("createpropulsion:crafting/cable_relay");
    private static final ResourceLocation CABLE_RELAY_ITEM = ResourceLocation.parse("createpropulsion:cable_relay");
    private static final ResourceLocation CORAL_MIXING = ResourceLocation.parse("createpropulsion:mixing/coral");
    private static final ResourceLocation CORAL_FLUID = ResourceLocation.parse("createpropulsion:coral");
    private static final ResourceLocation CORAL_GENERATOR =
            ResourceLocation.parse("createpropulsion:crafting/coral_generator");
    private static final ResourceLocation MODULAR_ACCUMULATOR =
            ResourceLocation.parse("createaddition:modular_accumulator");
    private static final ResourceLocation PLATINUM_CASING =
            ResourceLocation.parse("createpropulsion:platinum_casing");
    private static final ResourceLocation THRUSTER = ResourceLocation.parse("createpropulsion:crafting/thruster");
    private static final ResourceLocation THRUSTER_TANK =
            ResourceLocation.parse("createpropulsion:platinum_fluid_tank");
    private static final ResourceLocation SPIDER_EYE_1 =
            ResourceLocation.parse("kaleidoscope_chinesefood:pickle_jar/fermented_spider_eye");
    private static final ResourceLocation SPIDER_EYE_2 =
            ResourceLocation.parse("kaleidoscope_chinesefood:pickle_jar/fermented_spider_eye1");
    private static final ResourceLocation SPIDER_EYE_3 =
            ResourceLocation.parse("kaleidoscope_chinesefood:pickle_jar/fermented_spider_eye2");
    private static final ResourceLocation SPIDER_EYE_16 =
            ResourceLocation.parse("kaleidoscope_chinesefood:pickle_jar/fermented_spider_eye3");
    private static final Set<ResourceLocation> PICKLE_TIME_ONLY = Set.of(
            ResourceLocation.parse("kaleidoscope_chinesefood:pickle_jar/century_egg"),
            ResourceLocation.parse("kaleidoscope_chinesefood:pickle_jar/chinese_sauerkraut"),
            ResourceLocation.parse("kaleidoscope_chinesefood:pickle_jar/salted_egg"));
    private static final ResourceLocation LAVA_FROM_COBBLE =
            ResourceLocation.parse("create:mixing/lava_from_cobble");

    /** 上游 createpropulsion-1.1.4 的 coral_generator 配方原文（jar 内逐字：PSP/TWT/PSP）。 */
    private static final String CORAL_GENERATOR_JSON = """
            {
              "type": "minecraft:crafting_shaped",
              "pattern": ["PSP", "TWT", "PSP"],
              "key": {
                "P": {"item": "createpropulsion:platinum_sheet"},
                "S": {"item": "simulated:docking_connector"},
                "T": {"item": "create:sturdy_sheet"},
                "W": {"item": "create:stockpile_switch"}
              },
              "result": {"id": "createpropulsion:coral_generator", "count": 1}
            }
            """;

    /** 上游 thruster 配方原文：result 不写 count（隐式 1）。 */
    private static final String THRUSTER_JSON = """
            {
              "type": "minecraft:crafting_shaped",
              "pattern": ["IFI", "PBP", "ICI"],
              "key": {
                "I": {"item": "create:iron_sheet"},
                "F": {"item": "create:fluid_pipe"},
                "P": {"item": "create:mechanical_pump"},
                "B": {"item": "create:brass_casing"},
                "C": {"item": "create:copper_sheet"}
              },
              "result": {"id": "createpropulsion:thruster"}
            }
            """;

    /** 上游 create:mixing/lava_from_cobble 原文（R1 §8.1 逐字）。 */
    private static final String LAVA_MIXING_JSON = """
            {
              "type": "create:mixing",
              "heat_requirement": "superheated",
              "ingredients": [{"tag": "c:cobblestones"}],
              "results": [{"amount": 50, "id": "minecraft:lava"}]
            }
            """;

    /**
     * 2026-12-28 批次 1228：线缆与线缆中继器两条配方按配方 ID 删除（需求「删除线缆、删除线缆继电器」）。
     *
     * <p>2026-12-03 的 3.25.1「线缆改琥珀金粒并增产」同步撤销：同一条配方不能既被删除又被字段规则改写
     * （执行器命中删除规则即 continue，字段规则永远空转）；这里同时钉死没有残留任何改写/排序规则，
     * 也不会连带删除推进器或燃料电池这些别的配方。</p>
     */
    @Test
    void cableAndCableRelayRecipesAreDeletedByIdWithoutConflictingRules() {
        RecipeEdit.DeleteByRecipeId rule = deleteRuleByLabel("线缆与线缆中继器合成配方");
        assertNotNull(rule, "规则表中缺少「线缆与线缆中继器合成配方」删除规则");
        assertEquals(Set.of(CABLE, CABLE_RELAY), rule.recipeIds(),
                "同一批删除 cable 与 cable_relay 两条配方，实际 " + rule.recipeIds());
        assertFalse(rule.defensive(), "两条配方由 createpropulsion 1.1.4 随包提供，非防御性规则");

        Set<ResourceLocation> deleted = deliberatelyDeleted(RecipeEditRules.edits());
        assertTrue(deleted.containsAll(Set.of(CABLE, CABLE_RELAY)), "两条配方必须挂在重载阶段删除规则集里");
        assertFalse(deleted.contains(THRUSTER), "推进器是另一条配方（只改 key.B），不得连带删除");
        assertFalse(deleted.contains(CORAL_GENERATOR), "燃料电池配方只改材料，不得删除");

        assertNull(fieldRuleById(CABLE), "3.25.1 线缆字段改写必须撤销，不得与删除规则并存");
        assertNull(fieldRuleById(CABLE_RELAY));
        assertNoModifyOrOrderRuleTouches(CABLE, CABLE_ITEM);
        assertNoModifyOrOrderRuleTouches(CABLE_RELAY, CABLE_RELAY_ITEM);
    }

    /**
     * 2026-12-28 批次 1228：珂拉尔流体唯一产线 {@code createpropulsion:mixing/coral} 按配方 ID 删除
     * （需求「删除珂拉尔流体配方」）；不得残留改写/排序规则，也不得误删燃料电池配方。
     */
    @Test
    void coralFluidMixingRecipeIsDeletedById() {
        RecipeEdit.DeleteByRecipeId rule = deleteRuleByLabel("珂拉尔流体混合配方");
        assertNotNull(rule, "规则表中缺少「珂拉尔流体混合配方」删除规则");
        assertEquals(Set.of(CORAL_MIXING), rule.recipeIds(),
                "只删 createpropulsion:mixing/coral，实际 " + rule.recipeIds());
        assertFalse(rule.defensive(), "该配方由 createpropulsion 1.1.4 随包提供，非防御性规则");

        Set<ResourceLocation> deleted = deliberatelyDeleted(RecipeEditRules.edits());
        assertTrue(deleted.contains(CORAL_MIXING), "珂拉尔流体混合配方必须挂在重载阶段删除规则集里");
        assertFalse(deleted.contains(CORAL_GENERATOR), "燃料电池只是改材料，不得随珂拉尔流体一起删除");
        assertNoModifyOrOrderRuleTouches(CORAL_MIXING, CORAL_FLUID);
    }

    /**
     * 2026-12-28 批次 1228：燃料电池（上游方块 id 仍为 {@code createpropulsion:coral_generator}）配方改材料——
     * {@code key.W} 存量转信器 -> 蓄电池（{@code createaddition:modular_accumulator}），
     * {@code key.S} 对接连接器 -> 铂机壳（{@code createpropulsion:platinum_casing}）。
     * 图案 PSP/TWT/PSP、P 铂板、T 坚固板与产物 count 1 原样保留。
     *
     * <p>蓄电池来自可选 mod createaddition，规则必须声明 {@code requiredItems}：缺它时执行器只跳过
     * 本条规则、保留上游原配方，不把不存在的物品 ID 写进 JSON 导致整条配方解码失败。</p>
     */
    @Test
    void fuelCellRecipeReplacesStockpileSwitchAndDockingConnector() {
        RecipeEdit.ModifyRecipeFields rule = fieldRuleById(CORAL_GENERATOR);
        assertNotNull(rule, "缺少对 createpropulsion:crafting/coral_generator 的字段改写规则");
        assertEquals("燃料电池配方换蓄电池与铂机壳", rule.label(), "规则名必须与需求一致");
        assertEquals(Set.of(CORAL_GENERATOR), rule.recipeIds(), "规则只能命中燃料电池一条配方");
        assertEquals(Set.of("key.W", "key.S"), rule.fieldEdits().keySet(),
                "只替换存量转信器位与对接连接器位，实际 " + rule.fieldEdits().keySet());
        assertEquals(Set.of(MODULAR_ACCUMULATOR, PLATINUM_CASING), rule.requiredItems(),
                "蓄电池与铂机壳都必须声明为前置（缺 createaddition 时才能只跳过本规则）");
        assertSingleItem(rule, "key.W", MODULAR_ACCUMULATOR);
        assertSingleItem(rule, "key.S", PLATINUM_CASING);

        JsonObject before = json(CORAL_GENERATOR_JSON).getAsJsonObject();
        assertEquals(Set.of("P", "S", "T", "W"), before.getAsJsonObject("key").keySet(),
                "fixture 必须与 createpropulsion-1.1.4 的配方符号表一致");
        JsonObject after = applyFieldEdits(before, rule.fieldEdits());
        assertEquals(List.of(
                "createpropulsion:platinum_sheet", PLATINUM_CASING.toString(), "createpropulsion:platinum_sheet",
                "create:sturdy_sheet", MODULAR_ACCUMULATOR.toString(), "create:sturdy_sheet",
                "createpropulsion:platinum_sheet", PLATINUM_CASING.toString(), "createpropulsion:platinum_sheet"),
                expandGrid(after), "图案 PSP/TWT/PSP：四个铂板位与两个坚固板位不动，中间列换成铂机壳 / 蓄电池");
        assertResultUnchanged(before, after);
        assertEquals(before.getAsJsonArray("pattern"), after.getAsJsonArray("pattern"),
                "图案本身不动，只换符号对应的材料");
        assertSameKeySymbols(before, after);
        assertOtherKeysUnchanged(before, after, "P", "T");
        assertEquals(json("{\"item\": \"createaddition:modular_accumulator\"}"),
                after.getAsJsonObject("key").getAsJsonObject("W"),
                "key.W 必须整格替换为蓄电池单物品，不得残留存量转信器");
        assertEquals(json("{\"item\": \"createpropulsion:platinum_casing\"}"),
                after.getAsJsonObject("key").getAsJsonObject("S"),
                "key.S 必须整格替换为铂机壳单物品，不得残留对接连接器");
    }

    /**
     * 硬约束：缺 {@code createaddition:modular_accumulator} 或 {@code createpropulsion:platinum_casing} 时，
     * 执行器 {@code matchingFieldModify} 只跳过燃料电池规则（返回 null），不写 JSON、不抛异常。
     */
    @Test
    void fuelCellRuleIsSkippedWhenAnyRequiredItemIsMissing() {
        List<RecipeEdit> edits = RecipeEditRules.edits();
        RecipeEdit.ModifyRecipeFields rule = null;
        for (RecipeEdit edit : edits) {
            if (edit instanceof RecipeEdit.ModifyRecipeFields fields && fields.matchesId(CORAL_GENERATOR)) {
                rule = fields;
            }
        }
        assertNotNull(rule, "缺少对 createpropulsion:crafting/coral_generator 的字段改写规则");
        assertSame(rule, RecipeEditApplicator.matchingFieldModify(CORAL_GENERATOR, edits, id -> true),
                "蓄电池与铂机壳都在时必须返回燃料电池规则");
        for (ResourceLocation absent : List.of(MODULAR_ACCUMULATOR, PLATINUM_CASING)) {
            assertNull(RecipeEditApplicator.matchingFieldModify(CORAL_GENERATOR, edits,
                    id -> !id.equals(absent)), "缺 " + absent + " 时必须跳过该规则、保留上游原配方");
        }
        assertNull(RecipeEditApplicator.matchingFieldModify(CORAL_GENERATOR, edits, id -> false),
                "两样全缺时同样只跳过，不得抛异常");
    }

    /** 断言被删除的配方没有任何残留的字段 / 网格 / 排序规则（否则规则永远空转，且矛盾）。 */
    private static void assertNoModifyOrOrderRuleTouches(ResourceLocation recipeId, ResourceLocation resultId) {
        for (RecipeEdit edit : RecipeEditRules.edits()) {
            if (edit instanceof RecipeEdit.FieldModify fields) {
                assertFalse(fields.matchesId(recipeId),
                        "规则「" + fields.label() + "」还在改写被删除的配方 " + recipeId + "，该改写永远空转");
            }
            if (edit instanceof RecipeEdit.ModifyShapedGrid grid) {
                assertFalse(grid.resultTargets().contains(resultId),
                        "网格规则还在改写被删除的产物 " + resultId + "（" + recipeId + "），该规则永远空转");
            }
            if (edit instanceof RecipeEdit.MoveRecipeBefore move) {
                assertFalse(move.recipeId().equals(recipeId), "被删除的配方 " + recipeId + " 不能当排序目标");
                assertFalse(move.anchorId().equals(recipeId), "被删除的配方 " + recipeId + " 不能当排序锚点");
            }
        }
    }

    /** 需求 4：推进器只把黄铜机壳位换成铂流体储罐，产物与其余材料不动。 */
    @Test
    void thrusterUsesPlatinumFluidTank() {
        RecipeEdit.ModifyRecipeFields rule = fieldRuleById(THRUSTER);
        assertNotNull(rule, "缺少对 createpropulsion:crafting/thruster 的字段改写规则");
        assertEquals("推进器黄铜机壳改铂流体储罐", rule.label(), "规则名必须与需求一致");
        assertEquals(Set.of(THRUSTER), rule.recipeIds(), "规则只能命中推进器一条配方");
        assertEquals(Set.of("key.B"), rule.fieldEdits().keySet(),
                "只改黄铜机壳位（create:brass_casing 全包 38 条配方在用，禁止全局替换），实际 "
                        + rule.fieldEdits().keySet());

        JsonObject before = json(THRUSTER_JSON).getAsJsonObject();
        JsonObject edited = applyFieldEdits(before, rule.fieldEdits());
        assertEquals(THRUSTER_TANK.toString(),
                edited.getAsJsonObject("key").getAsJsonObject("B").get("item").getAsString(),
                "key.B 必须改成铂流体储罐");
        assertResultUnchanged(before, edited);
        assertOtherKeysUnchanged(before, edited, "I", "F", "P", "C");
        assertEquals(before.get("pattern"), edited.get("pattern"), "图案 IFI/PBP/ICI 不变");
    }

    /** 需求 5：4 槽 × 4 蜘蛛眼的 16 连配方整条删除，且不得再被任何字段规则改写。 */
    @Test
    void pickleJarDropsTheSixteenSpiderEyeRecipe() {
        RecipeEdit.DeleteByRecipeId rule = deleteRuleByLabel("腌菜罐蜘蛛眼16连配方");
        assertNotNull(rule, "缺少删除 16 连蜘蛛眼配方的规则");
        assertEquals(Set.of(SPIDER_EYE_16), rule.recipeIds(), "只删 fermented_spider_eye3，实际 " + rule.recipeIds());
        assertFalse(rule.defensive(), "国味 1.1.10 随包提供，非防御性规则");
        for (RecipeEdit edit : RecipeEditRules.edits()) {
            if (edit instanceof RecipeEdit.FieldModify fields) {
                assertFalse(fields.matchesId(SPIDER_EYE_16),
                        "规则「" + fields.label() + "」还在改写被删除的 16 连配方，该改写永远空转");
            }
            if (edit instanceof RecipeEdit.MoveRecipeBefore move) {
                assertFalse(move.recipeId().equals(SPIDER_EYE_16), "被删除的配方不能当排序目标");
                assertFalse(move.anchorId().equals(SPIDER_EYE_16), "被删除的配方不能当排序锚点");
            }
        }
        for (ResourceLocation kept : List.of(SPIDER_EYE_1, SPIDER_EYE_2, SPIDER_EYE_3)) {
            assertFalse(deliberatelyDeleted(RecipeEditRules.edits()).contains(kept),
                    kept + " 必须保留（只删 4 槽 16 连那条）");
        }
    }

    /** 需求 5 + 6：三条蜘蛛眼配方各加一格盐，并在同一条规则里把发酵时间改成 600 秒。 */
    @Test
    void spiderEyeRecipesAddSaltAndFermentTenMinutes() {
        assertPickleSaltRule(SPIDER_EYE_1, 1);
        assertPickleSaltRule(SPIDER_EYE_2, 2);
        assertPickleSaltRule(SPIDER_EYE_3, 3);

        for (ResourceLocation recipeId : PICKLE_TIME_ONLY) {
            RecipeEdit.ModifyRecipeFields rule = fieldRuleById(recipeId);
            assertNotNull(rule, "缺少对 " + recipeId + " 的发酵时间改写");
            assertEquals(Set.of("fermentTime"), rule.fieldEdits().keySet(),
                    "只有时间目标不得改材料，实际 " + rule.fieldEdits().keySet());
            assertEquals(12000, rule.fieldEdits().get("fermentTime").getAsInt(), "600 秒 = 12000 tick");
        }
        RecipeEdit.ModifyRecipeFields timeRule = fieldRuleById(PICKLE_TIME_ONLY.iterator().next());
        assertEquals(PICKLE_TIME_ONLY, timeRule.recipeIds(),
                "世纪蛋 / 酸菜 / 咸蛋必须由同一条规则一起改，实际 " + timeRule.recipeIds());
    }

    /** 加盐规则写进真实配方 JSON 后，产物与数量原样保留，材料数组长度 = 眼数 + 1。 */
    @Test
    void spiderEyeFixturesKeepTheirResultsWhileSaltIsAppended() {
        assertSpiderFixture(SPIDER_EYE_1, 1);
        assertSpiderFixture(SPIDER_EYE_2, 2);
        assertSpiderFixture(SPIDER_EYE_3, 3);
    }

    /** 需求 10：圆石搅拌岩浆 50 -> 100 mB；热度、材料标签与 CDG 发酵桶都不动。 */
    @Test
    void cobbleMixingYieldsOneHundredMillibucketsOfLava() {
        RecipeEdit.ModifyRecipeFields rule = fieldRuleById(LAVA_FROM_COBBLE);
        assertNotNull(rule, "缺少对 create:mixing/lava_from_cobble 的字段改写规则");
        assertEquals("圆石搅拌岩浆产量", rule.label(), "规则名必须与需求一致");
        assertEquals(Set.of(LAVA_FROM_COBBLE), rule.recipeIds(), "规则只能命中这一条搅拌配方");
        assertEquals(Set.of("results.0.amount"), rule.fieldEdits().keySet(),
                "只改第一份流体产量，实际 " + rule.fieldEdits().keySet());

        JsonObject before = json(LAVA_MIXING_JSON).getAsJsonObject();
        JsonObject edited = applyFieldEdits(before, rule.fieldEdits());
        JsonObject lava = edited.getAsJsonArray("results").get(0).getAsJsonObject();
        assertEquals(100, lava.get("amount").getAsInt(), "岩浆产量 50 -> 100 mB");
        assertEquals("minecraft:lava", lava.get("id").getAsString(), "产物仍是岩浆");
        assertEquals("superheated", edited.get("heat_requirement").getAsString(), "必须是超级加热档");
        assertEquals(before.get("ingredients"), edited.get("ingredients"),
                "材料仍是 #c:cobblestones（7 个成员），不得写死 minecraft:cobblestone");

        for (RecipeEdit edit : RecipeEditRules.edits()) {
            if (edit instanceof RecipeEdit.FieldModify fields) {
                assertFalse(fields.matchesId(ResourceLocation.parse("createdieselgenerators:bulk_fermenting/lava")),
                        "CDG 发酵桶是另一台机器（加热 / 900 tick），不在需求 10 内");
            }
        }
    }

    /**
     * 硬不变量：同一条配方最多被一条精确字段规则命中。
     *
     * <p>执行器 {@code matchingFieldModify} 返回第一条命中的规则并直接 continue；
     * 两条规则列同一配方时，第二条永远空转，而且如果它还有别的目标，连「未命中」WARN
     * 都不会出 —— 属于静默漏改。盐与发酵时间合并在一条规则里就是靠这条约束。</p>
     */
    @Test
    void atMostOneFieldRuleMatchesEachRecipe() {
        Set<ResourceLocation> seen = new LinkedHashSet<>();
        for (RecipeEdit edit : RecipeEditRules.edits()) {
            if (edit instanceof RecipeEdit.ModifyRecipeFields fields) {
                for (ResourceLocation id : fields.recipeIds()) {
                    assertTrue(seen.add(id), "配方 " + id + " 被两条字段规则同时命中（后一条「"
                            + fields.label() + "」会静默漏改）");
                }
            }
        }
    }

    // —— 2026-12-04 批次（需求 11 / 12）：矢量推进器删除 与 魂火灯配方 ——

    private static final ResourceLocation VECTOR_THRUSTER =
            ResourceLocation.parse("createpropulsion:crafting/vector_thruster");
    private static final ResourceLocation LIQUID_VECTOR_THRUSTER =
            ResourceLocation.parse("createpropulsion:crafting/liquid_vector_thruster");
    private static final ResourceLocation SOULSPRING_LAMP = ResourceLocation.parse("cold_sweat:soulspring_lamp");
    private static final ResourceLocation ICE_PENDANT = ResourceLocation.parse("aether:ice_pendant");
    private static final ResourceLocation MASON_JAR = ResourceLocation.parse("twilightforest:mason_jar");
    private static final ResourceLocation SOUL_DUST = ResourceLocation.parse("deeperdarker:soul_dust");
    private static final ResourceLocation GLACITE_SHARD = ResourceLocation.parse("eternal_starlight:glacite_shard");
    private static final Set<ResourceLocation> SOULSPRING_LAMP_ITEMS =
            Set.of(ICE_PENDANT, MASON_JAR, SOUL_DUST, GLACITE_SHARD);

    /** ColdSweat-2.4.2 `data/cold_sweat/recipe/soulspring_lamp.json` 原文（逐字节取自 jar）。 */
    private static final String SOULSPRING_LAMP_JSON = """
            {
              "type": "minecraft:crafting_shaped",
              "pattern": [" G ", "IHI", " C "],
              "key": {
                "I": {"tag": "c:ingots/iron"},
                "G": {"tag": "c:nuggets/gold"},
                "H": {"item": "minecraft:heart_of_the_sea"},
                "C": {"tag": "c:chains"}
              },
              "result": {"id": "cold_sweat:soulspring_lamp", "count": 1}
            }
            """;

    /**
     * 需求 11：两种矢量推进器的合成配方按配方 ID 删除，普通推进器必须留下。
     *
     * <p>createpropulsion-1.1.4 里产出 {@code vector_thruster} / {@code liquid_vector_thruster}
     * 的配方各只有一条；{@code creative_vector_thruster} 是创造专属、本来就没有配方。
     * 普通 {@code createpropulsion:crafting/thruster} 由规则 3.25.2 改写 key.B，不是删除对象。</p>
     */
    @Test
    void vectorThrusterRecipesAreDeletedByIdButPlainThrusterSurvives() {
        RecipeEdit.DeleteByRecipeId rule = deleteRuleByLabel("矢量推进器合成配方");
        assertNotNull(rule, "规则表中缺少「矢量推进器合成配方」删除规则");
        assertEquals(Set.of(VECTOR_THRUSTER, LIQUID_VECTOR_THRUSTER), rule.recipeIds(),
                "只删 vector_thruster 与 liquid_vector_thruster，实际 " + rule.recipeIds());
        assertFalse(rule.defensive(), "两条配方由 createpropulsion 1.1.4 随包提供，未命中必须 WARN");
        Set<ResourceLocation> deleted = deliberatelyDeleted(RecipeEditRules.edits());
        assertTrue(deleted.containsAll(rule.recipeIds()), "删除规则必须挂在重载阶段规则集里");
        assertFalse(deleted.contains(THRUSTER),
                "普通推进器 createpropulsion:crafting/thruster 是另一条配方，不得一起删除");
    }

    /**
     * 需求 12：魂火灯四个符号整份换成单物品，图案与产物不变；四样物品全部声明为前置。
     *
     * <p>四样物品来自四个可选 mod，缺任何一项时写进 JSON 的 item ID 会让整条配方解码失败，
     * 所以规则必须声明 {@code requiredItems}（见 {@link #soulspringLampRuleIsSkippedWhenAnyRequiredItemIsMissing()}）。</p>
     */
    @Test
    void soulspringLampKeysAreRewrittenToFourSingleItems() {
        RecipeEdit.ModifyRecipeFields rule = fieldRuleById(SOULSPRING_LAMP);
        assertNotNull(rule, "规则表中缺少 cold_sweat:soulspring_lamp 的字段改写");
        assertEquals("魂火灯四样新材料", rule.label(), "规则名必须与需求一致");
        assertEquals(Set.of(SOULSPRING_LAMP), rule.recipeIds(), "规则只能命中这一条配方");
        assertEquals(Set.of("key.G", "key.H", "key.C", "key.I"), rule.fieldEdits().keySet(),
                "四个符号各一条字段编辑，实际 " + rule.fieldEdits().keySet());
        assertEquals(SOULSPRING_LAMP_ITEMS, rule.requiredItems(),
                "四样物品都必须声明为前置（缺任一 mod 才能只跳过本规则）");
        assertSingleItem(rule, "key.G", ICE_PENDANT);
        assertSingleItem(rule, "key.H", MASON_JAR);
        assertSingleItem(rule, "key.C", SOUL_DUST);
        assertSingleItem(rule, "key.I", GLACITE_SHARD);

        JsonObject before = json(SOULSPRING_LAMP_JSON).getAsJsonObject();
        assertEquals(Set.of("I", "G", "H", "C"), before.getAsJsonObject("key").keySet(),
                "fixture 必须与 ColdSweat-2.4.2 的配方符号表一致");
        JsonObject after = applyFieldEdits(before, rule.fieldEdits());
        assertEquals(List.of(
                "empty", ICE_PENDANT.toString(), "empty",
                GLACITE_SHARD.toString(), MASON_JAR.toString(), GLACITE_SHARD.toString(),
                "empty", SOUL_DUST.toString(), "empty"), expandGrid(after),
                "图案 G（顶中）/ IHI（中间一行）/ C（底中）必须逐格对上新材料");
        assertResultUnchanged(before, after);
        assertEquals(before.getAsJsonArray("pattern"), after.getAsJsonArray("pattern"),
                "图案本身不动，只换符号对应的材料");
        assertSameKeySymbols(before, after);
    }

    /**
     * 硬约束：{@code requiredItems} 里缺任何一件，执行器只跳过这条规则（返回 null），不写 JSON、不抛异常。
     *
     * <p>这是「开发实例没装 Aether / 暮色 / 深暗 / 永恒星光时保留上游原配方、零解码错误」的单测版本；
     * 真实注册表路径由 {@code Batch1204RecipeGameTests} 在装有四个 mod 的 GameTest 里验证。</p>
     */
    @Test
    void soulspringLampRuleIsSkippedWhenAnyRequiredItemIsMissing() {
        List<RecipeEdit> edits = RecipeEditRules.edits();
        RecipeEdit.ModifyRecipeFields lampRule = null;
        for (RecipeEdit edit : edits) {
            if (edit instanceof RecipeEdit.ModifyRecipeFields fields && fields.matchesId(SOULSPRING_LAMP)) {
                lampRule = fields;
            }
        }
        assertNotNull(lampRule, "规则表中缺少 cold_sweat:soulspring_lamp 的字段改写");
        assertSame(lampRule, RecipeEditApplicator.matchingFieldModify(SOULSPRING_LAMP, edits, id -> true),
                "四项齐备时必须返回魂火灯规则");
        for (ResourceLocation absent : SOULSPRING_LAMP_ITEMS) {
            assertNull(RecipeEditApplicator.matchingFieldModify(SOULSPRING_LAMP, edits,
                    id -> !id.equals(absent)), "缺 " + absent + " 时必须跳过该规则、保留原配方");
        }
        assertNull(RecipeEditApplicator.matchingFieldModify(SOULSPRING_LAMP, edits, id -> false),
                "四项全缺时同样只跳过，不得抛异常");

        // 反向对照：没有 requiredItems 的规则不受物品存在性判定影响（其余配方照旧命中）。
        assertNotNull(RecipeEditApplicator.matchingFieldModify(LAVA_FROM_COBBLE, edits, id -> false),
                "无前置声明的规则不能被物品存在性判定误伤");
    }

    /** 三参数构造必须保留（既有调用点不声明前置），等价于空 requiredItems。 */
    @Test
    void modifyRecipeFieldsKeepsBackwardCompatibleConstructor() {
        RecipeEdit.ModifyRecipeFields rule = new RecipeEdit.ModifyRecipeFields("旧签名",
                Set.of(LAVA_FROM_COBBLE), Map.of("results.0.amount", json("100")));
        assertEquals(Set.of(), rule.requiredItems(), "三参构造必须默认无前置");
        assertTrue(rule.matchesId(LAVA_FROM_COBBLE), "三参构造的 recipeIds 原样保留");
    }

    /** 断言某条字段编辑写成互斥的单物品写法（不是标签、不是数组）。 */
    private static void assertSingleItem(RecipeEdit.FieldModify rule, String path, ResourceLocation item) {
        JsonElement value = rule.fieldEdits().get(path);
        assertNotNull(value, "规则「" + rule.label() + "」未改写 " + path);
        JsonObject expected = new JsonObject();
        expected.addProperty("item", item.toString());
        assertEquals(expected, value, path + " 必须写成单物品 {\"item\": ...}，不得保留标签");
    }

    /** 断言一条蜘蛛眼加盐规则：材料 = eyes 个蜘蛛眼 + 1 格盐，时间 12000 tick，字段恰两个。 */
    private static void assertPickleSaltRule(ResourceLocation recipeId, int eyes) {
        RecipeEdit.ModifyRecipeFields rule = fieldRuleById(recipeId);
        assertNotNull(rule, "缺少对 " + recipeId + " 的字段改写规则");
        assertEquals(Set.of("ingredients", "fermentTime"), rule.fieldEdits().keySet(),
                "盐与时间必须在同一条规则里（拆开会让第二条静默漏改），实际 " + rule.fieldEdits().keySet());
        JsonArray ingredients = ingredientsOf(rule, recipeId).getAsJsonArray("__list");
        assertEquals(eyes + 1, ingredients.size(), "材料 = " + eyes + " 个蜘蛛眼 + 1 格盐，实际 " + ingredients);
        for (int index = 0; index < eyes; index++) {
            assertEquals("minecraft:spider_eye",
                    ingredients.get(index).getAsJsonObject().get("item").getAsString(),
                    "第 " + index + " 条材料必须仍是蜘蛛眼");
        }
        JsonObject salt = ingredients.get(eyes).getAsJsonObject();
        assertEquals("c:salt", salt.get("tag").getAsString(), "最后一格必须是盐标签 c:salt");
        assertFalse(salt.has("item"), "盐只能写 tag，不得再写 item");
        assertFalse(salt.has("count"), "盐条目不带数量：每个占用槽恰好 4 个由 PickleJarRecipe.matches 保证");
        assertEquals(12000, rule.fieldEdits().get("fermentTime").getAsInt(), "600 秒 = 12000 tick");
    }

    /** 用真实配方形状验证加盐规则：产物 id / 数量、type 与时间字段都正确。 */
    private static void assertSpiderFixture(ResourceLocation recipeId, int count) {
        RecipeEdit.ModifyRecipeFields rule = fieldRuleById(recipeId);
        JsonObject before = pickleFixture(count);
        JsonObject edited = applyFieldEdits(before, rule.fieldEdits());
        assertEquals("minecraft:fermented_spider_eye", edited.getAsJsonObject("result").get("id").getAsString(),
                "产物仍是发酵蜘蛛眼");
        assertEquals(count, edited.getAsJsonObject("result").get("count").getAsInt(),
                "产物数量保持原样（count = 眼数）");
        assertEquals("kaleidoscope_chinesefood:pickle_jar", edited.get("type").getAsString(), "配方类型不变");
        assertEquals(count + 1, edited.getAsJsonArray("ingredients").size(), "材料数组 = 眼数 + 1");
        assertEquals(12000, edited.get("fermentTime").getAsInt(), "发酵时间 3600 -> 12000 tick");
    }

    /** 上游蜘蛛眼腌菜配方的 JSON 形状：count 个蜘蛛眼槽 + fermentTime 3600。 */
    private static JsonObject pickleFixture(int eyes) {
        StringBuilder ingredients = new StringBuilder();
        for (int index = 0; index < eyes; index++) {
            if (index > 0) {
                ingredients.append(',');
            }
            ingredients.append("{\"item\": \"minecraft:spider_eye\"}");
        }
        return json("{\"type\": \"kaleidoscope_chinesefood:pickle_jar\","
                + "\"ingredients\": [" + ingredients + "],"
                + "\"result\": {\"id\": \"minecraft:fermented_spider_eye\", \"count\": " + eyes + "},"
                + "\"fermentTime\": 3600}").getAsJsonObject();
    }

    /**
     * 重载阶段的规则集里不得出现「材料级删除」。
     *
     * <p>{@link RecipeInputMatcher} 会调用 {@code Ingredient#test()} / {@code #getItems()}，而
     * {@link RecipeEditReloadListener}（数据包重载监听器）执行时物品标签<b>还没绑定</b>
     * （{@code TagManager} 只收集定义，{@code ReloadableServerResources#updateRegistryTags} 在整轮
     * reload 完成后才绑标签并发 {@code TagsUpdatedEvent}）。更糟的是 {@code Ingredient} 会把这次
     * 解析结果永久缓存：标签为空时 NeoForge 缓存的是一个名为 {@code "Empty Tag: <标签 id>"} 的屏障占位，
     * 之后该材料在游戏里认不出任何物品 —— 2026-11-26 的「TACZ 枪械工作台全部材料变 empty tag」
     * 就是这个机制（当时是从 {@code TaczGunRecipeEditor} 触发的，见 {@code .work-notes/slice-7.md}）。</p>
     */
    @Test
    void reloadPhaseRulesMustNotResolveIngredientContents() {
        for (RecipeEdit edit : RecipeEditRules.edits()) {
            assertFalse(edit instanceof RecipeEdit.DeleteByIngredientId,
                    "规则「" + edit.label() + "」不能放进重载阶段规则集：它会解析材料内容，"
                            + "把「Empty Tag」占位永久缓存进 Ingredient；应改放 ingredientEdits() / lateEdits()");
        }
        // 反向对照：材料级规则确实存在，只是必须待在标签已绑定的阶段。
        assertTrue(RecipeEditRules.ingredientEdits().stream()
                        .anyMatch(edit -> edit instanceof RecipeEdit.DeleteByIngredientId),
                "列车机壳原料删除必须留在 ingredientEdits()（TagsUpdatedEvent 之后执行）");
    }

    /** 取出命中给定配方 ID 的字段改写规则；不存在即断言失败。 */
    private static RecipeEdit.FieldModify fieldRuleFor(List<RecipeEdit> edits, ResourceLocation recipeId) {
        for (RecipeEdit edit : edits) {
            if (edit instanceof RecipeEdit.FieldModify modify && modify.matchesId(recipeId)) {
                return modify;
            }
        }
        throw new AssertionError("规则表中缺少对 " + recipeId + " 的字段改写规则");
    }

    /** 按规则名查找按配方 ID 删除的规则；不存在返回 null，由调用方断言并给出 DoD 文案。 */
    private static RecipeEdit.DeleteByRecipeId deleteRuleByLabel(String label) {
        for (RecipeEdit edit : RecipeEditRules.edits()) {
            if (edit instanceof RecipeEdit.DeleteByRecipeId delete && label.equals(delete.label())) {
                return delete;
            }
        }
        return null;
    }

    /** 按规则名查找按产物删除的规则；不存在返回 null。 */
    private static RecipeEdit.DeleteByResultId resultDeleteRuleByLabel(String label) {
        for (RecipeEdit edit : RecipeEditRules.edits()) {
            if (edit instanceof RecipeEdit.DeleteByResultId delete && label.equals(delete.label())) {
                return delete;
            }
        }
        return null;
    }

    /** 查找 from 为目标写法之一的全局材料替换规则；不存在返回 null。 */
    private static RecipeEdit.ReplaceIngredient ingredientRuleFrom(RecipeEdit.IngredientTarget from) {
        for (RecipeEdit edit : RecipeEditRules.edits()) {
            if (edit instanceof RecipeEdit.ReplaceIngredient replace && replace.from().equals(from)) {
                return replace;
            }
        }
        return null;
    }

    /** 查找精确命中给定配方 ID 的字段改写规则（{@link RecipeEdit.ModifyRecipeFields}）；不存在返回 null。 */
    private static RecipeEdit.ModifyRecipeFields fieldRuleById(ResourceLocation recipeId) {
        for (RecipeEdit edit : RecipeEditRules.edits()) {
            if (edit instanceof RecipeEdit.ModifyRecipeFields fields && fields.matchesId(recipeId)) {
                return fields;
            }
        }
        return null;
    }

    /** 查找以给定产物为目标的有序合成网格改写规则；不存在返回 null。 */
    private static RecipeEdit.ModifyShapedGrid gridRuleByResult(ResourceLocation resultTarget) {
        for (RecipeEdit edit : RecipeEditRules.edits()) {
            if (edit instanceof RecipeEdit.ModifyShapedGrid grid && grid.resultTargets().contains(resultTarget)) {
                return grid;
            }
        }
        return null;
    }

    private static String firstIngredientItem(JsonElement recipe) {
        return recipe.getAsJsonObject().getAsJsonArray("ingredients").get(0).getAsJsonObject()
                .get("item").getAsString();
    }

    private static JsonElement json(String text) {
        return JsonParser.parseString(text);
    }

    /**
     * 从规则的 {@code ingredients} 字段编辑里取出材料数组，并以 {@code __list} 键包一层
     * 返回（避免调用方对 {@link JsonElement} 直接做数组断言）。
     */
    private static JsonObject ingredientsOf(RecipeEdit.FieldModify rule, ResourceLocation recipeId) {
        JsonElement raw = rule.fieldEdits().get("ingredients");
        assertNotNull(raw, "规则「" + rule.label() + "」未改写 " + recipeId + " 的 ingredients 字段");
        assertTrue(raw.isJsonArray(), "规则「" + rule.label() + "」的 ingredients 必须是 JSON 数组");
        JsonObject wrapper = new JsonObject();
        wrapper.add("__list", raw);
        return wrapper;
    }

    private static JsonArray resultsOf(RecipeEdit.FieldModify rule, ResourceLocation recipeId) {
        JsonElement raw = rule.fieldEdits().get("results");
        assertNotNull(raw, "规则「" + rule.label() + "」需要整段改写 " + recipeId + " 的 results 字段"
                + "（只改 results.0.count 依赖上游编码时是否写出该可省略字段，不稳妥）");
        assertTrue(raw.isJsonArray(), "规则「" + rule.label() + "」的 results 必须是 JSON 数组");
        return raw.getAsJsonArray();
    }

    private static int countTag(JsonArray ingredients, String tag) {
        int found = 0;
        for (JsonElement element : ingredients) {
            if (!element.isJsonObject()) {
                continue;
            }
            JsonElement value = element.getAsJsonObject().get("tag");
            if (value != null && tag.equals(value.getAsString())) {
                found++;
            }
        }
        return found;
    }

    private static RecipeEdit.DeleteByIngredientId casingRule(List<RecipeEdit> edits) {
        for (RecipeEdit edit : edits) {
            if (edit instanceof RecipeEdit.DeleteByIngredientId delete
                    && delete.ingredientId().equals(RAILWAY_CASING)) {
                return delete;
            }
        }
        throw new AssertionError("规则表中缺少以 " + RAILWAY_CASING + " 为原料的删除规则");
    }

    /** 按规则名取物品 id 深度替换规则；缺失返回 null 让断言给出可读失败。 */
    private static RecipeEdit.ReplaceItemIdDeep deepIdRule(String label) {
        for (RecipeEdit edit : RecipeEditRules.edits()) {
            if (edit instanceof RecipeEdit.ReplaceItemIdDeep rule && rule.label().equals(label)) {
                return rule;
            }
        }
        return null;
    }

    private static Set<ResourceLocation> deliberatelyDeleted(List<RecipeEdit> edits) {
        Set<ResourceLocation> deleted = new LinkedHashSet<>();
        for (RecipeEdit edit : edits) {
            if (edit instanceof RecipeEdit.DeleteByRecipeId delete) {
                deleted.addAll(delete.recipeIds());
            }
        }
        return deleted;
    }

    private static final Method EDITOR_WRITE_PATH = editorWritePath();

    /**
     * 反射取得生产 {@code RecipeJsonEditor.writePath} 的私有方法句柄。
     *
     * <p>测试不复制路径写入算法，直接调用产品代码本身；产品 API 不因此扩大，
     * 共享编辑器也不改。它只执行「路径写入」这一步：完整的 serializer Codec
     * 编解码需要游戏注册表与配方实例，离线跑不了，单测不是 serializer 保真证明。</p>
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

    /**
     * 用生产 {@code writePath} 把规则字段编辑写进 fixture 的深拷贝。
     *
     * <p>返回 {@code false} 说明规则路径在真实配方 JSON 上不存在（例如误命中染色配方），
     * 生产执行器会保留原配方；测试直接按失败处理，不允许悄悄跳过。</p>
     */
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

    /** 只允许改符号的值：新增或删除符号会让 {@code ShapedRecipePattern.unpack} 直接解码失败。 */
    private static void assertSameKeySymbols(JsonObject before, JsonObject after) {
        assertEquals(before.getAsJsonObject("key").keySet(), after.getAsJsonObject("key").keySet(),
                "字段编辑不得新增或删除 key 符号");
    }

    /** 按 pattern + key 展开成 3×3 行优先槽位列表，用于断言布局而不是断言规则字符串。 */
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

    /** 材料对象的可读形式：物品写 id，标签写 #tag。 */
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

    private static void assertResultUnchanged(JsonObject before, JsonObject after) {
        assertEquals(before.get("result"), after.get("result"), "产物 ID、数量与组件必须原样");
    }

    private static void assertOtherKeysUnchanged(JsonObject before, JsonObject after, String... symbols) {
        for (String symbol : symbols) {
            assertEquals(before.getAsJsonObject("key").get(symbol), after.getAsJsonObject("key").get(symbol),
                    "key." + symbol + " 不在本次需求内，不得改写");
        }
    }

    private static JsonObject packResource(String path) throws Exception {
        try (InputStream in = RecipeEditRulesTest.class.getClassLoader().getResourceAsStream(path)) {
            assertNotNull(in, "缺少随包配方资源：" + path);
            return JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }
}
