package dimblend.experience.loot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

class FragileIceInsteadOfIceLootModifierTest {

    @Test
    void onlyNaturalIceIsReplaced() {
        assertTrue(FragileIceLootRules.shouldReplace(FragileIceLootRules.NATURAL_ICE_ID, true));
        assertFalse(FragileIceLootRules.shouldReplace("minecraft:packed_ice", true));
        assertFalse(FragileIceLootRules.shouldReplace("minecraft:blue_ice", true));
        assertFalse(FragileIceLootRules.shouldReplace("dimblend_blocks:fragile_ice", true));
        assertFalse(FragileIceLootRules.shouldReplace(FragileIceLootRules.NATURAL_ICE_ID, false),
                "a server without dimblend_blocks must keep the original ice item");
    }

    @Test
    void modifierIsRegisteredGloballyAndTypedCorrectly() throws Exception {
        try (InputStream in = FragileIceInsteadOfIceLootModifierTest.class.getResourceAsStream(
                "/data/dimblend_experience/loot_modifiers/fragile_ice_instead_of_ice.json")) {
            assertNotNull(in, "modifier json must exist");
            try (Reader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
                JsonObject json = JsonParser.parseReader(reader).getAsJsonObject();
                assertEquals("dimblend_experience:fragile_ice_instead_of_ice", json.get("type").getAsString());
                assertTrue(json.getAsJsonArray("conditions").isEmpty(), "modifier must be unconditional");
            }
        }

        try (InputStream in = FragileIceInsteadOfIceLootModifierTest.class.getResourceAsStream(
                "/data/neoforge/loot_modifiers/global_loot_modifiers.json")) {
            assertNotNull(in, "global loot modifier list must exist");
            try (Reader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
                JsonArray entries = JsonParser.parseReader(reader).getAsJsonObject().getAsJsonArray("entries");
                boolean found = false;
                for (var element : entries) {
                    if ("dimblend_experience:fragile_ice_instead_of_ice".equals(element.getAsString())) {
                        found = true;
                    }
                }
                assertTrue(found, "modifier must be listed in global_loot_modifiers.json");
            }
        }
    }

    @Test
    void fragileIceIdMatchesTheBlocksModule() {
        assertEquals("dimblend_blocks:fragile_ice", FragileIceLootRules.FRAGILE_ICE_ID);
    }
}
