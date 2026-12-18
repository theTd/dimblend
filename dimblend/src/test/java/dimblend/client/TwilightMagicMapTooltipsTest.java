package dimblend.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.common.EventBusSubscriber;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * 魔法地图两行说明文案的自检：两张暮色魔法地图物品都必须命中且按序追加两行，
 * {@code assets/dimblend/lang} 的中英文值逐字一致。
 */
class TwilightMagicMapTooltipsTest {

    private static final List<String> LINES = List.of(
            "tooltip.dimblend.magic_map.twilight_terrain",
            "tooltip.dimblend.magic_map.outside_spyglass");

    private static final Map<ResourceLocation, List<String>> EXPECTED = new LinkedHashMap<>();

    static {
        EXPECTED.put(ResourceLocation.parse("twilightforest:filled_magic_map"), LINES);
        EXPECTED.put(ResourceLocation.parse("twilightforest:magic_map"), LINES);
    }

    @Test
    void bothMagicMapItemsCarryTheTwoLinesInOrder() {
        assertEquals(EXPECTED, TwilightMagicMapTooltips.tooltipKeys(),
                "魔法地图（已填充与空白）ID → 文案键映射不符");
    }

    @Test
    void isNotRegisteredAsAnEventSubscriber() {
        assertFalse(TwilightMagicMapTooltips.class.isAnnotationPresent(EventBusSubscriber.class),
                "本类没有 @SubscribeEvent 方法，只能由 DimBlendClient 手动挂到游戏总线");
    }

    @Test
    void chineseTranslationsAreExact() throws Exception {
        JsonObject lang = lang("zh_cn");
        assertEquals("绘制暮色区域内的地形",
                lang.get("tooltip.dimblend.magic_map.twilight_terrain").getAsString());
        assertEquals("暮色区域外 绘制到访地形，配合望远镜定位建筑位置",
                lang.get("tooltip.dimblend.magic_map.outside_spyglass").getAsString());
    }

    @Test
    void englishTranslationsAreExact() throws Exception {
        JsonObject lang = lang("en_us");
        assertEquals("Maps terrain inside Twilight regions",
                lang.get("tooltip.dimblend.magic_map.twilight_terrain").getAsString());
        assertEquals("Outside Twilight: charts visited terrain and marks structures with spyglass",
                lang.get("tooltip.dimblend.magic_map.outside_spyglass").getAsString());
    }

    private static JsonObject lang(String code) throws Exception {
        try (InputStream in = TwilightMagicMapTooltipsTest.class
                .getResourceAsStream("/assets/dimblend/lang/" + code + ".json")) {
            assertNotNull(in, "缺少语言文件 " + code);
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            return JsonParser.parseString(text).getAsJsonObject();
        }
    }
}