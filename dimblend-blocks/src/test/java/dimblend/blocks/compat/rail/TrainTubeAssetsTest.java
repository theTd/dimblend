package dimblend.blocks.compat.rail;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * 加压管道的文案自检（三语齐、五行 tooltip、护目镜首行、24 格上限）。
 *
 * <p>这些内容只在 {@code resources} 里，单测之外没有任何东西能发现"中文改了繁体没改"或
 * "数改了文案没改"——而它们正是玩家唯一能看到的机制说明。用 Gson 直接读类路径上的三份
 * lang（与 {@code DumpFunnelAssetsTest} 同一条路）。</p>
 */
class TrainTubeAssetsTest {

    private static final String LANG_ROOT = "assets/dimblend_blocks/lang/";
    private static final String TOOLTIP_PREFIX = "block.dimblend_blocks.train_pressured_tube.tooltip.";

    /** 五行 tooltip 的 zh_cn 原文（锁定口径，2026-11-29）。 */
    private static final String[] EXPECTED_ZH_CN = {
            "需通过高压水泵泵入/泵出液体",
            "可用扳手右键端点管道，以连接直接挂接的相邻车厢",
            "通入加压液体时请不要移动管道",
            "需先铺设好后再通入加压的流体",
            "通入两种流体会损坏管道并清空预存流体",
    };

    @Test
    void everyLocaleCarriesTheFiveTooltipLines() {
        for (String locale : new String[] {"zh_cn", "zh_tw", "en_us"}) {
            JsonObject lang = readLang(locale);
            for (int index = 1; index <= 5; index++) {
                String key = TOOLTIP_PREFIX + index;
                assertTrue(lang.has(key), locale + " 缺少 " + key);
                String text = lang.get(key).getAsString();
                assertFalse(text.isBlank(), locale + " 的 " + key + " 是空串");
            }
            // 第 6 行起不再有内容（总数恰好 5 行，避免"追加成 6 行"这种串位）
            assertFalse(lang.has(TOOLTIP_PREFIX + "6"), locale + " 不该存在第 6 行 tooltip");
        }
    }

    /**
     * zh_cn 的前两行保持 2026-11-25 的原样、后三行是 2026-11-29 追加的机制说明；
     * 其中第 4 行过去的输入法误带空格「铺设 好」必须已修掉。
     */
    @Test
    void zhCnKeepsTheOldTwoLinesAndAppendsThreeMechanicLines() {
        JsonObject zhCn = readLang("zh_cn");
        List<String> actual = new ArrayList<>();
        for (int index = 1; index <= 5; index++) {
            actual.add(zhCn.get(TOOLTIP_PREFIX + index).getAsString());
        }
        assertEquals(List.of(EXPECTED_ZH_CN), actual, "zh_cn 的五行 tooltip 必须逐字一致");
        for (String line : actual) {
            assertFalse(line.contains("铺设 好"), "「铺设 好」里的空格是输入法误带，必须是「铺设好」");
        }
    }

    /** 繁体 / 英文必须是真正的对应文案，不能把简体或中文原样抄进 en_us。 */
    @Test
    void otherLocalesAreActuallyTranslated() {
        JsonObject zhCn = readLang("zh_cn");
        JsonObject zhTw = readLang("zh_tw");
        JsonObject enUs = readLang("en_us");
        for (int index = 1; index <= 5; index++) {
            String key = TOOLTIP_PREFIX + index;
            String simplified = zhCn.get(key).getAsString();
            String traditional = zhTw.get(key).getAsString();
            String english = enUs.get(key).getAsString();
            assertFalse(traditional.equals(simplified),
                    "zh_tw 的 " + key + " 与简体完全相同，说明没做转换: " + simplified);
            assertFalse(containsCjk(english), "en_us 的 " + key + " 仍然是中文: " + english);
            assertTrue(containsCjk(traditional), "zh_tw 的 " + key + " 应该是中文: " + traditional);
        }
    }

    /** 护目镜首行：三语齐，且以冒号收尾（Create 的 label 惯例）。 */
    @Test
    void gogglesHeaderExistsInAllLocales() {
        for (String locale : new String[] {"zh_cn", "zh_tw", "en_us"}) {
            JsonObject lang = readLang(locale);
            assertTrue(lang.has(TrainTubeGoggleLayout.HEADER_KEY), locale + " 缺少护目镜首行");
            String header = lang.get(TrainTubeGoggleLayout.HEADER_KEY).getAsString();
            assertTrue(header.endsWith("：") || header.endsWith(":"),
                    locale + " 的护目镜首行应以冒号收尾: " + header);
        }
    }

    /** 跨车厢距离上限改成 24 之后，拒绝提示必须同步（否则玩家照着 16 格去连）。 */
    @Test
    void tooFarMessageMatchesTheTwentyFourBlockLimit() {
        for (String locale : new String[] {"zh_cn", "zh_tw", "en_us"}) {
            JsonObject lang = readLang(locale);
            String key = "dimblend_blocks.train_pressured_tube.link.too_far";
            assertTrue(lang.has(key), locale + " 缺少 " + key);
            String text = lang.get(key).getAsString();
            assertTrue(text.contains("24"), locale + " 的距离文案没跟着改成 24: " + text);
            assertFalse(text.contains("16"), locale + " 的距离文案还留着 16: " + text);
        }
        assertEquals(24, TrainTubeNetworkMath.MAX_LINK_DISTANCE);
    }

    // ------------------------------------------------------------------ 工具

    private static boolean containsCjk(String text) {
        for (int index = 0; index < text.length(); index++) {
            if (Character.UnicodeScript.of(text.charAt(index)) == Character.UnicodeScript.HAN) {
                return true;
            }
        }
        return false;
    }

    private static JsonObject readLang(String locale) {
        String path = LANG_ROOT + locale + ".json";
        try (InputStream in = TrainTubeAssetsTest.class.getClassLoader().getResourceAsStream(path)) {
            if (in == null) {
                throw new AssertionError("类路径 lang 缺失: " + path);
            }
            JsonElement parsed = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            return parsed.getAsJsonObject();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
