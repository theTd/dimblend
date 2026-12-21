package dimblend.craft.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import org.junit.jupiter.api.Test;

/**
 * {@link SaberTooltipLocalizer} 的组件树测试（2026-12-21，batch 1221）。
 *
 * <p>按 {@code create_sabers-1.21.1+2.0.1.jar} 字节码还原
 * {@code AnimatedSaberItem#appendHoverText} 生成的每一行组件（含上游两档配色
 * {@code GENERAL_STYLE=13079883} / {@code HIGHLIGHT_STYLE=15653496}、效果名
 * {@code ChatFormatting.RED}、颜色行 {@code TextColor.fromRgb}），验证：
 * 每条英文都换成了中文，且原样式（含 {@code #RRGGBB} 原色与效果名红色）原样保留。</p>
 */
class SaberTooltipLocalizerTest {

    /** 上游 GENERAL_STYLE = TextColor.fromRgb(13079883)。 */
    private static final Style GENERAL = Style.EMPTY.withColor(TextColor.fromRgb(13079883));
    /** 上游 HIGHLIGHT_STYLE = TextColor.fromRgb(15653496)。 */
    private static final Style HIGHLIGHT = Style.EMPTY.withColor(TextColor.fromRgb(15653496));
    /** 上游效果名样式 = Style.EMPTY.withColor(ChatFormatting.RED)。 */
    private static final Style EFFECT_RED = Style.EMPTY.withColor(ChatFormatting.RED);

    // ---- 以下工厂方法逐行镜像上游字节码结构 ----

    private static Component colorLine(int rgb) {
        String hex = String.format(java.util.Locale.ROOT, "#%06X", rgb);
        return Component.literal("§8Color: ")
                .append(Component.literal(hex)
                        .withStyle(Style.EMPTY.withColor(TextColor.fromRgb(rgb))));
    }

    private static Component toggleControlLine() {
        return Component.literal(" Turn the Saber ").withStyle(GENERAL)
                .append(Component.literal("On/Off").withStyle(HIGHLIGHT));
    }

    private static Component parryControlLine() {
        return Component.literal("").withStyle(GENERAL)
                .append(Component.literal("Parry").withStyle(HIGHLIGHT))
                .append(Component.literal(" incoming hits").withStyle(GENERAL));
    }

    private static Component effectSummaryLine(String effectName) {
        return Component.literal("When ").withStyle(HIGHLIGHT)
                .append(Component.literal("a mob is ").withStyle(GENERAL))
                .append(Component.literal("hit ").withStyle(HIGHLIGHT))
                .append(Component.literal("with this weapon, it receives the ").withStyle(GENERAL))
                .append(Component.literal(effectName).withStyle(EFFECT_RED))
                .append(Component.literal(" effect").withStyle(GENERAL));
    }

    private static List<Component> upstreamTooltip(String summaryEffect) {
        List<Component> tooltip = new ArrayList<>();
        tooltip.add(Component.literal("§8Hold [§7Shift§8] for Summary"));
        tooltip.add(Component.literal("§8Hold [§7Ctrl§8] for Controls"));
        tooltip.add(colorLine(0x12AB34));
        tooltip.add(Component.literal("§7R-Click while Sneaking"));
        tooltip.add(toggleControlLine());
        tooltip.add(Component.literal("§7R-Click"));
        tooltip.add(parryControlLine());
        if (summaryEffect != null) {
            tooltip.add(effectSummaryLine(summaryEffect));
        }
        tooltip.add(Component.literal("§7When in Main Hand:"));
        return tooltip;
    }

    @Test
    void chineseLocalizesEveryUpstreamLineAndKeepsStyles() {
        List<Component> tooltip = upstreamTooltip("Brass Nausea");
        int sizeBefore = tooltip.size();
        Component untouched = tooltip.get(tooltip.size() - 1);

        SaberTooltipLocalizer.localizeTooltip(tooltip, true);

        assertEquals(sizeBefore, tooltip.size(), "行数不应变化");
        assertEquals("§8按住 [§7Shift§8] 查看概要", tooltip.get(0).getString());
        assertEquals("§8按住 [§7Ctrl§8] 查看操作", tooltip.get(1).getString());
        assertEquals("§8颜色：#12AB34", tooltip.get(2).getString());
        assertEquals("§7潜行时右键", tooltip.get(3).getString());
        assertEquals(" 开关光剑", tooltip.get(4).getString());
        assertEquals("§7右键", tooltip.get(5).getString());
        assertEquals("格挡 来袭攻击", tooltip.get(6).getString());
        assertEquals("当生物被此武器击中时，会获得 黄铜反胃 效果", tooltip.get(7).getString());
        assertSame(untouched, tooltip.get(8), "无关行必须原样保留（同一实例）");

        // 颜色行：前缀换成中文，右侧 #RRGGBB 子段保留原样式与原文
        Component color = tooltip.get(2);
        assertEquals(Style.EMPTY, color.getStyle());
        assertEquals(1, color.getSiblings().size());
        Component hex = color.getSiblings().get(0);
        assertEquals("#12AB34", hex.getString());
        assertEquals(0x12AB34, hex.getStyle().getColor().getValue());

        // 开关行：高亮片样式保留
        Component toggle = tooltip.get(4);
        assertEquals(GENERAL, toggle.getStyle());
        assertEquals(1, toggle.getSiblings().size());
        assertEquals("开关光剑", toggle.getSiblings().get(0).getString());
        assertEquals(HIGHLIGHT, toggle.getSiblings().get(0).getStyle());

        // 格挡行：高亮片样式保留
        Component parry = tooltip.get(6);
        assertEquals(HIGHLIGHT, parry.getStyle());
        assertEquals(1, parry.getSiblings().size());
        assertEquals(" 来袭攻击", parry.getSiblings().get(0).getString());
        assertEquals(GENERAL, parry.getSiblings().get(0).getStyle());

        // 效果总结行：普通/高亮两档 + 效果名红色全部保留
        Component summary = tooltip.get(7);
        assertEquals(GENERAL, summary.getStyle());
        List<Component> parts = summary.getSiblings();
        assertEquals(4, parts.size());
        assertEquals("击中", parts.get(0).getString());
        assertEquals(HIGHLIGHT, parts.get(0).getStyle());
        assertEquals("时，会获得 ", parts.get(1).getString());
        assertEquals(GENERAL, parts.get(1).getStyle());
        assertEquals("黄铜反胃", parts.get(2).getString());
        assertEquals(EFFECT_RED, parts.get(2).getStyle());
        assertEquals(" 效果", parts.get(3).getString());
        assertEquals(GENERAL, parts.get(3).getStyle());
    }

    @Test
    void whiteHighlightHoldVariantsAlsoTranslate() {
        List<Component> tooltip = new ArrayList<>(List.of(
                Component.literal("§8Hold [§fShift§8] for Summary"),
                Component.literal("§8Hold [§fCtrl§8] for Controls"),
                Component.literal("§8Hold [§fShift§8] for Summary"),
                Component.literal("§8Hold [§7Ctrl§8] for Controls")));

        SaberTooltipLocalizer.localizeTooltip(tooltip, true);

        assertEquals("§8按住 [§fShift§8] 查看概要", tooltip.get(0).getString());
        assertEquals("§8按住 [§fCtrl§8] 查看操作", tooltip.get(1).getString());
        assertEquals("§8按住 [§fShift§8] 查看概要", tooltip.get(2).getString());
        assertEquals("§8按住 [§7Ctrl§8] 查看操作", tooltip.get(3).getString());
    }

    @Test
    void zincSummaryAndUnknownEffectKeepRedStyleAndChineseFrame() {
        List<Component> zinc = upstreamTooltip("Scattered Zinc");
        SaberTooltipLocalizer.localizeTooltip(zinc, true);
        Component zincSummary = zinc.get(7);
        assertEquals("当生物被此武器击中时，会获得 锌屑飞散 效果", zincSummary.getString());
        assertEquals(EFFECT_RED, zincSummary.getSiblings().get(2).getStyle());

        List<Component> unknown = upstreamTooltip("Mystery Aura");
        SaberTooltipLocalizer.localizeTooltip(unknown, true);
        Component unknownSummary = unknown.get(7);
        assertEquals("当生物被此武器击中时，会获得 Mystery Aura 效果", unknownSummary.getString());
        assertEquals("Mystery Aura", unknownSummary.getSiblings().get(2).getString());
        assertEquals(EFFECT_RED, unknownSummary.getSiblings().get(2).getStyle());
    }

    @Test
    void englishModeLeavesEverythingUntouched() {
        List<Component> tooltip = upstreamTooltip("Brass Nausea");
        List<Component> snapshot = new ArrayList<>(tooltip);
        List<String> texts = snapshot.stream().map(Component::getString).toList();

        SaberTooltipLocalizer.localizeTooltip(tooltip, false);

        assertEquals(texts, tooltip.stream().map(Component::getString).toList());
        for (int i = 0; i < snapshot.size(); i++) {
            assertSame(snapshot.get(i), tooltip.get(i), "非中文语言不得替换任何行");
        }
    }

    @Test
    void secondPassIsIdempotent() {
        List<Component> tooltip = upstreamTooltip("Brass Nausea");
        SaberTooltipLocalizer.localizeTooltip(tooltip, true);
        List<Component> afterFirst = new ArrayList<>(tooltip);
        List<String> texts = afterFirst.stream().map(Component::getString).toList();

        SaberTooltipLocalizer.localizeTooltip(tooltip, true);

        assertEquals(texts, tooltip.stream().map(Component::getString).toList());
        for (int i = 0; i < afterFirst.size(); i++) {
            assertSame(afterFirst.get(i), tooltip.get(i), "第二遍不应再次改写");
        }
    }

    @Test
    void unrelatedAndTranslatableLinesAreNotTouched() {
        Component translatable = Component.translatable("item.create_sabers.brass_saber");
        Component nearMiss = Component.literal("§8Hold [§7Shift§8] for Summary!");
        Component plainText = Component.literal("When a mob is hit with this weapon, it receives the Brass Nausea effect.");
        List<Component> tooltip = new ArrayList<>(List.of(translatable, nearMiss, plainText));

        SaberTooltipLocalizer.localizeTooltip(tooltip, true);

        assertSame(translatable, tooltip.get(0));
        assertSame(nearMiss, tooltip.get(1));
        assertSame(plainText, tooltip.get(2));
    }

    @Test
    void flattenedColorLiteralStillGetsChinesePrefix() {
        // 结构不符（整行一个字面量）时的兜底：仍给出中文，而不是丢译
        List<Component> tooltip = new ArrayList<>();
        tooltip.add(Component.literal("§8Color: #AABBCC"));
        SaberTooltipLocalizer.localizeTooltip(tooltip, true);
        assertEquals("§8颜色：#AABBCC", tooltip.get(0).getString());
    }

    @Test
    void singleLineReplacementPreservesRootStyle() {
        // 单行替换（纯字面量、无 siblings）：新 Component.literal 必须继承原行根 Style。
        Style rootStyle = Style.EMPTY.withItalic(true).withColor(TextColor.fromRgb(0x123456));
        List<Component> tooltip = new ArrayList<>();
        tooltip.add(Component.literal("§7R-Click while Sneaking").withStyle(rootStyle));
        tooltip.add(Component.literal("§7R-Click").withStyle(rootStyle));

        SaberTooltipLocalizer.localizeTooltip(tooltip, true);

        assertEquals("§7潜行时右键", tooltip.get(0).getString());
        assertEquals(rootStyle, tooltip.get(0).getStyle(), "单行替换必须保留原根样式（斜体 + 颜色）");
        assertTrue(tooltip.get(0).getSiblings().isEmpty());
        assertEquals("§7右键", tooltip.get(1).getString());
        assertEquals(rootStyle, tooltip.get(1).getStyle());
    }

    @Test
    void flattenedColorLiteralFallbackPreservesRootStyle() {
        // 颜色行兜底（整行单个字面量）：同样必须保留原行根 Style。
        Style rootStyle = Style.EMPTY.withItalic(true).withColor(TextColor.fromRgb(0x654321));
        List<Component> tooltip = new ArrayList<>();
        tooltip.add(Component.literal("§8Color: #AABBCC").withStyle(rootStyle));

        SaberTooltipLocalizer.localizeTooltip(tooltip, true);

        assertEquals("§8颜色：#AABBCC", tooltip.get(0).getString());
        assertEquals(rootStyle, tooltip.get(0).getStyle(), "颜色行纯字面量回退必须保留原根样式");
        assertTrue(tooltip.get(0).getSiblings().isEmpty());
    }

    @Test
    void nullAndEmptyInputsAreSafe() {
        SaberTooltipLocalizer.localizeTooltip(null, true);
        List<Component> empty = new ArrayList<>();
        SaberTooltipLocalizer.localizeTooltip(empty, true);
        assertTrue(empty.isEmpty());

        List<Component> withNull = new ArrayList<>();
        withNull.add(null);
        withNull.add(Component.literal("§7R-Click"));
        SaberTooltipLocalizer.localizeTooltip(withNull, true);
        assertEquals("§7右键", withNull.get(1).getString());

        // 原文行替换成新实例，不是原地改字符串
        MutableComponent original = Component.literal("§7R-Click while Sneaking");
        List<Component> single = new ArrayList<>(List.of(original));
        SaberTooltipLocalizer.localizeTooltip(single, true);
        assertNotSame(original, single.get(0));
    }
}