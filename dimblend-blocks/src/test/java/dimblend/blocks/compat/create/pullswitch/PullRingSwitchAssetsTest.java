package dimblend.blocks.compat.create.pullswitch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import javax.imageio.ImageIO;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

class PullRingSwitchAssetsTest {
    private static final String ID = "dimblend_blocks:pull_ring_switch";
    private static final String ASSETS = "/assets/dimblend_blocks/";
    private static final String MODELS = ASSETS + "models/block/pull_ring_switch/";

    @Test
    void recipeIsCreateGatedAndUsesTheVerticalColumn() throws IOException {
        JsonObject recipe = json("/data/dimblend_blocks/recipe/pull_ring_switch.json");
        assertEquals("minecraft:crafting_shaped", recipe.get("type").getAsString());
        assertEquals(JsonParser.parseString("[\"L\",\"C\",\"A\"]"), recipe.get("pattern"));
        assertEquals(JsonParser.parseString("[{\"type\":\"neoforge:mod_loaded\",\"modid\":\"create\"}]"),
                recipe.get("neoforge:conditions"));
        JsonObject key = recipe.getAsJsonObject("key");
        assertEquals("create:redstone_link", key.getAsJsonObject("L").get("item").getAsString());
        assertEquals("minecraft:chain", key.getAsJsonObject("C").get("item").getAsString());
        assertEquals("create:andesite_alloy", key.getAsJsonObject("A").get("item").getAsString());
        JsonObject result = recipe.getAsJsonObject("result");
        assertEquals(ID, result.get("id").getAsString());
        assertEquals(1, result.get("count").getAsInt());
    }

    @Test
    void lootTagAndTranslationsUseTheRegisteredId() throws IOException {
        JsonObject loot = json("/data/dimblend_blocks/loot_table/blocks/pull_ring_switch.json");
        var pool = loot.getAsJsonArray("pools").get(0).getAsJsonObject();
        var lootEntry = pool.getAsJsonArray("entries").get(0).getAsJsonObject();
        assertEquals("minecraft:item", lootEntry.get("type").getAsString());
        assertEquals(ID, lootEntry.get("name").getAsString());
        assertEquals(1, pool.get("rolls").getAsInt());

        var values = json("/data/minecraft/tags/block/mineable/pickaxe.json").getAsJsonArray("values");
        assertTrue(values.contains(JsonParser.parseString("{\"id\":\"" + ID + "\",\"required\":false}")));
        for (var translation : Map.of("en_us", "Pull-Ring Switch", "zh_cn", "拉环开关", "zh_tw", "拉環開關").entrySet()) {
            assertEquals(translation.getValue(), json(ASSETS + "lang/" + translation.getKey() + ".json")
                    .get("block.dimblend_blocks.pull_ring_switch").getAsString());
        }
    }

    @Test
    void staticModelsHaveTheRightBasePlatesAndYawForBothPowerStates() throws IOException {
        var variants = json(ASSETS + "blockstates/pull_ring_switch.json").getAsJsonObject("variants");
        var facings = List.of("north", "east", "south", "west");
        for (int i = 0; i < facings.size(); i++) {
            for (boolean powered : new boolean[] {false, true}) {
                var variant = variants.getAsJsonObject("facing=" + facings.get(i) + ",powered=" + powered);
                assertEquals("dimblend_blocks:block/pull_ring_switch/base" + (powered ? "_powered" : ""),
                        variant.get("model").getAsString());
                assertEquals(90 * i, variant.has("y") ? variant.get("y").getAsInt() : 0);
            }
        }
        var base = json(MODELS + "base.json");
        assertEquals("create:block/redstone_bridge", base.getAsJsonObject("textures").get("bridge").getAsString());
        assertEquals("create:block/redstone_bridge_powered",
                json(MODELS + "base_powered.json").getAsJsonObject("textures").get("bridge").getAsString());
        assertElement(base, "[2,13,2]", "[14,14,14]");
        assertElement(base, "[2,14,2]", "[3,16,14]");
        assertElement(base, "[13,14,2]", "[14,16,14]");
        assertElement(base, "[6,12.5,2.5]", "[10,13,6.5]");
        assertElement(base, "[6,12.5,9.5]", "[10,13,13.5]");
        assertElement(base, "[7,12,7]", "[9,13,9]");
    }

    @Test
    void movingModelsUseTiledVanillaChainAndAHollowRing() throws IOException {
        var chain = json(MODELS + "chain.json");
        assertEquals("minecraft:block/chain", chain.getAsJsonObject("textures").get("chain").getAsString());
        assertElement(chain, "[6.5,-4,8]", "[9.5,12,8]");
        assertElement(chain, "[8,-4,6.5]", "[8,12,9.5]");
        assertElement(chain, "[6.5,12,8]", "[9.5,18,8]");
        assertElement(chain, "[8,12,6.5]", "[8,18,9.5]");
        for (var element : chain.getAsJsonArray("elements")) {
            var rotation = element.getAsJsonObject().getAsJsonObject("rotation");
            assertEquals("y", rotation.get("axis").getAsString());
            assertEquals(45, rotation.get("angle").getAsInt());
        }

        var handle = json(MODELS + "handle.json");
        assertElement(handle, "[4,-8,7]", "[12,-7,9]");
        assertElement(handle, "[4,-7,7]", "[5,-5,9]");
        assertElement(handle, "[11,-7,7]", "[12,-5,9]");
        assertElement(handle, "[4,-5,7]", "[12,-4,9]");
        assertEquals(4, handle.getAsJsonArray("elements").size());

        var item = json(ASSETS + "models/item/pull_ring_switch.json");
        assertElement(item, "[6.5,-4,8]", "[9.5,12,8]");
        assertElement(item, "[4,-8,7]", "[12,-7,9]");
        assertElement(item, "[2,13,2]", "[14,14,14]");
        assertTrue(item.getAsJsonObject("display").has("gui"));

        for (String texture : List.of("handle", "plate_blue", "plate_red")) {
            try (var input = resource(ASSETS + "textures/block/pull_ring_switch/" + texture + ".png")) {
                var image = ImageIO.read(input);
                assertNotNull(image);
                assertEquals(16, image.getWidth());
                assertEquals(16, image.getHeight());
                assertTrue(image.getRGB(0, 0) != image.getRGB(1, 0), "Texture needs a tonal ramp: " + texture);
            }
        }
    }

    private static void assertElement(JsonObject model, String from, String to) {
        var start = JsonParser.parseString(from);
        var end = JsonParser.parseString(to);
        assertTrue(model.getAsJsonArray("elements").asList().stream().map(element -> element.getAsJsonObject())
                .anyMatch(element -> start.equals(element.get("from")) && end.equals(element.get("to"))),
                "Missing model element " + from + " to " + to);
    }

    private static InputStream resource(String path) {
        var input = PullRingSwitchAssetsTest.class.getResourceAsStream(path);
        assertNotNull(input, path);
        return input;
    }

    private static JsonObject json(String path) throws IOException {
        try (var reader = new InputStreamReader(resource(path), StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }
}
