package dimblend.craft.client;

import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.LanguageManager;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

import dimblend.craft.DimblendCraft;

/**
 * 把 {@code create_sabers} 光剑工具提示里的硬编码英文行替换成中文（2026-12-21，batch 1221）。
 *
 * <p>上游 {@code AnimatedSaberItem#appendHoverText} / {@code AnimatedDoubleSaberItem#appendHoverText}
 * 直接把英文写进 {@code Component.literal(...)} 与带颜色的 {@code Style} 片段，不经过翻译键，
 * 所以英文语言文件之外的任何语言都看不到译文。这里在 NeoForge 的 {@link ItemTooltipEvent}
 * （{@code ItemStack#getTooltipLines} 末尾、{@code appendHoverText} 之后触发，事件里的列表
 * 就是最终渲染的列表）里做后处理：只匹配上游的那几句原文，逐行换成
 * {@link HardcodedL10nRules} 的中文规则，并保留上游给各片段设的 {@link Style}
 * （普通/高亮两档颜色、效果名的红色、颜色行的 {@code #RRGGBB} 原色）。</p>
 *
 * <p>只在客户端（{@code Dist.CLIENT}）且客户端语言为中文（{@code zh*}）时改写；
 * 只处理描述键以 {@code item.create_sabers.} 开头的物品，不会误伤其它 mod 的同名文本。
 * 其它语言、其它物品、未识别的行一律原样返回。</p>
 */
@EventBusSubscriber(modid = DimblendCraft.MODID, value = Dist.CLIENT)
public final class SaberTooltipLocalizer {

    /** {@code create_sabers} 物品描述键前缀（{@code Item#getDescriptionId()}）。 */
    static final String SABER_ITEM_KEY_PREFIX = "item.create_sabers.";

    private SaberTooltipLocalizer() {
    }

    @SubscribeEvent
    public static void onItemTooltip(ItemTooltipEvent event) {
        ItemStack stack = event.getItemStack();
        if (!stack.getItem().getDescriptionId().startsWith(SABER_ITEM_KEY_PREFIX)) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null) {
            return;
        }
        LanguageManager languageManager = minecraft.getLanguageManager();
        if (languageManager == null || !HardcodedL10nRules.isChineseLocale(languageManager.getSelected())) {
            return;
        }
        localizeTooltip(event.getToolTip(), true);
    }

    /**
     * 就地改写工具提示列表里能识别的 create_sabers 硬编码行。
     *
     * @param chinese 当前是否为中文语言；{@code false} 时不改任何行
     */
    public static void localizeTooltip(List<Component> tooltip, boolean chinese) {
        if (!chinese || tooltip == null || tooltip.isEmpty()) {
            return;
        }
        for (int i = 0; i < tooltip.size(); i++) {
            Component localized = localizeLine(tooltip.get(i));
            if (localized != null) {
                tooltip.set(i, localized);
            }
        }
    }

    /** 返回译文行；不是已知硬编码行时返回 {@code null}（调用方保持原行不动）。 */
    static Component localizeLine(Component original) {
        if (original == null) {
            return null;
        }
        String plain = original.getString();

        String colorZh = HardcodedL10nRules.translateColorLine(plain);
        if (colorZh != null) {
            return rebuildColorLine(original, colorZh);
        }

        String literalZh = HardcodedL10nRules.translateLiteralLine(plain);
        if (literalZh != null && original.getSiblings().isEmpty()) {
            return Component.literal(literalZh).withStyle(original.getStyle());
        }

        if (HardcodedL10nRules.translateToggleLine(plain) != null) {
            return rebuildToggleLine(original);
        }
        if (HardcodedL10nRules.translateParryLine(plain) != null) {
            return rebuildParryLine(original);
        }
        String effectName = HardcodedL10nRules.extractSummaryEffectName(plain);
        if (effectName != null) {
            return rebuildSummaryLine(original, effectName);
        }
        return null;
    }

    /**
     * {@code §8Color: } + 自带 {@code TextColor} 的 {@code #RRGGBB} 子段：
     * 只替换前缀文本，右侧 hex 子段整段复制（含原色 Style）。
     */
    private static Component rebuildColorLine(Component original, String colorZh) {
        List<Component> siblings = original.getSiblings();
        MutableComponent result = Component.literal(HardcodedL10nRules.COLOR_PREFIX_ZH)
                .withStyle(original.getStyle());
        if (siblings.size() == 1
                && siblings.get(0).getString().equals("#" + original.getString().substring(
                        HardcodedL10nRules.COLOR_PREFIX_EN.length() + 1))) {
            result.append(siblings.get(0).copy());
            return result;
        }
        // 结构不符预期（例如上游把整行合成一个字面量）时退回整行字面量，至少给出译文。
        return Component.literal(colorZh).withStyle(original.getStyle());
    }

    /**
     * {@code GENERAL(" Turn the Saber ") + HIGHLIGHT("On/Off")} →
     * {@code GENERAL(" ") + HIGHLIGHT("开关光剑")}，保留高亮片的样式。
     */
    private static Component rebuildToggleLine(Component original) {
        List<Component> siblings = original.getSiblings();
        Style generalStyle = original.getStyle();
        Style highlightStyle = siblings.isEmpty() ? generalStyle : siblings.get(0).getStyle();
        return Component.literal(HardcodedL10nRules.TOGGLE_ZH_GAP).withStyle(generalStyle)
                .append(Component.literal(HardcodedL10nRules.TOGGLE_ZH_HIGHLIGHT).withStyle(highlightStyle));
    }

    /**
     * {@code GENERAL("") + HIGHLIGHT("Parry") + GENERAL(" incoming hits")} →
     * {@code HIGHLIGHT("格挡") + GENERAL(" 来袭攻击")}，保留高亮片的样式。
     */
    private static Component rebuildParryLine(Component original) {
        List<Component> siblings = original.getSiblings();
        Style generalStyle = siblings.size() >= 2 ? siblings.get(1).getStyle() : original.getStyle();
        Style highlightStyle = siblings.size() >= 2 ? siblings.get(0).getStyle() : generalStyle;
        return Component.literal(HardcodedL10nRules.PARRY_ZH_HIGHLIGHT).withStyle(highlightStyle)
                .append(Component.literal(HardcodedL10nRules.PARRY_ZH_TAIL).withStyle(generalStyle));
    }

    /**
     * {@code When / a mob is / hit / with this weapon, it receives the / <effect> /  effect}
     * 六段拼接行 → 中文整句：普通/高亮两档沿用原样式，效果名仍用原红色 Style。
     */
    private static Component rebuildSummaryLine(Component original, String effectName) {
        List<Component> siblings = original.getSiblings();
        Style generalStyle;
        Style highlightStyle;
        Style effectStyle;
        if (siblings.size() == 5) {
            // 上游固定结构：a mob is(GENERAL), hit(HIGHLIGHT), with this weapon...(GENERAL), effect(RED), effect(GENERAL)
            generalStyle = siblings.get(0).getStyle();
            highlightStyle = siblings.get(1).getStyle();
            effectStyle = siblings.get(3).getStyle();
        } else {
            generalStyle = original.getStyle();
            highlightStyle = generalStyle;
            effectStyle = !siblings.isEmpty() ? siblings.get(siblings.size() - 1).getStyle() : generalStyle;
        }
        MutableComponent result = Component.literal(HardcodedL10nRules.SUMMARY_ZH_LEAD).withStyle(generalStyle);
        result.append(Component.literal(HardcodedL10nRules.SUMMARY_ZH_HIGHLIGHT).withStyle(highlightStyle));
        result.append(Component.literal(HardcodedL10nRules.SUMMARY_ZH_MID).withStyle(generalStyle));
        result.append(Component.literal(HardcodedL10nRules.translateEffectNameOrKeep(effectName)).withStyle(effectStyle));
        result.append(Component.literal(HardcodedL10nRules.SUMMARY_ZH_TAIL).withStyle(generalStyle));
        return result;
    }
}