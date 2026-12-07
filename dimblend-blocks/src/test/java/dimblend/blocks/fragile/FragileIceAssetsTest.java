package dimblend.blocks.fragile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * 脆冰的资源自检：渲染链路、战利品表、tag 归位、CDP 数据地图、三语文案。
 *
 * <p>这些内容全在 {@code resources} 里，单测之外只有进游戏才能发现——而"进不了世界"的
 * 错误（模型父级写错、tag 里塞了 {@code replace:true} 把原版冰踢出冰家族）代价极高，
 * 所以按类路径直接读 JSON 断言。</p>
 */
class FragileIceAssetsTest {

    private static final String ID = "dimblend_blocks:fragile_ice";
    private static final String BLOCK_MODEL = "dimblend_blocks:block/fragile_ice";

    /** 渲染链路：blockstate → 模型 → 原版冰贴图 + 半透明渲染层；物品模型指回方块模型。 */
    @Test
    void renderChainReusesVanillaIceTextureOnTheTranslucentLayer() {
        JsonObject blockstate = readJson("assets/dimblend_blocks/blockstates/fragile_ice.json");
        assertEquals(BLOCK_MODEL, blockstate.getAsJsonObject("variants").getAsJsonObject("").get("model").getAsString());

        JsonObject model = readJson("assets/dimblend_blocks/models/block/fragile_ice.json");
        assertEquals("minecraft:block/cube_all", model.get("parent").getAsString());
        assertEquals("minecraft:translucent", model.get("render_type").getAsString(),
                "半透明必须写在模型上（NeoForge 用模型的 RenderTypeGroup 决定区块层），不能只靠代码 setRenderLayer");
        assertEquals("minecraft:block/ice", model.getAsJsonObject("textures").get("all").getAsString(),
                "贴图复用原版冰，不新增图片");

        JsonObject itemModel = readJson("assets/dimblend_blocks/models/item/fragile_ice.json");
        assertEquals(BLOCK_MODEL, itemModel.get("parent").getAsString());
    }

    /** 战利品表：只有"精准采集 ≥1 → 掉自身"这一池一条；非精准什么都不掉，绝无水的产物。 */
    @Test
    void lootTableDropsOnlyItselfAndOnlyWithSilkTouch() {
        JsonObject loot = readJson("data/dimblend_blocks/loot_table/blocks/fragile_ice.json");
        assertEquals("minecraft:block", loot.get("type").getAsString());
        JsonArray pools = loot.getAsJsonArray("pools");
        assertEquals(1, pools.size(), "多出来的池会变成额外掉落");

        JsonObject pool = pools.get(0).getAsJsonObject();
        assertEquals(1.0, pool.get("rolls").getAsDouble(), 1.0E-9);
        assertEquals(0.0, pool.get("bonus_rolls").getAsDouble(), 1.0E-9);
        JsonArray entries = pool.getAsJsonArray("entries");
        assertEquals(1, entries.size());
        assertEquals(ID, entries.get(0).getAsJsonObject().get("name").getAsString());

        String raw = readRaw("data/dimblend_blocks/loot_table/blocks/fragile_ice.json");
        assertFalse(raw.contains("minecraft:water"), "脆冰战利品表里不该出现水");

        JsonArray conditions = pool.getAsJsonArray("conditions");
        assertEquals(1, conditions.size());
        JsonObject condition = conditions.get(0).getAsJsonObject();
        assertEquals("minecraft:match_tool", condition.get("condition").getAsString());
        JsonObject enchantment = condition.getAsJsonObject("predicate").getAsJsonObject("predicates")
                .getAsJsonArray("minecraft:enchantments").get(0).getAsJsonObject();
        assertEquals("minecraft:silk_touch", enchantment.get("enchantments").getAsString());
        assertEquals(1, enchantment.getAsJsonObject("levels").get("min").getAsInt());
    }

    /** 七个 tag 一个不能少，且全部是合并（{@code replace:false}）——否则会把原版冰踢出冰家族。 */
    @Test
    void everyRequiredTagIsAMergedEntry() {
        String[] tags = {
                "data/minecraft/tags/block/ice.json",
                "data/minecraft/tags/block/mineable/pickaxe.json",
                "data/twilightforest/tags/item/repairs_ice_tools.json",
                "data/eternal_starlight/tags/item/water_crystal_ingredients.json",
                "data/kaleidoscope_cookery/tags/block/tundra_strider_speed_blocks.json",
                "data/minecraft/tags/block/dnt_bunker_protected.json",
                "data/deeperdarker/tags/block/dnt_bunker_protected.json",
                "data/create_dragons_plus/tags/block/passive_block_freezers.json",
        };
        for (String tag : tags) {
            JsonObject json = readJson(tag);
            assertFalse(json.has("replace") && json.get("replace").getAsBoolean(),
                    tag + " 必须是合并（replace:false），不能整表覆盖");
            assertTrue(containsId(json.getAsJsonArray("values"), ID), tag + " 缺少 " + ID);
        }
    }

    /** 锁定的反向口径：脆冰不能进 {@code sable:fragile}（列车撞击碎冰会走原版 IceBlock 放水）。 */
    @Test
    void fragileIceIsNotRegisteredAsSableFragile() {
        // 查本模块源资源而不是类路径：Sable 的 jar 在测试运行时本来就在 classpath 上，
        // getResource("data/sable/tags/block/fragile.json") 一定命中依赖 jar，断言会假红。
        Path base = Paths.get("src", "main", "resources");
        if (!Files.isDirectory(base)) {
            base = Paths.get("dimblend-blocks", "src", "main", "resources");
        }
        assertFalse(Files.exists(base.resolve("data/sable/tags/block/fragile.json")),
                "本包不该自带 sable:fragile；加进去会让 Sable 撞击碎冰时按原版冰放水");
    }

    /** CDP 数据地图：冰的两处输入（鼓风、易碎储罐遇岩浆）加上脆冰；结冰产物换成脆冰。 */
    @Test
    void dragonsPlusDataMapsCoverBothInputsAndTheFreezingOutput() {
        for (String path : new String[] {
                "data/create_dragons_plus/data_maps/block/air_current_block_interaction/blasting.json",
                "data/create_dragons_plus/data_maps/block/fragile_fluid_tank/lava.json",
        }) {
            JsonObject values = readJson(path).getAsJsonObject("values");
            assertTrue(values.has(ID), path + " 缺少 " + ID + " 作为输入键");
            assertEquals("minecraft:water", values.get(ID).getAsString(), path + " 的产物应与原版冰一致");
        }

        JsonObject freezing = readJson(
                "data/create_dragons_plus/data_maps/block/air_current_block_interaction/freezing.json")
                .getAsJsonObject("values");
        assertTrue(freezing.has("minecraft:water"), "结冰表的键必须是水");
        assertEquals(ID, freezing.get("minecraft:water").getAsString(), "冻结产物必须是脆冰");
    }

    /** 三语文案齐、英文不是中文、繁体不空。 */
    @Test
    void langCoversBothLocaleSensitiveNames() {
        for (String locale : new String[] {"zh_cn", "zh_tw", "en_us"}) {
            JsonObject lang = readJson("assets/dimblend_blocks/lang/" + locale + ".json");
            for (String key : new String[] {"block.dimblend_blocks.fragile_ice", "block.dimblend_blocks.oil_pipe"}) {
                assertTrue(lang.has(key), locale + " 缺少 " + key);
                assertFalse(lang.get(key).getAsString().isBlank(), locale + " 的 " + key + " 是空串");
            }
        }
        assertFalse(containsCjk(readJson("assets/dimblend_blocks/lang/en_us.json")
                .get("block.dimblend_blocks.fragile_ice").getAsString()), "en_us 里的名字不该是中文");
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
        return FragileIceAssetsTest.class.getClassLoader().getResourceAsStream(path);
    }

    private static InputStream requireResource(String path) {
        InputStream in = getResource(path);
        assertNotNull(in, "类路径资源缺失: " + path);
        return in;
    }
}
