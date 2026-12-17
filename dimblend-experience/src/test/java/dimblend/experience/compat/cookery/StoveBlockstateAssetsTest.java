package dimblend.experience.compat.cookery;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Verifies the built-in {@code stove_smoldering_overrides} client resource pack: {@code pack.mcmeta},
 * all 5 stove override blockstates (16 variants each), backing smoldering model files, and 3-locale
 * Jade/pack translation keys.
 */
class StoveBlockstateAssetsTest {

    private static final String PACK_ROOT = "/resourcepacks/stove_smoldering_overrides/";

    private record StoveSpec(
            String modId,
            String blockName,
            String unlitModel,
            String litModel,
            String smolderingModelPath) {
    }

    private static final List<StoveSpec> ALL_STOVES = List.of(
            new StoveSpec(
                    "kaleidoscope_cookery", "stove",
                    "kaleidoscope_cookery:block/stove",
                    "kaleidoscope_cookery:block/stove_lit",
                    "stove_smoldering"),
            new StoveSpec(
                    "kaleidoscope_nether", "nether_stove",
                    "kaleidoscope_nether:block/nether_stove",
                    "kaleidoscope_nether:block/nether_stove_lit",
                    "nether_stove_smoldering"),
            new StoveSpec(
                    "kaleidoscope_sculk", "deepslate_stove",
                    "kaleidoscope_sculk:block/deepslate_stove/deepslate_stove",
                    "kaleidoscope_sculk:block/deepslate_stove/deepslate_stove_lit",
                    "deepslate_stove_smoldering"),
            new StoveSpec(
                    "kaleidoscope_twilight", "twilight_stove",
                    "kaleidoscope_twilight:block/twilight_stove",
                    "kaleidoscope_twilight:block/twilight_stove_lit",
                    "twilight_stove_smoldering"),
            new StoveSpec(
                    "kaleidoscope_end", "end_stove",
                    "kaleidoscope_end:block/end_stove",
                    "kaleidoscope_end:block/end_stove_lit",
                    "end_stove_smoldering"));

    private static JsonObject readJson(String path) {
        try (InputStream stream = StoveBlockstateAssetsTest.class.getResourceAsStream(path)) {
            assertNotNull(stream, "Missing resource: " + path);
            return JsonParser.parseReader(new InputStreamReader(stream, UTF_8)).getAsJsonObject();
        } catch (IOException failure) {
            throw new AssertionError("Failed reading " + path, failure);
        }
    }

    @Test
    void packMetaUsesClientResourcesFormat34() {
        JsonObject mcmeta = readJson(PACK_ROOT + "pack.mcmeta");
        JsonObject pack = mcmeta.getAsJsonObject("pack");
        assertNotNull(pack);
        assertEquals(34, pack.get("pack_format").getAsInt());
    }

    @Test
    void allFiveStoveBlockstatesCoverAllSixteenVariantsWithExactModelsAndRotations() {
        for (StoveSpec spec : ALL_STOVES) {
            String blockstatePath = PACK_ROOT + "assets/" + spec.modId() + "/blockstates/" + spec.blockName() + ".json";
            JsonObject variants = readJson(blockstatePath).getAsJsonObject("variants");
            assertNotNull(variants, blockstatePath);
            assertEquals(16, variants.size(), blockstatePath + " must define all 16 facing x lit x smoldering variants");

            // Confirm our referenced smoldering block model exists in dimblend_experience assets.
            JsonObject smolderingModel = readJson(
                    "/assets/dimblend_experience/models/block/" + spec.smolderingModelPath() + ".json");
            assertNotNull(smolderingModel);

            for (String facing : List.of("north", "east", "south", "west")) {
                int expectedY = switch (facing) {
                    case "east" -> 90;
                    case "south" -> 180;
                    case "west" -> 270;
                    default -> 0;
                };
                for (boolean lit : List.of(false, true)) {
                    for (boolean smoldering : List.of(false, true)) {
                        String key = "facing=" + facing + ",lit=" + lit + ",smoldering=" + smoldering;
                        JsonObject variant = variants.getAsJsonObject(key);
                        assertNotNull(variant, blockstatePath + " missing variant " + key);
                        String expectedModel = lit
                                ? spec.litModel()
                                : (smoldering
                                        ? "dimblend_experience:block/" + spec.smolderingModelPath()
                                        : spec.unlitModel());
                        assertEquals(expectedModel, variant.get("model").getAsString(),
                                blockstatePath + " " + key);
                        if (expectedY == 0) {
                            assertFalse(variant.has("y"), blockstatePath + " " + key + " north should omit y");
                        } else {
                            assertEquals(expectedY, variant.get("y").getAsInt(), blockstatePath + " " + key);
                        }
                    }
                }
            }
        }
    }

    @Test
    void stoveJadeAndPackLangKeysExistInAllThreeLocales() {
        for (String locale : List.of("zh_cn", "zh_tw", "en_us")) {
            JsonObject lang = readJson("/assets/dimblend_experience/lang/" + locale + ".json");
            for (String key : List.of(
                    "config.jade.plugin_dimblend_experience.stove_fuel",
                    "jade.dimblend_experience.stove.fuel_remaining",
                    "jade.dimblend_experience.stove.smoldering",
                    "pack.dimblend_experience.stove_smoldering_overrides")) {
                assertTrue(lang.has(key), locale + " missing key " + key);
                assertFalse(lang.get(key).getAsString().isBlank(), locale + " blank value for " + key);
            }
        }
        JsonObject zhCn = readJson("/assets/dimblend_experience/lang/zh_cn.json");
        assertEquals("焖烧（需要添加燃料）", zhCn.get("jade.dimblend_experience.stove.smoldering").getAsString());
    }
}
