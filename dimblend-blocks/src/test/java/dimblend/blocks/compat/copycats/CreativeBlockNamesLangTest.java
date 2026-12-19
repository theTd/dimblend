package dimblend.blocks.compat.copycats;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * 创造模式装饰方块改名自检（2026-12-20 批次 1220 / R1-U-8）。
 *
 * <p>需求：把 {@code creative_*}（创造模式伪装半砖 / 传动杆 / 齿轮 …）在创造模式里显示的
 * 名称改成「列车伪装半砖 / 列车传动杆 …」（zh_tw 对应「列車…」，en_us 对应「Train …」），
 * 只改显示名、不动注册 id。本测试锁死三语 11 条键的最终文案、三语键集合一致、
 * en_us 不含 CJK，且不再出现旧称「创造模式」。</p>
 */
class CreativeBlockNamesLangTest {

    private static final String LANG_ROOT = "assets/dimblend_blocks/lang/";

    /** 注册 id 后缀 → (zh_cn, zh_tw, en_us)。键一律是 {@code block.dimblend_blocks.<id>}。 */
    private static final Map<String, String[]> EXPECTED = new LinkedHashMap<>();

    static {
        EXPECTED.put("creative_copycat_slab", new String[] {"列车伪装半砖", "列車偽裝半磚", "Train Copycat Slab"});
        EXPECTED.put("creative_copycat_beam", new String[] {"列车伪装梁", "列車偽裝梁", "Train Copycat Beam"});
        EXPECTED.put("creative_copycat_panel", new String[] {"列车伪装板", "列車偽裝板", "Train Copycat Panel"});
        EXPECTED.put("creative_clean_copycat_slab",
                new String[] {"列车洁净伪装半砖", "列車潔淨偽裝半磚", "Train Clean Copycat Slab"});
        EXPECTED.put("creative_clean_copycat_panel",
                new String[] {"列车洁净伪装板", "列車潔淨偽裝板", "Train Clean Copycat Panel"});
        EXPECTED.put("creative_shaft", new String[] {"列车传动杆", "列車傳動桿", "Train Shaft"});
        EXPECTED.put("creative_cogwheel", new String[] {"列车齿轮", "列車齒輪", "Train Cogwheel"});
        EXPECTED.put("creative_andesite_encased_shaft",
                new String[] {"列车安山岩外壳传动杆", "列車安山岩外殼傳動桿", "Train Andesite Encased Shaft"});
        EXPECTED.put("creative_brass_encased_shaft",
                new String[] {"列车黄铜外壳传动杆", "列車黃銅外殼傳動桿", "Train Brass Encased Shaft"});
        EXPECTED.put("creative_andesite_encased_cogwheel",
                new String[] {"列车安山岩外壳齿轮", "列車安山岩外殼齒輪", "Train Andesite Encased Cogwheel"});
        EXPECTED.put("creative_brass_encased_cogwheel",
                new String[] {"列车黄铜外壳齿轮", "列車黃銅外殼齒輪", "Train Brass Encased Cogwheel"});
    }

    @Test
    void creativeBlockNamesSayTrainInAllThreeLocales() throws IOException {
        JsonObject zhCn = readLang("zh_cn");
        JsonObject zhTw = readLang("zh_tw");
        JsonObject enUs = readLang("en_us");
        assertEquals(11, EXPECTED.size(), "创造模式装饰方块 11 个注册 id 都要有显示名");
        for (Map.Entry<String, String[]> entry : EXPECTED.entrySet()) {
            String key = "block.dimblend_blocks." + entry.getKey();
            assertName(zhCn, key, entry.getValue()[0]);
            assertName(zhTw, key, entry.getValue()[1]);
            assertName(enUs, key, entry.getValue()[2]);
            assertFalse(entry.getValue()[0].contains("创造模式"), key + " 不得再出现旧称「创造模式」");
            assertFalse(entry.getValue()[1].contains("創造模式"), key + " 不得再出现旧称「創造模式」");
            assertFalse(containsCjk(entry.getValue()[2]), key + " 的英文名不得含中文");
        }
        // 「伪装梁」的「粱」是旧文案错字，必须已改正。
        assertFalse(zhCn.get("block.dimblend_blocks.creative_copycat_beam").getAsString().contains("粱"));
        assertFalse(zhTw.get("block.dimblend_blocks.creative_copycat_beam").getAsString().contains("粱"));
    }

    /** 三种语言的键集合必须完全一致（少一条键界面就显示原始翻译键）。 */
    @Test
    void threeLanguagesShareTheSameKeySet() throws IOException {
        JsonObject zhCn = readLang("zh_cn");
        JsonObject zhTw = readLang("zh_tw");
        JsonObject enUs = readLang("en_us");
        assertEquals(zhCn.keySet(), zhTw.keySet(), "zh_tw 与 zh_cn 的键集合不一致");
        assertEquals(zhCn.keySet(), enUs.keySet(), "en_us 与 zh_cn 的键集合不一致");
        for (String key : zhCn.keySet()) {
            String value = zhCn.get(key).getAsString();
            assertFalse(value.isBlank(), "zh_cn 的 " + key + " 是空串");
            assertFalse(zhTw.get(key).getAsString().isBlank(), "zh_tw 的 " + key + " 是空串");
            assertFalse(enUs.get(key).getAsString().isBlank(), "en_us 的 " + key + " 是空串");
        }
    }

    private static void assertName(JsonObject lang, String key, String expected) {
        assertTrue(lang.has(key), "缺少文案键: " + key);
        String actual = lang.get(key).getAsString();
        assertEquals(expected, actual, key + " 的文案不符");
    }

    private static JsonObject readLang(String locale) throws IOException {
        String path = LANG_ROOT + locale + ".json";
        try (InputStream in = CreativeBlockNamesLangTest.class.getClassLoader().getResourceAsStream(path)) {
            assertNotNull(in, "类路径资源缺失: " + path);
            return JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    private static boolean containsCjk(String text) {
        for (int index = 0; index < text.length(); index++) {
            Character.UnicodeScript script = Character.UnicodeScript.of(text.charAt(index));
            if (script == Character.UnicodeScript.HAN) {
                return true;
            }
        }
        return false;
    }
}