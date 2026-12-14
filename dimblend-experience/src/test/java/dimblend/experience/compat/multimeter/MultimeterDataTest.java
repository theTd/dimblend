package dimblend.experience.compat.multimeter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

/**
 * 万用表的静态资源契约（单测跑在无 Minecraft bootstrap 的 JVM 里，只能查文件）：
 * 物品模型/贴图/Curios charm tag/合成配方。
 *
 * <p>贴图必须是 <b>16×16 RGBA 静态 PNG</b>（无 {@code .mcmeta}）——动态贴图会让
 * {@code renderItem} 走动画路径，HUD 里每帧抖动。</p>
 */
class MultimeterDataTest {

    private static final String ITEM_ID = "dimblend_experience:mechanics_multimeter";

    private static Path resource(String relative) {
        Path module = Path.of("").toAbsolutePath();
        Path direct = module.resolve("src/main/resources").resolve(relative);
        if (Files.exists(direct)) {
            return direct;
        }
        Path nested = module.resolve("dimblend-experience/src/main/resources").resolve(relative);
        assertTrue(Files.exists(nested), "missing resource " + relative + " (looked in " + direct + ")");
        return nested;
    }

    private static JsonObject json(String relative) throws IOException {
        return JsonParser.parseString(Files.readString(resource(relative))).getAsJsonObject();
    }

    @Test
    void modelUsesGeneratedItemLayerWithOurTexture() throws IOException {
        JsonObject model = json("assets/dimblend_experience/models/item/mechanics_multimeter.json");
        assertEquals("minecraft:item/generated", model.get("parent").getAsString());
        assertEquals("dimblend_experience:item/mechanics_multimeter",
                model.getAsJsonObject("textures").get("layer0").getAsString());
    }

    @Test
    void textureIsStatic16x16RgbaPng() throws IOException {
        Path texture = resource("assets/dimblend_experience/textures/item/mechanics_multimeter.png");
        assertTrue(Files.exists(texture), "texture must exist: " + texture);
        byte[] png = Files.readAllBytes(texture);
        assertTrue(png.length > 24, "png too short");
        assertEquals((byte) 0x89, png[0], "png signature");
        assertEquals((byte) 0x50, png[1], "png signature");
        assertEquals((byte) 0x4E, png[2], "png signature");
        assertEquals((byte) 0x47, png[3], "png signature");
        assertEquals(16, readInt(png, 16), "texture width");
        assertEquals(16, readInt(png, 20), "texture height");
        assertEquals(8, png[24], "bit depth");
        assertEquals(6, png[25], "color type must be RGBA (6), no palette -> no .mcmeta animation path");
        assertFalse(Files.exists(texture.resolveSibling("mechanics_multimeter.png.mcmeta")),
                "static texture must not ship a .mcmeta");
    }

    @Test
    void charmSlotTagCarriesMultimeterTotemAndLantern() throws IOException {
        JsonObject tag = json("data/curios/tags/item/charm.json");
        assertFalse(tag.get("replace").getAsBoolean(), "charm tag must be additive");
        JsonArray values = tag.getAsJsonArray("values");
        assertEquals(3, values.size(), "charm tag should carry the multimeter, totem, and regular lantern");
        List<String> shipped = new java.util.ArrayList<>();
        for (var element : values) {
            shipped.add(element.getAsString());
        }
        assertTrue(shipped.contains(ITEM_ID), "charm tag must keep " + ITEM_ID);
        assertTrue(shipped.contains("minecraft:totem_of_undying"),
                "charm tag must allow the totem in the curios charm slot");
        assertTrue(shipped.contains("minecraft:lantern"),
                "charm tag must allow the regular lantern in the curios charm slot");
        assertFalse(shipped.contains("minecraft:soul_lantern"),
                "charm tag must not include soul_lantern");
    }

    @Test
    void recipeIsGatedShapelessWithSixIngredientsIncludingTwoLanterns() throws IOException {
        JsonObject recipe = json("data/dimblend_experience/recipe/mechanics_multimeter.json");
        assertEquals("minecraft:crafting_shapeless", recipe.get("type").getAsString());

        JsonArray conditions = recipe.getAsJsonArray("neoforge:conditions");
        assertEquals(3, conditions.size(), "recipe must require sereneseasons + cold_sweat + create");
        List<String> mods = List.of("sereneseasons", "cold_sweat", "create");
        List<String> seen = new java.util.ArrayList<>();
        for (var element : conditions) {
            JsonObject condition = element.getAsJsonObject();
            assertEquals("neoforge:mod_loaded", condition.get("type").getAsString());
            seen.add(condition.get("modid").getAsString());
        }
        for (String mod : mods) {
            assertTrue(seen.contains(mod), "missing mod_loaded condition for " + mod);
        }

        JsonArray ingredients = recipe.getAsJsonArray("ingredients");
        assertEquals(6, ingredients.size());
        List<String> found = new java.util.ArrayList<>();
        for (var element : ingredients) {
            found.add(element.getAsJsonObject().get("item").getAsString());
        }
        List<String> expected = List.of("minecraft:clock", "sereneseasons:calendar",
                "cold_sweat:thermometer", "create:precision_mechanism",
                "minecraft:lantern", "minecraft:lantern");
        List<String> sortedExpected = expected.stream().sorted().toList();
        List<String> sortedFound = found.stream().sorted().toList();
        assertEquals(sortedExpected, sortedFound, "ingredients drifted: " + found);

        JsonObject result = recipe.getAsJsonObject("result");
        assertEquals(ITEM_ID, result.get("id").getAsString());
        assertEquals(1, result.get("count").getAsInt());
    }

    private static int readInt(byte[] bytes, int offset) {
        return ((bytes[offset] & 0xFF) << 24)
                | ((bytes[offset + 1] & 0xFF) << 16)
                | ((bytes[offset + 2] & 0xFF) << 8)
                | (bytes[offset + 3] & 0xFF);
    }
}
