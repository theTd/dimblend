package dimblend.experience.compat.starlight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * 粗深银块（{@code eternal_starlight:raw_deepsilver_block}）必须和五种深银矿同档：石镐。
 *
 * <p>实装 ES 只把它写进了 {@code c:storage_blocks/raw_deepsilver}，原版
 * {@code mineable/pickaxe} 与 {@code needs_stone_tool} 都缺它，于是"需要正确工具才掉落"
 * 却没有任何原版工具能挖出东西。这里守的是本模组补的两条 optional 条目：
 * 缺 ES 时标签合并静默跳过，不会因为 id 不存在而刷日志报错。</p>
 */
class RawDeepsilverTagsTest {

    private static final String RAW_DEEPSILVER = "eternal_starlight:raw_deepsilver_block";
    private static final String PICKAXE_TAG = "/data/minecraft/tags/block/mineable/pickaxe.json";
    private static final String STONE_TOOL_TAG = "/data/minecraft/tags/block/needs_stone_tool.json";

    @Test
    void pickaxeTagStillCarriesTheExistingOptionalEntries() {
        Map<String, Boolean> entries = entries(PICKAXE_TAG);
        assertOptional(entries, "yet_another_thirst:filter_frame");
        assertOptional(entries, "dimblend_experience:mob_display_catalyst");
    }

    @Test
    void pickaxeTagAddsRawDeepsilverAsOptional() {
        JsonObject tag = tag(PICKAXE_TAG);
        assertFalse(tag.get("replace").getAsBoolean(), "pickaxe 标签必须 replace=false，只做追加");
        assertOptional(entries(PICKAXE_TAG), RAW_DEEPSILVER);
    }

    @Test
    void needsStoneToolTagOnlyListsRawDeepsilver() {
        JsonObject tag = tag(STONE_TOOL_TAG);
        assertFalse(tag.get("replace").getAsBoolean(), "needs_stone_tool 必须 replace=false");
        Map<String, Boolean> entries = entries(STONE_TOOL_TAG);
        assertEquals(1, entries.size(), "只补粗深银块一条，不要顺带改别的方块档位");

        Boolean required = entries.get(RAW_DEEPSILVER);
        assertNotNull(required, "needs_stone_tool 必须含 " + RAW_DEEPSILVER);
        assertFalse(required, "缺 ES 时必须能静默跳过");
    }

    // ---- 读取与断言辅助 ----

    private static void assertOptional(Map<String, Boolean> entries, String id) {
        Boolean required = entries.get(id);
        assertNotNull(required, "缺少条目 " + id);
        assertFalse(required, id + " 必须是 optional（required=false）");
    }

    private static JsonObject tag(String path) {
        try (InputStream stream = RawDeepsilverTagsTest.class.getResourceAsStream(path)) {
            assertNotNull(stream, "资源必须存在：" + path);
            JsonElement root = JsonParser.parseReader(
                    new InputStreamReader(stream, StandardCharsets.UTF_8));
            return root.getAsJsonObject();
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /** {@code values} 里的字符串是必选条目，对象形式可带 {@code required}。 */
    private static Map<String, Boolean> entries(String path) {
        JsonObject tag = tag(path);
        Map<String, Boolean> result = new LinkedHashMap<>();
        for (JsonElement value : tag.getAsJsonArray("values")) {
            if (value.isJsonPrimitive()) {
                result.put(value.getAsString(), true);
                continue;
            }
            JsonObject entry = value.getAsJsonObject();
            boolean required = !entry.has("required") || entry.get("required").getAsBoolean();
            Boolean previous = result.put(entry.get("id").getAsString(), required);
            assertTrue(previous == null, "标签条目重复：" + entry.get("id").getAsString());
        }
        return result;
    }
}
