package dimblend.experience.exploration;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

class FarmlandMaintainRulesTest {

    @Test
    void truthTableCoversVanillaTagCropsTagAndCropBlockFallback() {
        assertFalse(FarmlandMaintainRules.shouldMaintain(false, false, false));
        assertTrue(FarmlandMaintainRules.shouldMaintain(true, false, false));
        assertTrue(FarmlandMaintainRules.shouldMaintain(false, true, false));
        assertTrue(FarmlandMaintainRules.shouldMaintain(false, false, true));
        assertTrue(FarmlandMaintainRules.shouldMaintain(true, true, true));
    }

    @Test
    void maintainsFarmlandTagAppendsCropsAndOptionalKaleidoscopeEntries() throws IOException {
        Path tagPath = resolveTagPath();
        JsonObject root = JsonParser.parseString(Files.readString(tagPath, StandardCharsets.UTF_8)).getAsJsonObject();
        assertFalse(root.get("replace").getAsBoolean(), "must append without replacing vanilla maintains_farmland");

        JsonArray values = root.getAsJsonArray("values");
        Set<String> ids = new HashSet<>();
        for (JsonElement element : values) {
            if (element.isJsonPrimitive()) {
                ids.add(element.getAsString());
            } else {
                JsonObject obj = element.getAsJsonObject();
                assertFalse(obj.get("required").getAsBoolean(),
                        "third-party crop tag entry must be optional: " + obj);
                ids.add(obj.get("id").getAsString());
            }
        }
        assertTrue(ids.contains("#minecraft:crops"), "must include #minecraft:crops");
        assertTrue(ids.contains("kaleidoscope_chinesefood:eggplant_crop"));
        assertTrue(ids.contains("kaleidoscope_grilling:onion_crop"));
        assertTrue(ids.contains("kaleidoscope_grilling:sweet_potato_crop"));
    }

    private static Path resolveTagPath() {
        Path direct = Path.of("src/main/resources/data/minecraft/tags/block/maintains_farmland.json");
        if (Files.isRegularFile(direct)) {
            return direct;
        }
        Path nested = Path.of("dimblend-experience/src/main/resources/data/minecraft/tags/block/maintains_farmland.json");
        assertTrue(Files.isRegularFile(nested), "maintains_farmland.json not found");
        return nested;
    }
}
