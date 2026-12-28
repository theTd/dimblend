package dimblend.craft.recipe;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import net.minecraft.resources.ResourceLocation;

/**
 * 剪切销 / 过载离合器 / 动力桥接器配方门控的纯逻辑自检（2026-12-05 批次需求 28，
 * 2026-12-07 批次需求 14 并入第三项，2026-12-20 批次 1220 第二项改指上游原配方 id，
 * 2026-12-28 批次 1228 扩至五项：新增离心离合器 / 飞轮离合器；口径 {@code apply_on_reload_only}）。
 *
 * <p>生产代码只在服务器启动与 {@code /reload} 时按开关裁剪配方表，判断全部收在
 * {@link ShearPinRecipeGate#shouldRemove} 这个纯函数里：开关为 true 一律保留；为 false 时只删
 * 「ID + 产物（+ 配方类型）」都对得上的那五条。本类用真实的配方 ID 与真实的产物 ID 覆盖它，
 * 不引导 {@code Bootstrap}（只用到 {@link ResourceLocation}，与 {@link RecipeEditRulesTest} 同口径）。</p>
 *
 * <p>真实删除 / 写回（{@code replaceRecipes}）与「开关从 experience 反射读取」只能在实机验证：
 * 日志里的 {@code [配方] 剪切销/离合器/动力桥接器门控} 行 + 工作台/动力锯里五条配方是否可得。</p>
 */
class ShearPinRecipeGateTest {

    private static final ResourceLocation SHEAR_PIN_CUTTING =
            ResourceLocation.parse("create:cutting/shaft");
    private static final ResourceLocation OVERSTRESS_CLUTCH =
            ResourceLocation.parse("create_connected:crafting/kinetics/overstress_clutch");
    private static final ResourceLocation KINETIC_BRIDGE =
            ResourceLocation.parse("create_connected:crafting/kinetics/kinetic_bridge");
    private static final ResourceLocation CENTRIFUGAL_CLUTCH =
            ResourceLocation.parse("create_connected:crafting/kinetics/centrifugal_clutch");
    private static final ResourceLocation FREEWHEEL_CLUTCH =
            ResourceLocation.parse("create_connected:crafting/kinetics/freewheel_clutch");

    private static final ResourceLocation SHEAR_PIN = ResourceLocation.parse("create_connected:shear_pin");
    private static final ResourceLocation CLUTCH = ResourceLocation.parse("create_connected:overstress_clutch");
    private static final ResourceLocation BRIDGE = ResourceLocation.parse("create_connected:kinetic_bridge");
    private static final ResourceLocation CENTRIFUGAL_ITEM = ResourceLocation.parse("create_connected:centrifugal_clutch");
    private static final ResourceLocation FREEWHEEL_ITEM = ResourceLocation.parse("create_connected:freewheel_clutch");
    private static final ResourceLocation INVERTED_CLUTCH_ITEM =
            ResourceLocation.parse("create_connected:inverted_clutch");
    private static final ResourceLocation SHAFT = ResourceLocation.parse("create:shaft");

    private static final ResourceLocation CUTTING_TYPE = ResourceLocation.parse("create:cutting");
    private static final ResourceLocation STONECUTTING_TYPE = ResourceLocation.parse("minecraft:stonecutting");
    private static final ResourceLocation CRAFTING_TYPE = ResourceLocation.parse("minecraft:crafting");

    /** 默认（false）：五条目标都移除——这正是「五个物品都不可获得」的语义。 */
    @Test
    void disabledSwitchRemovesAllTargets() {
        assertTrue(ShearPinRecipeGate.shouldRemove(SHEAR_PIN_CUTTING, SHEAR_PIN, CUTTING_TYPE, false));
        assertTrue(ShearPinRecipeGate.shouldRemove(OVERSTRESS_CLUTCH, CLUTCH, CRAFTING_TYPE, false));
        assertTrue(ShearPinRecipeGate.shouldRemove(KINETIC_BRIDGE, BRIDGE, CRAFTING_TYPE, false));
        assertTrue(ShearPinRecipeGate.shouldRemove(CENTRIFUGAL_CLUTCH, CENTRIFUGAL_ITEM, CRAFTING_TYPE, false));
        assertTrue(ShearPinRecipeGate.shouldRemove(FREEWHEEL_CLUTCH, FREEWHEEL_ITEM, CRAFTING_TYPE, false));
    }

    /** 开关打开：五条都保留（启动与 /reload 都建全新的 RecipeManager，不需要 stash 恢复）。 */
    @Test
    void enabledSwitchKeepsAllTargets() {
        assertFalse(ShearPinRecipeGate.shouldRemove(SHEAR_PIN_CUTTING, SHEAR_PIN, CUTTING_TYPE, true));
        assertFalse(ShearPinRecipeGate.shouldRemove(OVERSTRESS_CLUTCH, CLUTCH, CRAFTING_TYPE, true));
        assertFalse(ShearPinRecipeGate.shouldRemove(KINETIC_BRIDGE, BRIDGE, CRAFTING_TYPE, true));
        assertFalse(ShearPinRecipeGate.shouldRemove(CENTRIFUGAL_CLUTCH, CENTRIFUGAL_ITEM, CRAFTING_TYPE, true));
        assertFalse(ShearPinRecipeGate.shouldRemove(FREEWHEEL_CLUTCH, FREEWHEEL_ITEM, CRAFTING_TYPE, true));
    }

    /**
     * 同 ID 但产物不是那五件：绝不能删。{@code create:cutting/shaft} 是 {@code create} 命名空间，
     * 未来别的数据包重注册这个名字（比如真的做「轴 → 轴」切割）时，按 ID 盲删会误伤。
     */
    @Test
    void sameRecipeIdWithAnotherResultIsNeverRemoved() {
        assertFalse(ShearPinRecipeGate.shouldRemove(SHEAR_PIN_CUTTING, SHAFT, CUTTING_TYPE, false),
                "轴切轴不能当成剪切销配方删掉");
        assertFalse(ShearPinRecipeGate.shouldRemove(SHEAR_PIN_CUTTING, null, CUTTING_TYPE, false),
                "产物解析不出来时按护栏保留");
        assertFalse(ShearPinRecipeGate.shouldRemove(OVERSTRESS_CLUTCH, SHAFT, CRAFTING_TYPE, false));
        assertFalse(ShearPinRecipeGate.shouldRemove(OVERSTRESS_CLUTCH, null, CRAFTING_TYPE, false));
        assertFalse(ShearPinRecipeGate.shouldRemove(KINETIC_BRIDGE, SHAFT, CRAFTING_TYPE, false),
                "同 ID 但产物是轴的桥接器配方不能按 ID 盲删");
        assertFalse(ShearPinRecipeGate.shouldRemove(KINETIC_BRIDGE, null, CRAFTING_TYPE, false));
        assertFalse(ShearPinRecipeGate.shouldRemove(CENTRIFUGAL_CLUTCH, SHAFT, CRAFTING_TYPE, false));
        assertFalse(ShearPinRecipeGate.shouldRemove(CENTRIFUGAL_CLUTCH, null, CRAFTING_TYPE, false));
        assertFalse(ShearPinRecipeGate.shouldRemove(FREEWHEEL_CLUTCH, SHAFT, CRAFTING_TYPE, false));
        assertFalse(ShearPinRecipeGate.shouldRemove(FREEWHEEL_CLUTCH, null, CRAFTING_TYPE, false));
        assertFalse(ShearPinRecipeGate.shouldRemove(FREEWHEEL_CLUTCH, CENTRIFUGAL_ITEM, CRAFTING_TYPE, false),
                "两条离合器配方是同命名空间兄弟，产物对不上不能互相误删");
    }

    /**
     * 剪切销那条还要求配方类型是 {@code create:cutting}（{@code BuiltInRegistries.RECIPE_TYPE}
     * 的键，见 Create 的 {@code AllRecipeTypes.CUTTING} → {@code create:cutting}）。同 ID 同产物、
     * 但换了机器类型，也不删。
     */
    @Test
    void shearPinTargetAlsoRequiresTheCreateCuttingType() {
        assertFalse(ShearPinRecipeGate.shouldRemove(SHEAR_PIN_CUTTING, SHEAR_PIN, STONECUTTING_TYPE, false));
        assertFalse(ShearPinRecipeGate.shouldRemove(SHEAR_PIN_CUTTING, SHEAR_PIN, CRAFTING_TYPE, false));
        assertFalse(ShearPinRecipeGate.shouldRemove(SHEAR_PIN_CUTTING, SHEAR_PIN, null, false),
                "配方类型没注册时按护栏保留");
    }

    /** 过载离合器那条只校验产物（brief 口径），类型不参与判定，避免未来换合成器时门控静默失效。 */
    @Test
    void overstressClutchTargetOnlyChecksTheResult() {
        assertTrue(ShearPinRecipeGate.shouldRemove(OVERSTRESS_CLUTCH, CLUTCH, CRAFTING_TYPE, false));
        assertTrue(ShearPinRecipeGate.shouldRemove(OVERSTRESS_CLUTCH, CLUTCH, null, false));
        assertFalse(ShearPinRecipeGate.shouldRemove(OVERSTRESS_CLUTCH, CLUTCH, CRAFTING_TYPE, true));
    }

    /**
     * 动力桥接器（2026-12-07 需求 14）同样只校验产物：上游是 {@code crafting_shaped}，
     * 若未来换成机械合成等类型，门控不应因类型变化而静默失效。
     */
    @Test
    void kineticBridgeTargetOnlyChecksTheResult() {
        assertTrue(ShearPinRecipeGate.shouldRemove(KINETIC_BRIDGE, BRIDGE, CRAFTING_TYPE, false));
        assertTrue(ShearPinRecipeGate.shouldRemove(KINETIC_BRIDGE, BRIDGE, STONECUTTING_TYPE, false));
        assertTrue(ShearPinRecipeGate.shouldRemove(KINETIC_BRIDGE, BRIDGE, null, false));
        assertFalse(ShearPinRecipeGate.shouldRemove(KINETIC_BRIDGE, BRIDGE, CRAFTING_TYPE, true));
    }

    /**
     * 离心离合器 / 飞轮离合器（2026-12-28 批次 1228）同样只校验产物：上游是 {@code crafting_shapeless}，
     * 若未来换类型，门控不应因类型变化而静默失效。
     */
    @Test
    void centrifugalAndFreewheelClutchTargetsOnlyCheckTheResult() {
        assertTrue(ShearPinRecipeGate.shouldRemove(CENTRIFUGAL_CLUTCH, CENTRIFUGAL_ITEM, CRAFTING_TYPE, false));
        assertTrue(ShearPinRecipeGate.shouldRemove(CENTRIFUGAL_CLUTCH, CENTRIFUGAL_ITEM, STONECUTTING_TYPE, false));
        assertTrue(ShearPinRecipeGate.shouldRemove(CENTRIFUGAL_CLUTCH, CENTRIFUGAL_ITEM, null, false));
        assertFalse(ShearPinRecipeGate.shouldRemove(CENTRIFUGAL_CLUTCH, CENTRIFUGAL_ITEM, CRAFTING_TYPE, true));
        assertTrue(ShearPinRecipeGate.shouldRemove(FREEWHEEL_CLUTCH, FREEWHEEL_ITEM, CRAFTING_TYPE, false));
        assertTrue(ShearPinRecipeGate.shouldRemove(FREEWHEEL_CLUTCH, FREEWHEEL_ITEM, STONECUTTING_TYPE, false));
        assertTrue(ShearPinRecipeGate.shouldRemove(FREEWHEEL_CLUTCH, FREEWHEEL_ITEM, null, false));
        assertFalse(ShearPinRecipeGate.shouldRemove(FREEWHEEL_CLUTCH, FREEWHEEL_ITEM, CRAFTING_TYPE, true));
    }

    /**
     * 别的配方一律不碰：包括 Create 自己的 {@code create:cutting/andesite_alloy} 与已经移除的
     * 随包配方 {@code dimblend_craft:overstress_clutch_from_deepsilver}（批次 1220 恢复上游原配方后
     * 门控对象改为上游那条 —— 见上方的过载离合器用例 —— 旧随包 id 不再归门控管），
     * 以及同样属于 create_connected 离合器家族、但不在五项目标里的反向离合器。
     */
    @Test
    void unrelatedRecipesAreNeverRemoved() {
        assertFalse(ShearPinRecipeGate.shouldRemove(
                ResourceLocation.parse("create:cutting/andesite_alloy"), SHAFT, CUTTING_TYPE, false));
        assertFalse(ShearPinRecipeGate.shouldRemove(
                ResourceLocation.parse("dimblend_craft:overstress_clutch_from_deepsilver"),
                CLUTCH, CRAFTING_TYPE, false), "随包 6 材料配方已移除，不再是门控目标");
        assertFalse(ShearPinRecipeGate.shouldRemove(
                ResourceLocation.parse("create:cutting/dark_oak_log"),
                ResourceLocation.parse("minecraft:dark_oak_planks"), CUTTING_TYPE, false));
        assertFalse(ShearPinRecipeGate.shouldRemove(
                ResourceLocation.parse("create_connected:crafting/kinetics/kinetic_bridge"),
                ResourceLocation.parse("create_connected:kinetic_battery"), CRAFTING_TYPE, false),
                "同命名空间的动力电池配方不归门控管");
        assertFalse(ShearPinRecipeGate.shouldRemove(
                ResourceLocation.parse("create_connected:crafting/kinetics/inverted_clutch_from_conversion"),
                INVERTED_CLUTCH_ITEM, CRAFTING_TYPE, false),
                "反向离合器不在五项目标里，不得顺手扩到同家族其它离合器");
    }

    /**
     * 批次 1220（R1-E-1）：门控对象是上游 {@code create_connected:crafting/kinetics/overstress_clutch}。
     * 开关关闭（默认）时由门控移除、开启时放行；且它不再出现在 {@code RecipeEditRules.edits()} 的
     * 无条件删除规则里（否则开关打开也拿不回配方）。
     */
    @Test
    void overstressClutchGateUsesTheUpstreamRecipeId() {
        assertEquals(OVERSTRESS_CLUTCH, ShearPinRecipeGate.OVERSTRESS_CLUTCH_ID,
                "门控的过载离合器配方 id 必须是上游那条，而不是已移除的随包配方");
        assertEquals(OVERSTRESS_CLUTCH, ShearPinRecipeGate.TARGETS.get(1).recipeId(),
                "TARGETS 第二项必须指向上游配方 id");
        assertTrue(ShearPinRecipeGate.shouldRemove(OVERSTRESS_CLUTCH, CLUTCH, CRAFTING_TYPE, false),
                "shearPinRecipes=false 时上游原配方必须被门控移除");
        assertFalse(ShearPinRecipeGate.shouldRemove(OVERSTRESS_CLUTCH, CLUTCH, CRAFTING_TYPE, true),
                "shearPinRecipes=true 时必须放行上游原配方");
    }

    /**
     * 批次 1228：离心离合器 / 飞轮离合器门控指向 create_connected 1.2.2 的上游配方 id，
     * 只校验 ID + 产物（类型不校验），与前三项共用同一开关。
     */
    @Test
    void centrifugalAndFreewheelClutchTargetsUseTheUpstreamRecipeIds() {
        assertEquals(CENTRIFUGAL_CLUTCH, ShearPinRecipeGate.CENTRIFUGAL_CLUTCH_ID);
        assertEquals(FREEWHEEL_CLUTCH, ShearPinRecipeGate.FREEWHEEL_CLUTCH_ID);
        assertEquals(CENTRIFUGAL_CLUTCH, ShearPinRecipeGate.TARGETS.get(3).recipeId());
        assertEquals(CENTRIFUGAL_ITEM, ShearPinRecipeGate.TARGETS.get(3).resultId());
        assertNull(ShearPinRecipeGate.TARGETS.get(3).recipeTypeId());
        assertEquals(FREEWHEEL_CLUTCH, ShearPinRecipeGate.TARGETS.get(4).recipeId());
        assertEquals(FREEWHEEL_ITEM, ShearPinRecipeGate.TARGETS.get(4).resultId());
        assertNull(ShearPinRecipeGate.TARGETS.get(4).recipeTypeId());
    }

    /** 目标集合就是这五条，不能被顺手加第六条（门控一旦扩大范围会连带删掉别的物品来源）。 */
    @Test
    void targetListContainsExactlyTheFiveGatedRecipes() {
        assertEquals(5, ShearPinRecipeGate.TARGETS.size());
        assertEquals(SHEAR_PIN_CUTTING, ShearPinRecipeGate.TARGETS.get(0).recipeId());
        assertEquals(SHEAR_PIN, ShearPinRecipeGate.TARGETS.get(0).resultId());
        assertEquals(CUTTING_TYPE, ShearPinRecipeGate.TARGETS.get(0).recipeTypeId());
        assertEquals(OVERSTRESS_CLUTCH, ShearPinRecipeGate.TARGETS.get(1).recipeId());
        assertEquals(CLUTCH, ShearPinRecipeGate.TARGETS.get(1).resultId());
        assertNull(ShearPinRecipeGate.TARGETS.get(1).recipeTypeId());
        assertEquals(KINETIC_BRIDGE, ShearPinRecipeGate.TARGETS.get(2).recipeId());
        assertEquals(BRIDGE, ShearPinRecipeGate.TARGETS.get(2).resultId());
        assertNull(ShearPinRecipeGate.TARGETS.get(2).recipeTypeId());
        assertEquals(CENTRIFUGAL_CLUTCH, ShearPinRecipeGate.TARGETS.get(3).recipeId());
        assertEquals(CENTRIFUGAL_ITEM, ShearPinRecipeGate.TARGETS.get(3).resultId());
        assertNull(ShearPinRecipeGate.TARGETS.get(3).recipeTypeId());
        assertEquals(FREEWHEEL_CLUTCH, ShearPinRecipeGate.TARGETS.get(4).recipeId());
        assertEquals(FREEWHEEL_ITEM, ShearPinRecipeGate.TARGETS.get(4).resultId());
        assertNull(ShearPinRecipeGate.TARGETS.get(4).recipeTypeId());
    }

    /**
     * dimblend-experience 缺席时恒按默认 false（五个物品不可获得），且不触发反射告警：
     * 纯 JUnit 进程里 {@code ModList} 未初始化，走的正是「未加载」分支。
     */
    @Test
    void defaultsToDisabledWhenExperienceIsNotLoaded() {
        assertFalse(ShearPinRecipeGate.enabled());
    }
}
