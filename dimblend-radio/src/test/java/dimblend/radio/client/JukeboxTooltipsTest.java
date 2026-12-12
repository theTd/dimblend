package dimblend.radio.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextColor;
import net.minecraft.network.chat.contents.TranslatableContents;

/**
 * 唱片机 4 行物品描述（2026-12-12 批次 W3）：键序、双语齐全与灰字样式。
 *
 * <p>只碰纯客户端表现层：{@code Component.translatable} 构造期不解析翻译（分解推迟到渲染，
 * {@code TranslatableContents#decompose}），故本测试不需要 {@code Bootstrap}／语言资源即可跑。</p>
 */
class JukeboxTooltipsTest {

    /** 四行文案锁定（zh / en 逐字取自需求）：顺序即 tooltip 里的显示顺序。 */
    private static final Map<String, String[]> COPY = new LinkedHashMap<>();

    static {
        COPY.put("tooltip.dimblend_radio.jukebox.vanilla", new String[] {
                "无信号时 为常规唱片机", "Acts as a normal jukebox without redstone signal"});
        COPY.put("tooltip.dimblend_radio.jukebox.station", new String[] {
                "顶部通入红石信号变为电台 信号强度选台",
                "Top redstone signal turns it into a radio (strength picks station)"});
        COPY.put("tooltip.dimblend_radio.jukebox.volume", new String[] {
                "侧面信号强度调节音量", "Side redstone signal strength adjusts volume"});
        COPY.put("tooltip.dimblend_radio.jukebox.settings", new String[] {
                "空手右键打开配置", "Right-click with empty hand to open settings"});
    }

    @Test
    void fourLinesInTheDocumentedOrder() {
        assertEquals(4, JukeboxTooltips.KEYS.size());
        assertEquals(List.copyOf(COPY.keySet()), JukeboxTooltips.KEYS,
                "行序：①无信号常规 ②顶部选台 ③侧面音量 ④空手配置");
    }

    @Test
    void everyLineIsGrayAndTranslatableWithItsKey() {
        List<Component> lines = JukeboxTooltips.lines();
        assertEquals(JukeboxTooltips.KEYS.size(), lines.size());
        TextColor gray = TextColor.fromLegacyFormat(ChatFormatting.GRAY);
        for (int i = 0; i < lines.size(); i++) {
            Component line = lines.get(i);
            assertEquals(gray, line.getStyle().getColor(), "第 " + (i + 1) + " 行必须是灰字");
            assertTrue(line.getContents() instanceof TranslatableContents,
                    "第 " + (i + 1) + " 行必须是可翻译键而不是硬编码字面量");
            assertEquals(JukeboxTooltips.KEYS.get(i), ((TranslatableContents) line.getContents()).getKey());
        }
    }

    @Test
    void bothLanguagesCarryEveryLine() throws Exception {
        Map<String, String> zh = lang("zh_cn");
        Map<String, String> en = lang("en_us");
        assertEquals(en.keySet(), zh.keySet(), "zh_cn 与 en_us 的键集必须一致");
        COPY.forEach((key, copy) -> {
            assertEquals(copy[0], zh.get(key), key + "（zh_cn）");
            assertEquals(copy[1], en.get(key), key + "（en_us）");
        });
    }

    private static Map<String, String> lang(String code) throws Exception {
        String path = "assets/dimblend_radio/lang/" + code + ".json";
        String text;
        try (InputStream in = JukeboxTooltipsTest.class.getClassLoader().getResourceAsStream(path)) {
            assertNotNull(in, "缺少语言文件：" + path);
            text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        JsonObject json = JsonParser.parseString(text).getAsJsonObject();
        Map<String, String> table = new LinkedHashMap<>();
        json.entrySet().forEach(entry -> table.put(entry.getKey(), entry.getValue().getAsString()));
        return table;
    }
}
