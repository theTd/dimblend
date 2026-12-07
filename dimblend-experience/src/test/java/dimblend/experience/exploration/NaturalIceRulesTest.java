package dimblend.experience.exploration;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

class NaturalIceRulesTest {

    @Test
    void waterPlacementMatchesVanillaGeometry() {
        assertTrue(NaturalIceRules.meltsIntoWater(false, true, false));
        assertTrue(NaturalIceRules.meltsIntoWater(false, false, true));
        assertFalse(NaturalIceRules.meltsIntoWater(false, false, false));
        assertFalse(NaturalIceRules.meltsIntoWater(true, true, true),
                "ultra-warm dimensions must remove natural ice without water");
    }

    @Test
    void vanillaIceLootTableIsEmpty() throws Exception {
        try (InputStream in = NaturalIceRulesTest.class.getResourceAsStream(
                "/data/minecraft/loot_table/blocks/ice.json")) {
            assertNotNull(in, "the mod must ship an override for minecraft:blocks/ice");
            try (Reader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
                JsonObject table = JsonParser.parseReader(reader).getAsJsonObject();
                assertTrue(table.has("pools"), "loot table must declare pools");
                assertTrue(table.getAsJsonArray("pools").isEmpty(),
                        "natural ice must never roll an item, including silk touch");
            }
        }
    }
}
