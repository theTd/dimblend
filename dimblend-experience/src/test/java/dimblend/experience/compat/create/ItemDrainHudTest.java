package dimblend.experience.compat.create;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.junit.jupiter.api.Test;

/**
 * 分液池「蒸发中」显示判定（Audit Default #8：红色“蒸发中（7×7）”）。
 *
 * <p>格式化测试传入配置值，无需加载 Config 副本。</p>
 */
class ItemDrainHudTest {

    @Test
    void evaporatingNeedsWaterUncoveredNetherSwitchAndRate() {
        assertTrue(ItemDrainHud.shouldShowEvaporating(500, true, false, true, 1));
        assertFalse(ItemDrainHud.shouldShowEvaporating(0, true, false, true, 1), "空池不显示蒸发");
        assertFalse(ItemDrainHud.shouldShowEvaporating(500, false, false, true, 1), "主世界只是灌溉");
        assertFalse(ItemDrainHud.shouldShowEvaporating(500, true, true, true, 1), "遮挡停止蒸发");
        assertFalse(ItemDrainHud.shouldShowEvaporating(500, true, false, false, 1), "关蒸发开关");
        assertFalse(ItemDrainHud.shouldShowEvaporating(500, true, false, true, 0), "速率 0 = 不蒸发");
    }

    @Test
    void legacySnapshotNeverEvaporates() {
        assertFalse(ItemDrainHud.Snapshot.of(1500, 30).evaporating());
    }

    @Test
    void snapshotCarriesCoverageDiameter() {
        ItemDrainHud.Snapshot snapshot = new ItemDrainHud.Snapshot(700, -1, true, false, 7);
        assertTrue(snapshot.evaporating());
        assertEquals(7, snapshot.coverageDiameter());
        assertEquals(700, snapshot.waterMb());
        assertEquals(-1, snapshot.boostTicksLeft());
    }

    @Test
    void netherCoverReplacesRedEvaporationWithYellowObstructed() {
        List<Component> uncovered = linesFor(true, false, -1);
        assertEquals(1, uncovered.size());
        assertLine(uncovered.getFirst(), "evaporating", ChatFormatting.RED);

        List<Component> covered = linesFor(true, true, -1);
        assertEquals(1, covered.size());
        assertLine(covered.getFirst(), "obstructed", ChatFormatting.YELLOW);
    }

    @Test
    void coverOutsideNetherReplacesIrrigatingAndHidesOutstandingCountdown() {
        List<Component> uncovered = linesFor(false, false, 30);
        assertEquals(2, uncovered.size());
        assertLine(uncovered.get(0), "irrigating", ChatFormatting.GREEN);
        assertLine(uncovered.get(1), "next_boost", ChatFormatting.AQUA);

        List<Component> covered = linesFor(false, true, 30);
        assertEquals(1, covered.size());
        assertLine(covered.getFirst(), "obstructed", ChatFormatting.YELLOW);
    }

    private static List<Component> linesFor(boolean nether, boolean obstructed, long countdown) {
        boolean evaporating = ItemDrainHud.shouldShowEvaporating(700, nether, obstructed, true, 1);
        return ItemDrainHud.hudLines(new ItemDrainHud.Snapshot(700, countdown, evaporating, obstructed, 7),
                true, true, 200);
    }

    private static void assertLine(Component line, String key, ChatFormatting color) {
        assertEquals("hud.dimblend_experience.item_drain." + key, ((TranslatableContents) line.getContents()).getKey());
        assertEquals(color.getColor().intValue(), line.getStyle().getColor().getValue());
    }
}
