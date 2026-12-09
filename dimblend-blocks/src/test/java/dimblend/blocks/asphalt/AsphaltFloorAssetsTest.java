package dimblend.blocks.asphalt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * 沥青地板的资源自检：渲染链路、战利品表、镐 tag、三语文案。
 *
 * <p>这些内容全在 {@code resources} 里，单测之外只有进游戏才能发现——写错模型父级会显示紫黑方块、
 * tag 漏登记会让"要求正确工具"的方块变成挖了什么都不掉，所以按类路径直接读 JSON 断言。</p>
 *
 * <p>贴图刻意复用 CDG 的 {@code createdieselgenerators:block/asphalt}（不复制图片），
 * 因此本包不依赖 CDG 也能编译，但**运行时需要整合包里有 CDG**；这条已在交付报告里记为边界情况。</p>
 */
class AsphaltFloorAssetsTest {

    private static final String ID = "dimblend_blocks:asphalt_floor";
    private static final String BLOCK_MODEL = "dimblend_blocks:block/asphalt_floor";

    /** 渲染链路：blockstate → 地毯父模型（贴图槽位 wool）→ CDG 沥青贴图；物品模型指回方块模型。 */
    @Test
    void renderChainReusesTheDieselGeneratorsAsphaltTexture() {
        JsonObject blockstate = readJson("assets/dimblend_blocks/blockstates/asphalt_floor.json");
        assertEquals(BLOCK_MODEL,
                blockstate.getAsJsonObject("variants").getAsJsonObject("").get("model").getAsString());

        JsonObject model = readJson("assets/dimblend_blocks/models/block/asphalt_floor.json");
        assertEquals("minecraft:block/carpet", model.get("parent").getAsString(),
                "必须挂原版地毯模型，才能继承 1/16 的几何与 thin_block 的剔除规则");
        assertEquals("createdieselgenerators:block/asphalt",
                model.getAsJsonObject("textures").get("wool").getAsString(),
                "地毯模型的贴图槽位是 wool，指到 CDG 沥青贴图；破坏粒子也随 particle=#wool 自动指向它");

        JsonObject itemModel = readJson("assets/dimblend_blocks/models/item/asphalt_floor.json");
        assertEquals(BLOCK_MODEL, itemModel.get("parent").getAsString(), "物品模型必须指回方块模型");
    }

    /** 战利品表：一池一条、掉自身 1 个、只挂 survives_explosion（无精准采集分支）。 */
    @Test
    void lootTableDropsExactlyItself() {
        JsonObject loot = readJson("data/dimblend_blocks/loot_table/blocks/asphalt_floor.json");
        assertEquals("minecraft:block", loot.get("type").getAsString());
        assertEquals("dimblend_blocks:blocks/asphalt_floor", loot.get("random_sequence").getAsString());

        JsonArray pools = loot.getAsJsonArray("pools");
        assertEquals(1, pools.size(), "多出来的池会变成额外掉落");
        JsonObject pool = pools.get(0).getAsJsonObject();
        assertEquals(1.0, pool.get("rolls").getAsDouble(), 1.0E-9);
        assertEquals(0.0, pool.get("bonus_rolls").getAsDouble(), 1.0E-9);

        JsonArray entries = pool.getAsJsonArray("entries");
        assertEquals(1, entries.size());
        assertEquals(ID, entries.get(0).getAsJsonObject().get("name").getAsString());

        JsonArray conditions = pool.getAsJsonArray("conditions");
        assertEquals(1, conditions.size());
        assertEquals("minecraft:survives_explosion", conditions.get(0).getAsJsonObject().get("condition").getAsString());
    }

    /** 镐 tag：必须是合并表（{@code replace:false}），且带上沥青地板；否则"正确工具"永远不成立。 */
    @Test
    void pickaxeTagIsAMergedEntryContainingTheFloor() {
        JsonObject tag = readJson("data/minecraft/tags/block/mineable/pickaxe.json");
        assertFalse(tag.has("replace") && tag.get("replace").getAsBoolean(),
                "必须是合并（replace:false），不能整表覆盖原版镐 tag");
        assertTrue(containsId(tag.getAsJsonArray("values"), ID), "mineable/pickaxe 缺少 " + ID);
    }

    /** 三语文案：键齐全、简繁英各自正确，英文不含汉字。 */
    @Test
    void langCoversAllThreeLocales() {
        String key = "block.dimblend_blocks.asphalt_floor";
        assertEquals("沥青地板", readJson("assets/dimblend_blocks/lang/zh_cn.json").get(key).getAsString());
        assertEquals("瀝青地板", readJson("assets/dimblend_blocks/lang/zh_tw.json").get(key).getAsString());
        assertEquals("Asphalt Floor", readJson("assets/dimblend_blocks/lang/en_us.json").get(key).getAsString());
        assertFalse(containsCjk(readJson("assets/dimblend_blocks/lang/en_us.json").get(key).getAsString()),
                "en_us 里的名字不该是中文");
    }

    // ------------------------------------------------------------------ 工具

    private static boolean containsId(JsonArray values, String id) {
        for (JsonElement value : values) {
            String candidate = value.isJsonObject() ? value.getAsJsonObject().get("id").getAsString() : value.getAsString();
            if (id.equals(candidate)) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsCjk(String text) {
        for (int index = 0; index < text.length(); index++) {
            if (Character.UnicodeScript.of(text.charAt(index)) == Character.UnicodeScript.HAN) {
                return true;
            }
        }
        return false;
    }

    private static JsonObject readJson(String path) {
        return JsonParser.parseString(readRaw(path)).getAsJsonObject();
    }

    private static String readRaw(String path) {
        try (InputStream in = requireResource(path)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static InputStream getResource(String path) {
        return AsphaltFloorAssetsTest.class.getClassLoader().getResourceAsStream(path);
    }

    private static InputStream requireResource(String path) {
        InputStream in = getResource(path);
        assertNotNull(in, "类路径资源缺失: " + path);
        return in;
    }
}
