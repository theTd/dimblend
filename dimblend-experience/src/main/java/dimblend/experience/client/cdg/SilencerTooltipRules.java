package dimblend.experience.client.cdg;

/**
 * 柴油机消音器 Shift 概要第二行提示的纯规则（零 Minecraft / Create 依赖）。
 *
 * <p>Create 6.0.10 {@code ItemDescription#getTooltipTranslationKey(Item)} 会向物品描述键
 * 拼接 {@code ".tooltip"} 后缀再原样传给 {@code fillBuilder(Builder, String)}，
 * 后者在其后拼接 {@code ".summary"}；因此匹配键必须带 {@code ".tooltip"}。</p>
 */
public final class SilencerTooltipRules {

    public static final String SILENCER_TOOLTIP_KEY = "item.createdieselgenerators.engine_silencer.tooltip";
    public static final String EXTRA_SUMMARY_LANG_KEY = "item.dimblend_experience.engine_silencer.tooltip.summary_line2";

    public static boolean shouldAppendSummaryLine2(String translationKey) {
        return SILENCER_TOOLTIP_KEY.equals(translationKey);
    }

    private SilencerTooltipRules() {
    }
}
