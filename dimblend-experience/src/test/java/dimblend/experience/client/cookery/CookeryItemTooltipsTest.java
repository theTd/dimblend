package dimblend.experience.client.cookery;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

class CookeryItemTooltipsTest {

    private static final List<String> STOVES = List.of(
            "kaleidoscope_cookery:stove",
            "kaleidoscope_nether:nether_stove",
            "kaleidoscope_sculk:deepslate_stove",
            "kaleidoscope_twilight:twilight_stove",
            "kaleidoscope_end:end_stove");

    @Test
    void appliesToAllFiveStovesAndOnlyToTheTeapot() {
        for (String stove : STOVES) {
            assertEquals(List.of(CookeryItemTooltips.STOVE_FUEL_REQUIRED_KEY),
                    CookeryItemTooltips.tooltipKeys(id(stove)), stove + " 必须带燃料提示");
        }
        assertEquals(List.of(CookeryItemTooltips.TEAPOT_LINE_1_KEY, CookeryItemTooltips.TEAPOT_LINE_2_KEY),
                CookeryItemTooltips.tooltipKeys(id("kaleidoscope_cookery:teapot")), "茶壶两条说明");

        assertTrue(CookeryItemTooltips.tooltipKeys(id("kaleidoscope_cookery:stockpot")).isEmpty(),
                "汤锅不属于炉灶，不能误加提示");
        assertTrue(CookeryItemTooltips.tooltipKeys(id("minecraft:furnace")).isEmpty());
        assertTrue(CookeryItemTooltips.tooltipKeys(id("kaleidoscope_cookery:nether_stove")).isEmpty(),
                "炉灶 id 必须连同命名空间精确匹配");
        assertTrue(CookeryItemTooltips.tooltipKeys(null).isEmpty(), "null 不得抛 NPE");
    }

    @Test
    void rendersGreyTranslatedLinesOneComponentPerLine() {
        List<Component> stoveLines = CookeryItemTooltips.tooltipLines(id("kaleidoscope_cookery:stove"));
        assertEquals(1, stoveLines.size());
        assertEquals(CookeryItemTooltips.STOVE_FUEL_REQUIRED_KEY, translationKey(stoveLines.get(0)));
        assertGrey(stoveLines.get(0));

        List<Component> teapotLines = CookeryItemTooltips.tooltipLines(id("kaleidoscope_cookery:teapot"));
        assertEquals(2, teapotLines.size(), "茶壶两条说明必须是两行");
        assertNotEquals(teapotLines.get(0), teapotLines.get(1), "两行必须是各自独立的 Component");
        assertEquals(CookeryItemTooltips.TEAPOT_LINE_1_KEY, translationKey(teapotLines.get(0)));
        assertEquals(CookeryItemTooltips.TEAPOT_LINE_2_KEY, translationKey(teapotLines.get(1)));
        teapotLines.forEach(CookeryItemTooltipsTest::assertGrey);
    }

    @Test
    void langValuesExistInEveryShippedLocaleWithExactText() throws IOException {
        Map<String, Map<String, String>> expected = Map.of(
                "zh_cn", Map.of(
                        CookeryItemTooltips.STOVE_FUEL_REQUIRED_KEY, "点火后需要提供燃料",
                        CookeryItemTooltips.TEAPOT_LINE_1_KEY, "烧水煮茶",
                        CookeryItemTooltips.TEAPOT_LINE_2_KEY, "或者仅用来净化饮用水"),
                "zh_tw", Map.of(
                        CookeryItemTooltips.STOVE_FUEL_REQUIRED_KEY, "點火後需要提供燃料",
                        CookeryItemTooltips.TEAPOT_LINE_1_KEY, "燒水煮茶",
                        CookeryItemTooltips.TEAPOT_LINE_2_KEY, "或者僅用來淨化飲用水"),
                "en_us", Map.of(
                        CookeryItemTooltips.STOVE_FUEL_REQUIRED_KEY, "Requires fuel after lighting",
                        CookeryItemTooltips.TEAPOT_LINE_1_KEY, "Boil water and brew tea",
                        CookeryItemTooltips.TEAPOT_LINE_2_KEY, "Or simply purify drinking water"));
        for (Map.Entry<String, Map<String, String>> locale : expected.entrySet()) {
            JsonObject json = readLang(locale.getKey());
            for (Map.Entry<String, String> entry : locale.getValue().entrySet()) {
                assertTrue(json.has(entry.getKey()), locale.getKey() + ".json 缺少 " + entry.getKey());
                String value = json.get(entry.getKey()).getAsString();
                assertEquals(entry.getValue(), value, locale.getKey() + " 的 " + entry.getKey() + " 文案不一致");
                assertFalse(value.contains("\n"), "换行由两条独立 Component 表达，不能塞进一条翻译");
            }
        }
    }

    private static void assertGrey(Component line) {
        assertNotNull(line.getStyle().getColor(), "提示行必须显式染色（灰字）");
        assertEquals(ChatFormatting.GRAY.getColor(), line.getStyle().getColor().getValue(), "必须用 ChatFormatting.GRAY");
        assertFalse(line.getStyle().isItalic(), "不倾斜（与仓库其它灰字提示一致）");
    }

    private static String translationKey(Component component) {
        assertTrue(component.getContents() instanceof TranslatableContents,
                "提示行必须是可翻译键，实际是 " + component.getContents().getClass());
        return ((TranslatableContents) component.getContents()).getKey();
    }

    private static ResourceLocation id(String name) {
        return ResourceLocation.parse(name);
    }

    private static JsonObject readLang(String locale) throws IOException {
        String path = "/assets/dimblend_experience/lang/" + locale + ".json";
        try (var stream = CookeryItemTooltipsTest.class.getResourceAsStream(path)) {
            assertNotNull(stream, "资源不存在：" + path);
            return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }
}