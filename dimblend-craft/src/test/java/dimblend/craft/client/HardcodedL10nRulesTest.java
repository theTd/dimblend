package dimblend.craft.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * {@link HardcodedL10nRules} 的逐行规则测试（2026-12-21，batch 1221）。
 *
 * <p>英文原文逐字来自 {@code create_sabers-1.21.1+2.0.1.jar} 的
 * {@code AnimatedSaberItem} / {@code AnimatedDoubleSaberItem} / {@code SaberTier$1} / {@code SaberTier$3}
 * 常量池，以及 {@code disenchanting_table-merged-1.21.1-5.0.2.jar} 的
 * {@code DisenchantingMenuScreen} 常量池；每条都必须有对应中文，且不得误伤不相关文本。</p>
 */
class HardcodedL10nRulesTest {

    @Test
    void chineseLocaleDetection() {
        assertTrue(HardcodedL10nRules.isChineseLocale("zh_cn"));
        assertTrue(HardcodedL10nRules.isChineseLocale("zh_tw"));
        assertTrue(HardcodedL10nRules.isChineseLocale("zh_hk"));
        assertTrue(HardcodedL10nRules.isChineseLocale("ZH_CN"));
        assertFalse(HardcodedL10nRules.isChineseLocale("en_us"));
        assertFalse(HardcodedL10nRules.isChineseLocale("ja_jp"));
        assertFalse(HardcodedL10nRules.isChineseLocale(""));
        assertFalse(HardcodedL10nRules.isChineseLocale(null));
    }

    @Test
    void everyHardcodedSaberLiteralLineHasChinese() {
        assertEquals("§8按住 [§7Shift§8] 查看概要",
                HardcodedL10nRules.translateLiteralLine("§8Hold [§7Shift§8] for Summary"));
        assertEquals("§8按住 [§fShift§8] 查看概要",
                HardcodedL10nRules.translateLiteralLine("§8Hold [§fShift§8] for Summary"));
        assertEquals("§8按住 [§7Ctrl§8] 查看操作",
                HardcodedL10nRules.translateLiteralLine("§8Hold [§7Ctrl§8] for Controls"));
        assertEquals("§8按住 [§fCtrl§8] 查看操作",
                HardcodedL10nRules.translateLiteralLine("§8Hold [§fCtrl§8] for Controls"));
        assertEquals("§7潜行时右键",
                HardcodedL10nRules.translateLiteralLine("§7R-Click while Sneaking"));
        assertEquals("§7右键",
                HardcodedL10nRules.translateLiteralLine("§7R-Click"));
    }

    @Test
    void colorLinePreservesHexVerbatim() {
        assertEquals("§8颜色：#12AB34", HardcodedL10nRules.translateColorLine("§8Color: #12AB34"));
        assertEquals("§8颜色：#000000", HardcodedL10nRules.translateColorLine("§8Color: #000000"));
        assertEquals("§8颜色：#abcdef", HardcodedL10nRules.translateColorLine("§8Color: #abcdef"));
        // 后缀必须正好是 6 位十六进制，且前缀一字不差
        assertNull(HardcodedL10nRules.translateColorLine("§8Color: #12AB3"));
        assertNull(HardcodedL10nRules.translateColorLine("§8Color: #12AB345"));
        assertNull(HardcodedL10nRules.translateColorLine("§8Color: #12AB3G"));
        assertNull(HardcodedL10nRules.translateColorLine("§8Color: 12AB34"));
        assertNull(HardcodedL10nRules.translateColorLine("§8Color: "));
        assertNull(HardcodedL10nRules.translateColorLine(null));
    }

    @Test
    void toggleAndParryLinesTranslateWholeLine() {
        assertEquals(" 开关光剑", HardcodedL10nRules.translateToggleLine(" Turn the Saber On/Off"));
        assertEquals("格挡 来袭攻击", HardcodedL10nRules.translateParryLine("Parry incoming hits"));
        assertNull(HardcodedL10nRules.translateToggleLine("Turn the Saber On/Off"));
        assertNull(HardcodedL10nRules.translateParryLine("Parry"));
        assertNull(HardcodedL10nRules.translateToggleLine("§7R-Click"));
        assertNull(HardcodedL10nRules.translateParryLine("§7R-Click while Sneaking"));
    }

    @Test
    void effectNamesMatchLangOverrides() {
        assertEquals("黄铜反胃", HardcodedL10nRules.translateEffectName("Brass Nausea"));
        assertEquals("锌屑飞散", HardcodedL10nRules.translateEffectName("Scattered Zinc"));
        assertNull(HardcodedL10nRules.translateEffectName("Missing Effect"));
        assertNull(HardcodedL10nRules.translateEffectName(null));
        assertEquals("Missing Effect", HardcodedL10nRules.translateEffectNameOrKeep("Missing Effect"));
        assertEquals("黄铜反胃", HardcodedL10nRules.translateEffectNameOrKeep("Brass Nausea"));
    }

    @Test
    void effectSummaryLineTranslatesWithBothKnownEffects() {
        assertEquals("Brass Nausea",
                HardcodedL10nRules.extractSummaryEffectName(
                        "When a mob is hit with this weapon, it receives the Brass Nausea effect"));
        assertEquals("当生物被此武器击中时，会获得 黄铜反胃 效果",
                HardcodedL10nRules.translateEffectSummary(
                        "When a mob is hit with this weapon, it receives the Brass Nausea effect"));
        assertEquals("当生物被此武器击中时，会获得 锌屑飞散 效果",
                HardcodedL10nRules.translateEffectSummary(
                        "When a mob is hit with this weapon, it receives the Scattered Zinc effect"));
        // 未知效果名保留原名，句框仍为中文
        assertEquals("当生物被此武器击中时，会获得 Mystery Aura 效果",
                HardcodedL10nRules.translateEffectSummary(
                        "When a mob is hit with this weapon, it receives the Mystery Aura effect"));
    }

    @Test
    void effectSummaryRejectsOtherSentences() {
        assertNull(HardcodedL10nRules.extractSummaryEffectName(null));
        assertNull(HardcodedL10nRules.extractSummaryEffectName(""));
        assertNull(HardcodedL10nRules.extractSummaryEffectName(
                "When a mob is hit with this weapon, it receives the effect"));
        assertNull(HardcodedL10nRules.extractSummaryEffectName(
                "When a mob is hit with this weapon, it receives the Brass Nausea effect."));
        assertNull(HardcodedL10nRules.extractSummaryEffectName(
                "Something hits with this weapon, it receives the Brass Nausea effect"));
        assertNull(HardcodedL10nRules.translateEffectSummary("§7R-Click while Sneaking"));
    }

    @Test
    void unrelatedLinesPassThroughUnchanged() {
        assertNull(HardcodedL10nRules.translateLiteralLine(null));
        assertNull(HardcodedL10nRules.translateLiteralLine(""));
        assertNull(HardcodedL10nRules.translateLiteralLine("§7When in Main Hand:"));
        assertNull(HardcodedL10nRules.translateLiteralLine("Insufficient Experience!"));
        assertNull(HardcodedL10nRules.translateLiteralLine("§8Hold [§7Alt§8] for Summary"));
        assertNull(HardcodedL10nRules.translateLiteralLine("§8Color: "));
    }

    @Test
    void disenchantingTableStringsAreExact() {
        assertEquals("Insufficient Experience!", HardcodedL10nRules.INSUFFICIENT_EXPERIENCE_EN);
        assertEquals("经验不足！", HardcodedL10nRules.INSUFFICIENT_EXPERIENCE_ZH);
    }
}