package dimblend.craft.recipe;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import net.minecraft.resources.ResourceLocation;

/**
 * 剪切销 / 过载离合器 / 动力桥接器配方门控的纯逻辑自检（2026-12-05 批次需求 28，
 * 2026-12-07 批次需求 14 并入第三项；口径 {@code apply_on_reload_only}）。
 *
 * <p>生产代码只在服务器启动与 {@code /reload} 时按开关裁剪配方表，判断全部收在
 * {@link ShearPinRecipeGate#shouldRemove} 这个纯函数里：开关为 true 一律保留；为 false 时只删
 * 「ID + 产物（+ 配方类型）」三项都对得上的那三条。本类用真实的配方 ID 与真实的产物 ID 覆盖它，
 * 不引导 {@code Bootstrap}（只用到 {@link ResourceLocation}，与 {@link RecipeEditRulesTest} 同口径）。</p>
 *
 * <p>真实删除 / 写回（{@code replaceRecipes}）与「开关从 experience 反射读取」只能在实机验证：
 * 日志里的 {@code [配方] 剪切销/过载离合器/动力桥接器门控} 行 + 工作台/动力锯里三条配方是否可得。</p>
 */
class ShearPinRecipeGateTest {

    private static final ResourceLocation SHEAR_PIN_CUTTING =
            ResourceLocation.parse("create:cutting/shaft");
    private static final ResourceLocation OVERSTRESS_CLUTCH =
            ResourceLocation.parse("dimblend_craft:overstress_clutch_from_deepsilver");
    private static final ResourceLocation KINETIC_BRIDGE =
            ResourceLocation.parse("create_connected:crafting/kinetics/kinetic_bridge");

    private static final ResourceLocation SHEAR_PIN = ResourceLocation.parse("create_connected:shear_pin");
    private static final ResourceLocation CLUTCH = ResourceLocation.parse("create_connected:overstress_clutch");
    private static final ResourceLocation BRIDGE = ResourceLocation.parse("create_connected:kinetic_bridge");
    private static final ResourceLocation SHAFT = ResourceLocation.parse("create:shaft");

    private static final ResourceLocation CUTTING_TYPE = ResourceLocation.parse("create:cutting");
    private static final ResourceLocation STONECUTTING_TYPE = ResourceLocation.parse("minecraft:stonecutting");
    private static final ResourceLocation CRAFTING_TYPE = ResourceLocation.parse("minecraft:crafting");

    /** 默认（false）：三条目标都移除——这正是「三个物品都不可获得」的语义。 */
    @Test
    void disabledSwitchRemovesAllTargets() {
        assertTrue(ShearPinRecipeGate.shouldRemove(SHEAR_PIN_CUTTING, SHEAR_PIN, CUTTING_TYPE, false));
        assertTrue(ShearPinRecipeGate.shouldRemove(OVERSTRESS_CLUTCH, CLUTCH, CRAFTING_TYPE, false));
        assertTrue(ShearPinRecipeGate.shouldRemove(KINETIC_BRIDGE, BRIDGE, CRAFTING_TYPE, false));
    }

    /** 开关打开：三条都保留（启动与 /reload 都建全新的 RecipeManager，不需要 stash 恢复）。 */
    @Test
    void enabledSwitchKeepsAllTargets() {
        assertFalse(ShearPinRecipeGate.shouldRemove(SHEAR_PIN_CUTTING, SHEAR_PIN, CUTTING_TYPE, true));
        assertFalse(ShearPinRecipeGate.shouldRemove(OVERSTRESS_CLUTCH, CLUTCH, CRAFTING_TYPE, true));
        assertFalse(ShearPinRecipeGate.shouldRemove(KINETIC_BRIDGE, BRIDGE, CRAFTING_TYPE, true));
    }

    /**
     * 同 ID 但产物不是那三件：绝不能删。{@code create:cutting/shaft} 是 {@code create} 命名空间，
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
     * 别的配方一律不碰：包括 Create 自己的 {@code create:cutting/andesite_alloy} 与上游离合器原配方
     * （后者仍由 {@code RecipeEditRules.edits()} 无条件删除，不归门控管）。
     */
    @Test
    void unrelatedRecipesAreNeverRemoved() {
        assertFalse(ShearPinRecipeGate.shouldRemove(
                ResourceLocation.parse("create:cutting/andesite_alloy"), SHAFT, CUTTING_TYPE, false));
        assertFalse(ShearPinRecipeGate.shouldRemove(
                ResourceLocation.parse("create_connected:crafting/kinetics/overstress_clutch"),
                CLUTCH, CRAFTING_TYPE, false), "上游那条由 RecipeEditRules.edits() 无条件删除，不归门控管");
        assertFalse(ShearPinRecipeGate.shouldRemove(
                ResourceLocation.parse("create:cutting/dark_oak_log"),
                ResourceLocation.parse("minecraft:dark_oak_planks"), CUTTING_TYPE, false));
        assertFalse(ShearPinRecipeGate.shouldRemove(
                ResourceLocation.parse("create_connected:crafting/kinetics/kinetic_bridge"),
                ResourceLocation.parse("create_connected:kinetic_battery"), CRAFTING_TYPE, false),
                "同命名空间的动力电池配方不归门控管");
    }

    /** 目标集合就是这三条，不能被顺手加第四条（门控一旦扩大范围会连带删掉别的物品来源）。 */
    @Test
    void targetListContainsExactlyTheThreeGatedRecipes() {
        assertEquals(3, ShearPinRecipeGate.TARGETS.size());
        assertEquals(SHEAR_PIN_CUTTING, ShearPinRecipeGate.TARGETS.get(0).recipeId());
        assertEquals(SHEAR_PIN, ShearPinRecipeGate.TARGETS.get(0).resultId());
        assertEquals(CUTTING_TYPE, ShearPinRecipeGate.TARGETS.get(0).recipeTypeId());
        assertEquals(OVERSTRESS_CLUTCH, ShearPinRecipeGate.TARGETS.get(1).recipeId());
        assertEquals(CLUTCH, ShearPinRecipeGate.TARGETS.get(1).resultId());
        assertNull(ShearPinRecipeGate.TARGETS.get(1).recipeTypeId());
        assertEquals(KINETIC_BRIDGE, ShearPinRecipeGate.TARGETS.get(2).recipeId());
        assertEquals(BRIDGE, ShearPinRecipeGate.TARGETS.get(2).resultId());
        assertNull(ShearPinRecipeGate.TARGETS.get(2).recipeTypeId());
    }

    /**
     * dimblend-experience 缺席时恒按默认 false（两个物品不可获得），且不触发反射告警：
     * 纯 JUnit 进程里 {@code ModList} 未初始化，走的正是「未加载」分支。
     */
    @Test
    void defaultsToDisabledWhenExperienceIsNotLoaded() {
        assertFalse(ShearPinRecipeGate.enabled());
    }
}
