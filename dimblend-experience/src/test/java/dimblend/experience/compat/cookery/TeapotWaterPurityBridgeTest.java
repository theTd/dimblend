package dimblend.experience.compat.cookery;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.junit.jupiter.api.Test;

/**
 * Item 3（空茶壶右键水装水继承水质）落盘与提示判定的纯规则：
 * <ul>
 *   <li>{@link TeapotWaterPurityBridge#writeScoopedPurity} / {@link TeapotWaterPurityBridge#readItemWaterPurity}
 *       在 {@code BLOCK_ENTITY_DATA} tag 里的读写与回退；</li>
 *   <li>{@link TeapotWaterPurityBridge#shouldFailUseBeforeScoop}：{@code Status != 0}
 *       （烹煮中/已完成）的茶壶物品必须在拾取水方块之前失败，不能白拿世界水源；</li>
 *   <li>{@link TeapotWaterPurityBridge#shouldShowInheritedPurityInHover}：仅
 *       {@code Status == 0} 且 {@code TeaFluidId == minecraft:water} 时物品悬浮提示才追加
 *       {@code 水 - 肮脏/生水/泉水/纯净}。</li>
 * </ul>
 */
class TeapotWaterPurityBridgeTest {

    private static final String WATER_ID = "minecraft:water";

    @Test
    void writeScoopedPurityStoresClampedWaterPurity() {
        CompoundTag tag = new CompoundTag();
        for (int purity = 0; purity <= 3; purity++) {
            TeapotWaterPurityBridge.writeScoopedPurity(tag, true, purity);
            assertTrue(tag.contains(TeapotWaterBoilingRules.TAG_WATER_PURITY));
            assertEquals(purity, tag.getInt(TeapotWaterBoilingRules.TAG_WATER_PURITY));
            assertEquals(purity, TeapotWaterPurityBridge.readItemWaterPurity(tag));
        }
        TeapotWaterPurityBridge.writeScoopedPurity(tag, true, -5);
        assertEquals(TeapotWaterBoilingRules.PURITY_DIRTY, TeapotWaterPurityBridge.readItemWaterPurity(tag));
        TeapotWaterPurityBridge.writeScoopedPurity(tag, true, 9);
        assertEquals(TeapotWaterBoilingRules.PURITY_PURIFIED, TeapotWaterPurityBridge.readItemWaterPurity(tag));
    }

    @Test
    void writeScoopedPurityRemovesStalePurityForNonWaterFluids() {
        CompoundTag tag = new CompoundTag();
        TeapotWaterPurityBridge.writeScoopedPurity(tag, true, 2);
        assertTrue(tag.contains(TeapotWaterBoilingRules.TAG_WATER_PURITY));

        TeapotWaterPurityBridge.writeScoopedPurity(tag, false, 2);
        assertFalse(tag.contains(TeapotWaterBoilingRules.TAG_WATER_PURITY));
        assertEquals(TeapotWaterBoilingRules.PURITY_DIRTY, TeapotWaterPurityBridge.readItemWaterPurity(tag));
    }

    @Test
    void nullTagIsSafeAndMissingPurityFallsBackToDirty() {
        TeapotWaterPurityBridge.writeScoopedPurity(null, true, 2);
        assertEquals(TeapotWaterBoilingRules.PURITY_DIRTY, TeapotWaterPurityBridge.readItemWaterPurity(null));
        assertEquals(TeapotWaterBoilingRules.PURITY_DIRTY,
                TeapotWaterPurityBridge.readItemWaterPurity(new CompoundTag()));
        CompoundTag storedNegative = new CompoundTag();
        storedNegative.putInt(TeapotWaterBoilingRules.TAG_WATER_PURITY, -1);
        assertEquals(TeapotWaterBoilingRules.PURITY_DIRTY,
                TeapotWaterPurityBridge.readItemWaterPurity(storedNegative));
    }

    @Test
    void nonZeroStatusFailsUseBeforeWorldScoop() {
        assertFalse(TeapotWaterPurityBridge.shouldFailUseBeforeScoop(null), "无 BE 数据的空壶可正常舀水");
        assertFalse(TeapotWaterPurityBridge.shouldFailUseBeforeScoop(new CompoundTag()), "缺省 Status=0");
        assertFalse(TeapotWaterPurityBridge.shouldFailUseBeforeScoop(tagWithStatus(0)), "空闲状态可舀水");
        assertTrue(TeapotWaterPurityBridge.shouldFailUseBeforeScoop(tagWithStatus(1)), "烹煮中不得白拿水源");
        assertTrue(TeapotWaterPurityBridge.shouldFailUseBeforeScoop(tagWithStatus(2)), "已完成不得白拿水源");
    }

    @Test
    void inheritedPurityHoverOnlyForIdleWaterTeapot() {
        assertFalse(TeapotWaterPurityBridge.shouldShowInheritedPurityInHover(null));
        assertFalse(TeapotWaterPurityBridge.shouldShowInheritedPurityInHover(new CompoundTag()), "无 TeaFluidId");

        CompoundTag idleWater = waterTag(0, 1);
        assertTrue(TeapotWaterPurityBridge.shouldShowInheritedPurityInHover(idleWater));
        CompoundTag idleWaterNoPurity = waterTag(0, null);
        assertTrue(TeapotWaterPurityBridge.shouldShowInheritedPurityInHover(idleWaterNoPurity),
                "旧存档/缺省纯度仍按 Status=0 + water 显示（回退 肮脏）");

        assertFalse(TeapotWaterPurityBridge.shouldShowInheritedPurityInHover(waterTag(1, 1)),
                "烹煮中不显示");
        assertFalse(TeapotWaterPurityBridge.shouldShowInheritedPurityInHover(waterTag(2, 1)),
                "已完成（结果行）不显示水纯度");

        CompoundTag idleMilk = new CompoundTag();
        idleMilk.putInt("Status", 0);
        idleMilk.putString("TeaFluidId", "minecraft:milk");
        assertFalse(TeapotWaterPurityBridge.shouldShowInheritedPurityInHover(idleMilk), "非水流体不加纯度");
    }

    @Test
    void hoverTextShowsWaterDashPurityMatchingStoredPurity() {
        String[] expectedPurityKeys = {
                "tooltip.dimblend_experience.teapot.purity.0",
                "tooltip.dimblend_experience.teapot.purity.1",
                "tooltip.dimblend_experience.teapot.purity.2",
                "tooltip.dimblend_experience.teapot.purity.3"
        };
        Component waterName = Component.translatable("fluid_type.minecraft.water");
        for (int purity = 0; purity <= 3; purity++) {
            CompoundTag tag = waterTag(0, purity);
            int stored = TeapotWaterPurityBridge.readItemWaterPurity(tag);
            Component hover = TeapotFloatingTextRules.hoverFluidWithPurity(waterName, stored);
            TranslatableContents contents = (TranslatableContents) hover.getContents();
            assertEquals(TeapotFloatingTextRules.ITEM_FLUID_WITH_PURITY_KEY, contents.getKey());
            assertEquals(waterName, contents.getArgs()[0]);
            assertEquals(expectedPurityKeys[purity],
                    ((TranslatableContents) ((Component) contents.getArgs()[1]).getContents()).getKey());
        }
        // 缺省纯度 → 肮脏
        CompoundTag legacyWater = waterTag(0, null);
        Component hover = TeapotFloatingTextRules.hoverFluidWithPurity(
                waterName, TeapotWaterPurityBridge.readItemWaterPurity(legacyWater));
        Object[] args = ((TranslatableContents) hover.getContents()).getArgs();
        assertEquals(expectedPurityKeys[0],
                ((TranslatableContents) ((Component) args[1]).getContents()).getKey());
    }

    @Test
    void scoopScopeStillDefaultsAndClampsToDirty() {
        assertEquals(TeapotWaterBoilingRules.PURITY_DIRTY, TeapotWaterPurityBridge.currentScoopPurityOrDefault());
        TeapotWaterPurityBridge.withinScoopPurity(-1, () -> {
            assertEquals(TeapotWaterBoilingRules.PURITY_DIRTY, TeapotWaterPurityBridge.currentScoopPurityOrDefault());
            return true;
        });
        TeapotWaterPurityBridge.withinScoopPurity(9, () -> {
            assertEquals(TeapotWaterBoilingRules.PURITY_PURIFIED,
                    TeapotWaterPurityBridge.currentScoopPurityOrDefault());
            return true;
        });
    }

    private static CompoundTag tagWithStatus(int status) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("Status", status);
        return tag;
    }

    private static CompoundTag waterTag(int status, Integer purity) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("Status", status);
        tag.putString("TeaFluidId", WATER_ID);
        if (purity != null) {
            tag.putInt(TeapotWaterBoilingRules.TAG_WATER_PURITY, purity);
        }
        return tag;
    }
}