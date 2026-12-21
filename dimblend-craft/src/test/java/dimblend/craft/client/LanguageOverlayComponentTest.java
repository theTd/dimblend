package dimblend.craft.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.Map;

import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import org.junit.jupiter.api.Test;

/**
 * 组件翻译路径的覆盖层验证（2026-12-21，batch 1221）。
 *
 * <p>回应「create_sabers / disenchanting_table 物品名在游戏里仍是英文」：两个 mod 的物品名都是
 * 标准可翻译键（{@code item.create_sabers.*}、{@code block.disenchanting_table.disenchanting_table}、
 * {@code itemGroup.disenchantingTable}），{@link OverlayLanguage} 装上覆盖表后
 * {@code Component.translatable(key)}（原版物品名渲染走的就是这条路）会返回中文。
 * 之前看不到中文是因为玩家端旧 jar（{@code dimblend_craft-0.3.0.jar}）的 zh_cn 覆盖表只有 197 条、
 * 没有这两个 mod 的键；本测试同时验证「表里有键 → 组件翻译就是中文」「表里无键 → 回落底层英文」。</p>
 */
class LanguageOverlayComponentTest {

    /** 模拟 ClientLanguage 合并 en_us 后的底层英文表。 */
    private static final class FakeEnglishLanguage extends Language {
        private final Map<String, String> data;

        FakeEnglishLanguage(Map<String, String> data) {
            this.data = data;
        }

        @Override
        public String getOrDefault(String key, String defaultValue) {
            return data.getOrDefault(key, defaultValue);
        }

        @Override
        public boolean has(String id) {
            return data.containsKey(id);
        }

        @Override
        public boolean isDefaultRightToLeft() {
            return false;
        }

        @Override
        public FormattedCharSequence getVisualOrder(FormattedText text) {
            return FormattedCharSequence.forward(text.getString(), Style.EMPTY);
        }

        @Override
        public Map<String, String> getLanguageData() {
            return data;
        }
    }

    private static FakeEnglishLanguage englishBase() {
        Map<String, String> data = new LinkedHashMap<>();
        data.put("item.create_sabers.brass_saber", "Brass Saber");
        data.put("item.create_sabers.zinc_saber", "Zinc Saber");
        data.put("item.create_sabers.copper_saber", "Copper Saber");
        data.put("item.create_sabers.double_brass_saber", "Double Brass Saber");
        data.put("item.create_sabers.kyber_crystal", "Kyber Crystal");
        data.put("item.create_sabers.saber_engine", "Saber Engine");
        data.put("block.disenchanting_table.disenchanting_table", "Dis-Enchanting Table");
        data.put("itemGroup.disenchantingTable", "Dis-Enchanting Table");
        data.put("item.minecraft.apple", "Apple");
        return new FakeEnglishLanguage(data);
    }

    @Test
    void chineseOverlayTranslatesItemNamesThroughComponentTranslatable() {
        Map<String, String> zhCn = LanguageOverrides.forLanguage("zh_cn");
        OverlayLanguage overlay = new OverlayLanguage(englishBase(), zhCn);
        Language previous = Language.getInstance();
        try {
            Language.inject(overlay);

            assertEquals("黄铜光剑", Component.translatable("item.create_sabers.brass_saber").getString());
            assertEquals("锌光剑", Component.translatable("item.create_sabers.zinc_saber").getString());
            assertEquals("铜光剑", Component.translatable("item.create_sabers.copper_saber").getString());
            assertEquals("双刃黄铜光剑", Component.translatable("item.create_sabers.double_brass_saber").getString());
            assertEquals("凯伯水晶", Component.translatable("item.create_sabers.kyber_crystal").getString());
            assertEquals("光剑引擎", Component.translatable("item.create_sabers.saber_engine").getString());
            assertEquals("魔咒拆解台",
                    Component.translatable("block.disenchanting_table.disenchanting_table").getString());
            assertEquals("魔咒拆解台", Component.translatable("itemGroup.disenchantingTable").getString());
            // 未被覆盖的键继续走底层表，不被覆盖层吞掉
            assertEquals("Apple", Component.translatable("item.minecraft.apple").getString());
        } finally {
            Language.inject(previous);
        }
    }

    @Test
    void overlayReturnsNullComponentForOverriddenKeysSoTranslatableUsesValue() {
        OverlayLanguage overlay = new OverlayLanguage(englishBase(), LanguageOverrides.forLanguage("zh_cn"));
        // 覆盖值是普通字符串：组件查询必须落到 getOrDefault，不能被底层/旧组件盖住
        assertNull(overlay.getComponent("item.create_sabers.brass_saber"));
        assertNull(overlay.getComponent("block.disenchanting_table.disenchanting_table"));
        assertEquals("黄铜光剑", overlay.getOrDefault("item.create_sabers.brass_saber", "fallback"));
        assertTrue(overlay.has("item.create_sabers.brass_saber"));
        // 未覆盖键沿用底层组件查询（FakeEnglishLanguage 不提供组件 → null）与数据
        assertNull(overlay.getComponent("item.minecraft.apple"));
        assertEquals("Apple", overlay.getOrDefault("item.minecraft.apple", "fallback"));
    }

    @Test
    void englishOverlayKeepsEnglishItemNamesFromBase() {
        Map<String, String> enUs = LanguageOverrides.forLanguage("en_us");
        // en_us 覆盖表未单列这两个 mod 的键（物品名由底层英文表给出），覆盖层只透传底层
        assertFalse(enUs.containsKey("item.create_sabers.brass_saber"));
        assertFalse(enUs.containsKey("block.disenchanting_table.disenchanting_table"));
        assertFalse(enUs.containsKey("itemGroup.disenchantingTable"));
        OverlayLanguage overlay = new OverlayLanguage(englishBase(), enUs);
        Language previous = Language.getInstance();
        try {
            Language.inject(overlay);
            assertEquals("Brass Saber", Component.translatable("item.create_sabers.brass_saber").getString());
            assertEquals("Dis-Enchanting Table",
                    Component.translatable("block.disenchanting_table.disenchanting_table").getString());
        } finally {
            Language.inject(previous);
        }
    }
}