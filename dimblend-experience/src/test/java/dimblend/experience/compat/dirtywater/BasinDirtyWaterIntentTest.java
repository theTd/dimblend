package dimblend.experience.compat.dirtywater;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.experience.compat.dirtywater.BasinDirtyWaterIntent.Intent;
import dimblend.experience.compat.dirtywater.BasinDirtyWaterIntent.ItemKind;
import dimblend.experience.compat.dirtywater.BrewingWaterPurity.State;
import org.junit.jupiter.api.Test;

/**
 * 工作盆脏水意图的纯函数单测。
 *
 * <p>用户拍板的 {@code purity0_basin_default_block}：空盆（无过滤槽、无物品）默认拒显式 0 水，
 * 让管路在输出端堵塞；药水酿造<b>不再</b>无条件放行脏水——显式 0 也拒，1/2/3 与
 * untagged-after-boundary 走 {@link BasinDirtyWaterIntent#allowsWater} 的矩阵。
 * 非食物工业配方仍是脏水的唯一去处。</p>
 */
class BasinDirtyWaterIntentTest {

    @Test
    void emptyUnfilteredBasinBlocksDirtyWater() {
        Intent intent = BasinDirtyWaterIntent.resolve(true, ItemKind.OTHER, true, false, false);
        assertSame(Intent.EMPTY, intent);
        assertFalse(BasinDirtyWaterIntent.allowsDirtyWater(intent));
    }

    @Test
    void unfilteredBasinWithPotionNoLongerAllowsExplicitDirtyWater() {
        Intent intent = BasinDirtyWaterIntent.resolve(true, ItemKind.OTHER, false, true, false);
        assertSame(Intent.POTION_BREWING, intent);
        assertFalse(BasinDirtyWaterIntent.allowsDirtyWater(intent),
                "explicit purity 0 must be rejected on the potion path");
        assertFalse(BasinDirtyWaterIntent.allowsWater(State.DIRTY, intent));
        assertFalse(BasinDirtyWaterIntent.allowsWater(State.INVALID, intent));
        assertTrue(BasinDirtyWaterIntent.allowsWater(State.VALID, intent));
        assertTrue(BasinDirtyWaterIntent.allowsWater(State.UNTAGGED, intent),
                "untagged-after-boundary water must keep the potion/filling compat window open");
    }

    @Test
    void unfilteredBasinWithFoodBlocksDirtyWater() {
        Intent intent = BasinDirtyWaterIntent.resolve(true, ItemKind.OTHER, false, false, true);
        assertSame(Intent.FOOD_PREP, intent);
        assertFalse(BasinDirtyWaterIntent.allowsDirtyWater(intent));
        assertFalse(BasinDirtyWaterIntent.allowsWater(State.DIRTY, intent));
        assertFalse(BasinDirtyWaterIntent.allowsWater(State.INVALID, intent));
        assertFalse(BasinDirtyWaterIntent.allowsWater(State.UNTAGGED, intent),
                "food prep keeps rejecting unclassified water");
        assertTrue(BasinDirtyWaterIntent.allowsWater(State.VALID, intent));
    }

    @Test
    void unfilteredBasinWithIndustrialItemsAllowsDirtyWater() {
        Intent intent = BasinDirtyWaterIntent.resolve(true, ItemKind.OTHER, false, false, false);
        assertSame(Intent.INDUSTRIAL, intent);
        assertTrue(BasinDirtyWaterIntent.allowsDirtyWater(intent));
        assertTrue(BasinDirtyWaterIntent.allowsWater(State.DIRTY, intent));
        assertTrue(BasinDirtyWaterIntent.allowsWater(State.INVALID, intent));
        assertTrue(BasinDirtyWaterIntent.allowsWater(State.UNTAGGED, intent));
        assertTrue(BasinDirtyWaterIntent.allowsWater(State.VALID, intent));
    }

    @Test
    void emptyBasinKeepsTheUntaggedCompatWindow() {
        Intent intent = BasinDirtyWaterIntent.resolve(true, ItemKind.OTHER, true, false, false);
        assertSame(Intent.EMPTY, intent);
        assertTrue(BasinDirtyWaterIntent.allowsWater(State.UNTAGGED, intent),
                "untagged-after-boundary water must be able to wait in an empty basin");
        assertTrue(BasinDirtyWaterIntent.allowsWater(State.VALID, intent));
        assertFalse(BasinDirtyWaterIntent.allowsWater(State.DIRTY, intent));
        assertFalse(BasinDirtyWaterIntent.allowsWater(State.INVALID, intent));
    }

    @Test
    void nonWaterIsNeverGated() {
        for (Intent intent : Intent.values()) {
            assertTrue(BasinDirtyWaterIntent.allowsWater(State.NOT_WATER, intent), intent.name());
        }
    }

    @Test
    void combinedPotionAndFoodPrefersPotionBrewing() {
        Intent intent = BasinDirtyWaterIntent.resolve(true, ItemKind.OTHER, false, true, true);
        assertSame(Intent.POTION_BREWING, intent);
        assertFalse(BasinDirtyWaterIntent.allowsDirtyWater(intent));
    }

    @Test
    void filterOverridesBasinContents() {
        assertSame(Intent.POTION_BREWING,
                BasinDirtyWaterIntent.resolve(false, ItemKind.POTION, false, false, true));
        assertSame(Intent.FOOD_PREP,
                BasinDirtyWaterIntent.resolve(false, ItemKind.FOOD, false, true, false));
        assertSame(Intent.INDUSTRIAL,
                BasinDirtyWaterIntent.resolve(false, ItemKind.OTHER, true, false, false));

        assertFalse(BasinDirtyWaterIntent.allowsDirtyWater(Intent.POTION_BREWING));
        assertTrue(BasinDirtyWaterIntent.allowsDirtyWater(Intent.INDUSTRIAL));
        assertFalse(BasinDirtyWaterIntent.allowsDirtyWater(Intent.FOOD_PREP));
    }
}
