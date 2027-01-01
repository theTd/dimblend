package dimblend.blocks.compat.rail;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextColor;
import net.minecraft.network.chat.contents.PlainTextContents;
import net.minecraft.network.chat.contents.TranslatableContents;

/**
 * 加压管道护目镜两行的排版自检（照 {@code dimblend-radio} 的 {@code JukeboxGoggleLayoutTest}
 * 与 {@code DumpFunnelLayoutTest} 的写法：只断言结构，不启动 Minecraft）。
 *
 * <ul>
 *   <li>行首 4 空格基线：Create {@code GoggleOverlayRenderer} 的 16×16 图标画在弹窗左上角，
 *       少一格就被图标盖住；</li>
 *   <li>流体行再缩进 2 格（共 6 空格）：对齐 Create 原生 label/value 两行惯例；</li>
 *   <li>首行必须挂可翻译键、流体行必须挂"流体名"这一层，且都必须是灰字；</li>
 *   <li><b>不允许出现容量/量</b>——护目镜只报流体类型（锁定口径）。</li>
 * </ul>
 */
class TrainTubeGoggleLayoutTest {

    @Test
    void gutterIsFourSpacesAndIndentIsTwo() {
        assertEquals(4, TrainTubeGoggleLayout.GUTTER.length(), "catnip forGoggles 默认字体下是 4 个空格（16px）");
        assertTrue(TrainTubeGoggleLayout.GUTTER.isBlank());
        assertFalse(TrainTubeGoggleLayout.GUTTER.contains("\t"), "必须是空格，制表符宽度随字体变");
        assertEquals(2, TrainTubeGoggleLayout.INDENT.length());
        assertTrue(TrainTubeGoggleLayout.INDENT.isBlank());
    }

    @Test
    void headerLineIsGutterPlusTheTranslatableHeader() {
        Component line = TrainTubeGoggleLayout.headerLine();

        assertTrue(line.getContents() instanceof PlainTextContents.LiteralContents, "首段必须是字面量缩进");
        assertEquals(TrainTubeGoggleLayout.GUTTER, ((PlainTextContents.LiteralContents) line.getContents()).text());
        assertEquals(1, line.getSiblings().size(), "缩进之后只能接一段可翻译文本");

        Component label = line.getSiblings().get(0);
        assertTrue(label.getContents() instanceof TranslatableContents);
        assertEquals(TrainTubeGoggleLayout.HEADER_KEY, ((TranslatableContents) label.getContents()).getKey());
        assertEquals(TextColor.fromLegacyFormat(ChatFormatting.GRAY), line.getStyle().getColor(), "首行必须是灰字");
    }

    @Test
    void fluidLineIsGutterPlusIndentPlusTheFluidName() {
        Component line = TrainTubeGoggleLayout.fluidLine(Component.literal("Water"));

        assertTrue(line.getContents() instanceof PlainTextContents.LiteralContents);
        assertEquals(TrainTubeGoggleLayout.GUTTER + TrainTubeGoggleLayout.INDENT,
                ((PlainTextContents.LiteralContents) line.getContents()).text(), "流体行前导 = 4 + 2 空格");
        assertEquals(1, line.getSiblings().size());

        Component name = line.getSiblings().get(0);
        assertTrue(name.getContents() instanceof PlainTextContents.LiteralContents);
        assertEquals("Water", ((PlainTextContents.LiteralContents) name.getContents()).text());
        assertEquals(TextColor.fromLegacyFormat(ChatFormatting.GRAY), name.getStyle().getColor(),
                "流体名与 Create 原生流体行同为灰字");
    }

    @Test
    void headerKeyPointsAtTheTrainTubeGogglesNamespace() {
        assertNotNull(TrainTubeGoggleLayout.HEADER_KEY);
        assertTrue(TrainTubeGoggleLayout.HEADER_KEY.startsWith("tooltip.dimblend_blocks.train_pressured_tube."),
                "语言键必须落在本方块自己的 tooltip 命名空间: " + TrainTubeGoggleLayout.HEADER_KEY);
        assertTrue(TrainTubeGoggleLayout.HEADER_KEY.endsWith(".goggles.header"));
    }

    @Test
    void climateVentSupplyLineShowsActiveTotalCapacityAndHighlightsRedOnlyWhenActiveExceedsCapacity() {
        Component ok = TrainTubeGoggleLayout.climateVentSupplyLine(2, 4, 4);
        assertEquals(TextColor.fromLegacyFormat(ChatFormatting.GRAY), ok.getStyle().getColor());
        TranslatableContents okTc = (TranslatableContents) ok.getSiblings().get(0).getContents();
        assertEquals(TrainTubeGoggleLayout.CLIMATE_VENT_SUPPLY_KEY, okTc.getKey());
        assertEquals(2, okTc.getArgs()[0]);
        assertEquals(4, okTc.getArgs()[1]);
        assertEquals(4, okTc.getArgs()[2]);

        // 总数 6 > 供应 4，但启动 4 <= 供应 4 → 仍为灰字
        Component totalOverOnly = TrainTubeGoggleLayout.climateVentSupplyLine(4, 6, 4);
        assertEquals(TextColor.fromLegacyFormat(ChatFormatting.GRAY), totalOverOnly.getStyle().getColor());
        TranslatableContents toTc = (TranslatableContents) totalOverOnly.getSiblings().get(0).getContents();
        assertEquals(4, toTc.getArgs()[0]);
        assertEquals(6, toTc.getArgs()[1]);
        assertEquals(4, toTc.getArgs()[2]);

        // 启动 5 > 供应 4 → 标红
        Component activeOverflow = TrainTubeGoggleLayout.climateVentSupplyLine(5, 6, 4);
        assertEquals(TextColor.fromLegacyFormat(ChatFormatting.RED), activeOverflow.getStyle().getColor());
        TranslatableContents ovTc = (TranslatableContents) activeOverflow.getSiblings().get(0).getContents();
        assertEquals(5, ovTc.getArgs()[0]);
        assertEquals(6, ovTc.getArgs()[1]);
        assertEquals(4, ovTc.getArgs()[2]);
    }
}
