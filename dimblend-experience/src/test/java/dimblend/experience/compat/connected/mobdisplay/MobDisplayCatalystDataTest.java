package dimblend.experience.compat.connected.mobdisplay;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * {@code mob_display_catalyst} 的随包数据必须能在"只有 create、没有 create_connected"的合法
 * 整合包里加载：方块只在两者同时在场时注册，任何无条件引用它的数据文件都会在缺前置时整条失败。
 *
 * <p>根因（DS-A 专用服实机，2026-12-06）：</p>
 * <ul>
 * <li>{@code data/create/tags/block/fan_transparent.json} 写了裸字符串 id，缺 create_connected 时
 *     整个 {@code create:fan_transparent} 标签加载失败（{@code Couldn't load tag ...}), 所有风扇
 *     透明方块一起回退；</li>
 * <li>{@code data/dimblend_experience/loot_table/blocks/mob_display_catalyst.json} 无条件引用
 *     {@code create_connected:empty_fan_catalyst}，缺前置时战利品表解析失败。</li>
 * </ul>
 *
 * <p>两条都用数据包自带的"可选"机制修：标签条目 {@code required:false}、战利品表
 * {@code neoforge:conditions} + {@code neoforge:mod_loaded}（与仓库里 createfirefightingadd /
 * kaleidoscope_end / yet_another_thirst 那几张表的写法一致）。</p>
 */
class MobDisplayCatalystDataTest {

    private static final String TAG = "/data/create/tags/block/fan_transparent.json";
    private static final String LOOT_TABLE =
            "/data/dimblend_experience/loot_table/blocks/mob_display_catalyst.json";
    private static final String CATALYST = "dimblend_experience:mob_display_catalyst";

    @Test
    void catalystTagEntryIsOptionalSoMissingCreateConnectedDoesNotBreakTheWholeTag() {
        JsonObject tag = json(TAG);
        assertFalse(tag.get("replace").getAsBoolean(), "只能追加，不能 replace 掉 Create 自己的条目");

        JsonObject entry = null;
        for (JsonElement candidate : tag.getAsJsonArray("values")) {
            if (!candidate.isJsonObject()) {
                continue;
            }
            JsonElement id = candidate.getAsJsonObject().get("id");
            if (id != null && CATALYST.equals(id.getAsString())) {
                entry = candidate.getAsJsonObject();
                break;
            }
        }
        assertNotNull(entry, "标签必须含 " + CATALYST);
        JsonElement required = entry.get("required");
        assertNotNull(required, CATALYST + " 必须写成 {id, required:false} 的形式");
        assertFalse(required.getAsBoolean(),
                CATALYST + " 必须 optional（required=false），否则缺 create_connected 时整条标签加载失败");
    }

    @Test
    void catalystLootTableOnlyLoadsWhenBothPrerequisitesArePresent() {
        JsonObject table = json(LOOT_TABLE);
        JsonArray conditions = table.getAsJsonArray("neoforge:conditions");
        assertNotNull(conditions, "战利品表必须带 neoforge:conditions");
        assertTrue(hasModLoaded(conditions, "create"), "必须门控 create");
        assertTrue(hasModLoaded(conditions, "create_connected"), "必须门控 create_connected");
    }

    private static boolean hasModLoaded(JsonArray conditions, String modId) {
        for (JsonElement condition : conditions) {
            JsonObject object = condition.getAsJsonObject();
            if ("neoforge:mod_loaded".equals(object.get("type").getAsString())
                    && modId.equals(object.get("modid").getAsString())) {
                return true;
            }
        }
        return false;
    }

    private static JsonObject json(String path) {
        try (InputStream stream = MobDisplayCatalystDataTest.class.getResourceAsStream(path)) {
            assertNotNull(stream, "资源必须存在：" + path);
            return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8))
                    .getAsJsonObject();
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }
}
