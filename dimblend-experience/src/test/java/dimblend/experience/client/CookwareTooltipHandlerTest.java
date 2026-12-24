package dimblend.experience.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/**
 * 蒸笼描述行（{@code tooltip.dimblend_experience.steamer.campfire_water}）的文案锁定：
 * {@link CookwareTooltipHandler#STEAMER_DESCRIPTION_FALLBACK} 必须与 zh_cn 的 lang 值逐字一致，
 * 三语（zh_cn / zh_tw / en_us）同键齐备且按 UTF-8 读出不带乱码（替换符 / 问号化）。
 *
 * <p>只读类常量与 classpath 上的 lang 资源，不触发事件总线或注册表 bootstrap。</p>
 */
class CookwareTooltipHandlerTest {

    private static final String KEY = "tooltip.dimblend_experience.steamer.campfire_water";
    private static final String ZH_CN = "篝火+汤锅+水 点火加燃料开蒸";
    private static final String ZH_TW = "篝火+湯鍋+水 點火加燃料開蒸";
    private static final String EN_US = "Campfire + stockpot + water: light it, add fuel, and steam";

    @Test
    void fallbackMatchesZhCnAndKeyIsStable() {
        assertEquals(KEY, CookwareTooltipHandler.STEAMER_DESCRIPTION_KEY);
        assertEquals(ZH_CN, CookwareTooltipHandler.STEAMER_DESCRIPTION_FALLBACK);
        assertEquals("kaleidoscope_cookery", CookwareTooltipHandler.STEAMER_ID.getNamespace());
        assertEquals("steamer", CookwareTooltipHandler.STEAMER_ID.getPath());
    }

    @Test
    void threeLocalesCarryTheExactNewCopyWithoutMojibake() throws IOException {
        assertLangValue("zh_cn", ZH_CN);
        assertLangValue("zh_tw", ZH_TW);
        assertLangValue("en_us", EN_US);
    }

    private static void assertLangValue(String locale, String expected) throws IOException {
        String path = "/assets/dimblend_experience/lang/" + locale + ".json";
        JsonObject lang;
        try (InputStream stream = CookwareTooltipHandlerTest.class.getResourceAsStream(path)) {
            assertNotNull(stream, "资源不存在：" + path);
            lang = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
        }
        assertTrue(lang.has(KEY), locale + ".json 缺少 " + KEY);
        String actual = lang.get(KEY).getAsString();
        assertEquals(expected, actual, locale + ".json 的 " + KEY + " 文案不符");
        // UTF-8 读坏了通常会出现 U+FFFD 替换符；另外禁止全角问号占位
        assertFalse(actual.indexOf('\uFFFD') >= 0, locale + ".json 的 " + KEY + " 含 U+FFFD（编码损坏）");
        assertFalse(actual.isBlank(), locale + ".json 的 " + KEY + " 不得为空");
    }
}