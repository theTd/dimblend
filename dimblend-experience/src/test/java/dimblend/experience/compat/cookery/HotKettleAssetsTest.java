package dimblend.experience.compat.cookery;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

/**
 * 热水壶 / 浑浊热水壶 / 五灶焖烧的资源契约：lang 三语键、贴图像素尺寸、模型 / blockstate / 掉落表、
 * 以及焖烧模型对「原版侧面贴图 + 我们的暗色前/顶贴图」的引用关系。
 */
class HotKettleAssetsTest {

    private static final String ASSETS = "/assets/dimblend_experience/";
    private static final String DATA = "/data/dimblend_experience/";
    private static final String SMOULDER = "dimblend_experience:block/stove_smoldering/";

    private static InputStream open(String path) {
        return HotKettleAssetsTest.class.getResourceAsStream(path);
    }

    private static JsonObject readJson(String path) {
        try (InputStream stream = open(path)) {
            assertNotNull(stream, "缺资源 " + path);
            return JsonParser.parseReader(new InputStreamReader(stream, UTF_8)).getAsJsonObject();
        } catch (IOException failure) {
            throw new AssertionError("读取 " + path + " 失败", failure);
        }
    }

    private static BufferedImage readPng(String path) {
        try (InputStream stream = open(path)) {
            assertNotNull(stream, "缺贴图 " + path);
            BufferedImage image = ImageIO.read(stream);
            assertNotNull(image, "不是可解码的 PNG: " + path);
            return image;
        } catch (IOException failure) {
            throw new AssertionError("读取贴图失败 " + path, failure);
        }
    }

    private static void assertPngSize(String path, int width, int height) {
        BufferedImage image = readPng(path);
        assertEquals(width, image.getWidth(), path + " 宽");
        assertEquals(height, image.getHeight(), path + " 高");
        assertNull(open(path + ".mcmeta"), path + " 是静态贴图，不该有 .mcmeta");
    }

    // ---------------------------------------------------------------- lang

    @Test
    void langKeysExistInAllThreeLocales() {
        Map<String, String[]> expected = new LinkedHashMap<>();
        expected.put("en_us", new String[]{"Hot Kettle", "Muddy Hot Kettle"});
        expected.put("zh_cn", new String[]{"热水壶", "浑浊的热水壶"});
        expected.put("zh_tw", new String[]{"熱水壺", "渾濁的熱水壺"});
        for (var entry : expected.entrySet()) {
            JsonObject lang = readJson(ASSETS + "lang/" + entry.getKey() + ".json");
            assertEquals(entry.getValue()[0], lang.get("block.dimblend_experience.hot_kettle").getAsString(),
                    entry.getKey() + " hot_kettle");
            assertEquals(entry.getValue()[1], lang.get("block.dimblend_experience.muddy_hot_kettle").getAsString(),
                    entry.getKey() + " muddy_hot_kettle");
        }
    }

    // ---------------------------------------------------------------- 热水壶贴图 / 模型 / 掉落表

    @Test
    void kettleTexturesExistAtTheExpectedPixelSizes() {
        for (String name : List.of("hot_kettle", "muddy_hot_kettle")) {
            assertPngSize(ASSETS + "textures/item/" + name + ".png", 16, 16);
            assertPngSize(ASSETS + "textures/block/" + name + ".png", 64, 64);
        }
    }

    @Test
    void kettleBlockStateCoversEveryFacingVariantAndWaterloggedCombination() {
        for (String name : List.of("hot_kettle", "muddy_hot_kettle")) {
            JsonObject variants = readJson(ASSETS + "blockstates/" + name + ".json").getAsJsonObject("variants");
            assertEquals(24, variants.size(), name + " 变体数 = 4 朝向 × 3 variant × 2 waterlogged");

            for (String facing : List.of("north", "east", "south", "west")) {
                int expectedY = switch (facing) {
                    case "east" -> 270;
                    case "south" -> 180;
                    case "west" -> 90;
                    default -> 0;
                };
                for (int variant = 0; variant <= 2; variant++) {
                    for (boolean waterlogged : List.of(false, true)) {
                        String key = "facing=" + facing + ",variant=" + variant + ",waterlogged=" + waterlogged;
                        JsonObject entry = variants.getAsJsonObject(key);
                        assertNotNull(entry, name + " 缺变体 " + key);
                        assertEquals("dimblend_experience:block/" + name, entry.get("model").getAsString(), key);
                        if (expectedY == 0) {
                            assertFalse(entry.has("y"), key + " 不该带旋转");
                        } else {
                            assertEquals(expectedY, entry.get("y").getAsInt(), key);
                        }
                    }
                }
            }
        }
    }

    @Test
    void kettleBlockAndItemModelsReferenceOurTextures() {
        for (String name : List.of("hot_kettle", "muddy_hot_kettle")) {
            JsonObject blockModel = readJson(ASSETS + "models/block/" + name + ".json");
            assertEquals("minecraft:cutout", blockModel.get("render_type").getAsString(), name);
            JsonArray textureSize = blockModel.getAsJsonArray("texture_size");
            assertEquals(64, textureSize.get(0).getAsInt());
            assertEquals(64, textureSize.get(1).getAsInt());
            assertEquals(12, blockModel.getAsJsonArray("elements").size(), name + " 复刻茶壶的 12 个 element");
            JsonObject textures = blockModel.getAsJsonObject("textures");
            for (var slot : textures.entrySet()) {
                assertEquals("dimblend_experience:block/" + name, slot.getValue().getAsString(), name + " 纹理槽 " + slot.getKey());
            }

            JsonObject itemModel = readJson(ASSETS + "models/item/" + name + ".json");
            assertEquals("neoforge:separate_transforms", itemModel.get("loader").getAsString());
            assertEquals("dimblend_experience:item/" + name + "_3d",
                    itemModel.getAsJsonObject("base").get("parent").getAsString());
            JsonObject perspectives = itemModel.getAsJsonObject("perspectives");
            assertEquals(3, perspectives.size());
            for (String view : List.of("gui", "ground", "fixed")) {
                JsonObject perspective = perspectives.getAsJsonObject(view);
                assertEquals("minecraft:item/generated", perspective.get("parent").getAsString(), name + " " + view);
                assertEquals("dimblend_experience:item/" + name,
                        perspective.getAsJsonObject("textures").get("layer0").getAsString(), name + " " + view);
            }

            JsonObject item3d = readJson(ASSETS + "models/item/" + name + "_3d.json");
            assertEquals(12, item3d.getAsJsonArray("elements").size());
            assertEquals("dimblend_experience:block/" + name,
                    item3d.getAsJsonObject("textures").get("1").getAsString());
        }
    }

    @Test
    void kettleLootTablesDropThemselves() {
        for (String name : List.of("hot_kettle", "muddy_hot_kettle")) {
            JsonObject root = readJson(DATA + "loot_table/blocks/" + name + ".json");
            assertEquals("minecraft:block", root.get("type").getAsString());
            JsonObject pool = root.getAsJsonArray("pools").get(0).getAsJsonObject();
            assertEquals(1, pool.get("rolls").getAsInt());
            JsonObject entry = pool.getAsJsonArray("entries").get(0).getAsJsonObject();
            assertEquals("minecraft:item", entry.get("type").getAsString());
            assertEquals("dimblend_experience:" + name, entry.get("name").getAsString());
            assertEquals("minecraft:survives_explosion",
                    pool.getAsJsonArray("conditions").get(0).getAsJsonObject().get("condition").getAsString());
        }
    }

    // ---------------------------------------------------------------- 五灶焖烧

    private record StoveModel(String model, String namespace, String prefix) {
    }

    private static final List<StoveModel> CUBE_STOVES = List.of(
            new StoveModel("stove_smoldering", "kaleidoscope_cookery", "stove"),
            new StoveModel("nether_stove_smoldering", "kaleidoscope_nether", "nether_stove"),
            new StoveModel("twilight_stove_smoldering", "kaleidoscope_twilight", "twilight_stove"),
            new StoveModel("end_stove_smoldering", "kaleidoscope_end", "end_stove"));

    private static void assertOursExists(String textureId, String expectedFile) {
        assertEquals(SMOULDER + expectedFile, textureId);
        assertPngSize(ASSETS + "textures/block/stove_smoldering/" + expectedFile + ".png", 16, 16);
    }

    @Test
    void smolderingCubeStoveModelsUseOurFrontAndTopWithOriginalSides() {
        for (StoveModel stove : CUBE_STOVES) {
            JsonObject model = readJson(ASSETS + "models/block/" + stove.model() + ".json");
            assertEquals("minecraft:block/cube", model.get("parent").getAsString(), stove.model());
            JsonObject textures = model.getAsJsonObject("textures");
            String side = stove.namespace() + ":block/" + stove.prefix() + "_side";
            assertOursExists(textures.get("north").getAsString(), stove.prefix() + "_front");
            assertOursExists(textures.get("up").getAsString(), stove.prefix() + "_top");
            assertEquals(side, textures.get("east").getAsString(), stove.model());
            assertEquals(side, textures.get("south").getAsString(), stove.model());
            assertEquals(side, textures.get("west").getAsString(), stove.model());
            assertEquals(side, textures.get("particle").getAsString(), stove.model());
            assertEquals(stove.namespace() + ":block/" + stove.prefix() + "_top", textures.get("down").getAsString(),
                    stove.model() + " 底面沿用原版未点燃的顶面贴图（原版 lit 模型 down 也指 top）");
        }
    }

    @Test
    void smolderingDeepslateStoveModelIsTheSingleCubeElementWithOurFrontAndTop() {
        JsonObject model = readJson(ASSETS + "models/block/deepslate_stove_smoldering.json");
        assertEquals("minecraft:block/block", model.get("parent").getAsString());
        JsonObject textures = model.getAsJsonObject("textures");
        assertOursExists(textures.get("front").getAsString(), "deepslate_stove_front");
        assertOursExists(textures.get("top").getAsString(), "deepslate_stove_top");
        assertOursExists(textures.get("particle").getAsString(), "deepslate_stove_front");
        assertEquals("kaleidoscope_sculk:block/deepslate_stove/deepslate_stove_side", textures.get("side").getAsString());

        JsonArray elements = model.getAsJsonArray("elements");
        assertEquals(1, elements.size());
        JsonObject element = elements.get(0).getAsJsonObject();
        assertEquals("[0,0,0]", element.getAsJsonArray("from").toString());
        assertEquals("[16,16,16]", element.getAsJsonArray("to").toString());
        JsonObject faces = element.getAsJsonObject("faces");
        assertEquals("#front", faces.getAsJsonObject("north").get("texture").getAsString());
        assertEquals("#top", faces.getAsJsonObject("up").get("texture").getAsString());
        assertEquals("#side", faces.getAsJsonObject("down").get("texture").getAsString());
        assertEquals("down", faces.getAsJsonObject("down").get("cullface").getAsString());
        for (String face : List.of("east", "south", "west")) {
            assertEquals("#side", faces.getAsJsonObject(face).get("texture").getAsString(), face);
        }
    }

    @Test
    void allTenSmolderingTexturesExistAsStatic16x16Pngs() {
        List<String> files = new ArrayList<>();
        for (StoveModel stove : CUBE_STOVES) {
            files.add(stove.prefix() + "_front");
            files.add(stove.prefix() + "_top");
        }
        files.add("deepslate_stove_front");
        files.add("deepslate_stove_top");
        assertEquals(10, files.size());
        for (String file : files) {
            assertPngSize(ASSETS + "textures/block/stove_smoldering/" + file + ".png", 16, 16);
        }
    }
}