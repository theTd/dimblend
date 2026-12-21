package dimblend.craft.client;

import java.util.Locale;

/**
 * 第三方 mod 硬编码英文文案的中文规则表（2026-12-21，batch 1221）。
 *
 * <p>两个上游 mod 的用户可见文本没有走翻译键，只能由客户端在显示层改写：</p>
 *
 * <ul>
 *   <li>{@code create_sabers-1.21.1+2.0.1.jar} 的
 *       {@code AnimatedSaberItem#appendHoverText} 与
 *       {@code AnimatedDoubleSaberItem#appendHoverText}：工具提示里的
 *       {@code §8Hold [§7Shift§8] for Summary}、{@code §8Hold [§fShift§8] for Summary}、
 *       {@code §8Hold [§7Ctrl§8] for Controls}、{@code §8Hold [§fCtrl§8] for Controls}、
 *       {@code §7R-Click while Sneaking}、{@code §7R-Click}、{@code §8Color: }，
 *       以及三段带样式的拼接行
 *       （{@code " Turn the Saber "}+{@code On/Off}、{@code Parry}+{@code " incoming hits"}、
 *       {@code When }+{@code a mob is }+{@code hit }+{@code with this weapon, it receives the }+
 *       {@code <效果名>}+{@code " effect"}）与
 *       {@code SaberTier} 匿名类里写死的效果名 {@code Brass Nausea} / {@code Scattered Zinc}。</li>
 *   <li>{@code disenchanting_table-merged-1.21.1-5.0.2.jar} 的
 *       {@code DisenchantingMenuScreen#renderBg}：{@code Component.literal("Insufficient Experience!")}。</li>
 * </ul>
 *
 * <p>本类是纯字符串规则，不引用任何 Minecraft 类型，单测直接覆盖每条原文与译文。
 * 英文原文逐字取自两个 jar 的常量池（含首尾空格与 {@code §} 旧式格式码），
 * 改规则前先对照上游字节码。</p>
 */
public final class HardcodedL10nRules {

    private HardcodedL10nRules() {
    }

    // ---- disenchanting_table: DisenchantingMenuScreen#renderBg ----
    public static final String INSUFFICIENT_EXPERIENCE_EN = "Insufficient Experience!";
    public static final String INSUFFICIENT_EXPERIENCE_ZH = "经验不足！";

    // ---- create_sabers 字面量行 ----
    public static final String HOLD_SHIFT_SUMMARY_GRAY_EN = "§8Hold [§7Shift§8] for Summary";
    public static final String HOLD_SHIFT_SUMMARY_WHITE_EN = "§8Hold [§fShift§8] for Summary";
    public static final String HOLD_CTRL_CONTROLS_GRAY_EN = "§8Hold [§7Ctrl§8] for Controls";
    public static final String HOLD_CTRL_CONTROLS_WHITE_EN = "§8Hold [§fCtrl§8] for Controls";
    public static final String R_CLICK_SNEAKING_EN = "§7R-Click while Sneaking";
    public static final String R_CLICK_EN = "§7R-Click";

    public static final String HOLD_SHIFT_SUMMARY_GRAY_ZH = "§8按住 [§7Shift§8] 查看概要";
    public static final String HOLD_SHIFT_SUMMARY_WHITE_ZH = "§8按住 [§fShift§8] 查看概要";
    public static final String HOLD_CTRL_CONTROLS_GRAY_ZH = "§8按住 [§7Ctrl§8] 查看操作";
    public static final String HOLD_CTRL_CONTROLS_WHITE_ZH = "§8按住 [§fCtrl§8] 查看操作";
    public static final String R_CLICK_SNEAKING_ZH = "§7潜行时右键";
    public static final String R_CLICK_ZH = "§7右键";

    // ---- create_sabers 颜色行：§8Color: #RRGGBB ----
    public static final String COLOR_PREFIX_EN = "§8Color: ";
    public static final String COLOR_PREFIX_ZH = "§8颜色：";

    // ---- create_sabers 开关行：" Turn the Saber " + "On/Off" ----
    public static final String TOGGLE_LINE_EN = " Turn the Saber On/Off";
    public static final String TOGGLE_ZH_GAP = " ";
    public static final String TOGGLE_ZH_HIGHLIGHT = "开关光剑";
    public static final String TOGGLE_LINE_ZH = TOGGLE_ZH_GAP + TOGGLE_ZH_HIGHLIGHT;

    // ---- create_sabers 格挡行："Parry" + " incoming hits" ----
    public static final String PARRY_LINE_EN = "Parry incoming hits";
    public static final String PARRY_ZH_HIGHLIGHT = "格挡";
    public static final String PARRY_ZH_TAIL = " 来袭攻击";
    public static final String PARRY_LINE_ZH = PARRY_ZH_HIGHLIGHT + PARRY_ZH_TAIL;

    // ---- create_sabers 效果总结行 ----
    /** 上游四段前缀的拼接结果（"When " + "a mob is " + "hit " + "with this weapon, it receives the "）。 */
    public static final String SUMMARY_PREFIX_EN = "When a mob is hit with this weapon, it receives the ";
    public static final String SUMMARY_SUFFIX_EN = " effect";
    public static final String SUMMARY_ZH_LEAD = "当生物被此武器";
    public static final String SUMMARY_ZH_HIGHLIGHT = "击中";
    public static final String SUMMARY_ZH_MID = "时，会获得 ";
    public static final String SUMMARY_ZH_TAIL = " 效果";

    // ---- create_sabers 硬编码效果名（与 zh_cn.json 的 effect.create_sabers.* 译名一致） ----
    public static final String EFFECT_BRASS_NAUSEA_EN = "Brass Nausea";
    public static final String EFFECT_BRASS_NAUSEA_ZH = "黄铜反胃";
    public static final String EFFECT_SCATTERED_ZINC_EN = "Scattered Zinc";
    public static final String EFFECT_SCATTERED_ZINC_ZH = "锌屑飞散";

    /** 当前客户端语言是否为中文（{@code zh_cn} / {@code zh_tw} / 其它以 {@code zh} 开头的代码）。 */
    public static boolean isChineseLocale(String selectedCode) {
        return selectedCode != null && selectedCode.toLowerCase(Locale.ROOT).startsWith("zh");
    }

    /**
     * 整行字面量的译文；不在表内返回 {@code null}（调用方保持原样）。
     * 颜色行另见 {@link #translateColorLine(String)}。
     */
    public static String translateLiteralLine(String text) {
        if (text == null) {
            return null;
        }
        return switch (text) {
            case HOLD_SHIFT_SUMMARY_GRAY_EN -> HOLD_SHIFT_SUMMARY_GRAY_ZH;
            case HOLD_SHIFT_SUMMARY_WHITE_EN -> HOLD_SHIFT_SUMMARY_WHITE_ZH;
            case HOLD_CTRL_CONTROLS_GRAY_EN -> HOLD_CTRL_CONTROLS_GRAY_ZH;
            case HOLD_CTRL_CONTROLS_WHITE_EN -> HOLD_CTRL_CONTROLS_WHITE_ZH;
            case R_CLICK_SNEAKING_EN -> R_CLICK_SNEAKING_ZH;
            case R_CLICK_EN -> R_CLICK_ZH;
            default -> null;
        };
    }

    /** {@code §8Color: #RRGGBB} → {@code §8颜色：#RRGGBB}；其它返回 {@code null}。 */
    public static String translateColorLine(String plainText) {
        if (plainText == null || !plainText.startsWith(COLOR_PREFIX_EN + "#")) {
            return null;
        }
        String hex = plainText.substring(COLOR_PREFIX_EN.length() + 1);
        if (hex.length() != 6 || !isHex(hex)) {
            return null;
        }
        return COLOR_PREFIX_ZH + "#" + hex;
    }

    private static boolean isHex(String text) {
        for (int i = 0; i < text.length(); i++) {
            if (Character.digit(text.charAt(i), 16) < 0) {
                return false;
            }
        }
        return true;
    }

    /** 硬编码效果名 → 中文；未知效果名返回 {@code null}。 */
    public static String translateEffectName(String englishName) {
        if (englishName == null) {
            return null;
        }
        return switch (englishName) {
            case EFFECT_BRASS_NAUSEA_EN -> EFFECT_BRASS_NAUSEA_ZH;
            case EFFECT_SCATTERED_ZINC_EN -> EFFECT_SCATTERED_ZINC_ZH;
            default -> null;
        };
    }

    /** 硬编码效果名 → 中文；未知效果名原样返回（句框仍译为中文）。 */
    public static String translateEffectNameOrKeep(String englishName) {
        String translated = translateEffectName(englishName);
        return translated != null ? translated : englishName;
    }

    /** 开关行的整行译文；不是该行返回 {@code null}。 */
    public static String translateToggleLine(String plainText) {
        return TOGGLE_LINE_EN.equals(plainText) ? TOGGLE_LINE_ZH : null;
    }

    /** 格挡行的整行译文；不是该行返回 {@code null}。 */
    public static String translateParryLine(String plainText) {
        return PARRY_LINE_EN.equals(plainText) ? PARRY_LINE_ZH : null;
    }

    /** 从效果总结行里取出英文效果名；不是该行返回 {@code null}。 */
    public static String extractSummaryEffectName(String plainText) {
        if (plainText == null
                || !plainText.startsWith(SUMMARY_PREFIX_EN)
                || !plainText.endsWith(SUMMARY_SUFFIX_EN)) {
            return null;
        }
        int start = SUMMARY_PREFIX_EN.length();
        int end = plainText.length() - SUMMARY_SUFFIX_EN.length();
        return end > start ? plainText.substring(start, end) : null;
    }

    /** 效果总结行的整行译文（{@code 当生物被此武器击中时，会获得 <effect> 效果}）；不是该行返回 {@code null}。 */
    public static String translateEffectSummary(String plainText) {
        String effectName = extractSummaryEffectName(plainText);
        if (effectName == null) {
            return null;
        }
        return SUMMARY_ZH_LEAD + SUMMARY_ZH_HIGHLIGHT + SUMMARY_ZH_MID
                + translateEffectNameOrKeep(effectName) + SUMMARY_ZH_TAIL;
    }
}