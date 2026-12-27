package dimblend.experience.compat.coldsweat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

class FluidContainerTagTest {
    @Test
    void appendsOnlyTheThreeOptionalSurvivalContainers() throws IOException {
        String path = "/data/create_cold_sweat/tags/block/fluid_container_block.json";
        try (var stream = getClass().getResourceAsStream(path)) {
            assertNotNull(stream, path);
            var tag = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
            assertEquals(new JsonPrimitive(false), tag.get("replace"));
            var entries = tag.getAsJsonArray("values");
            assertEquals(3, entries.size());
            var ids = new HashSet<String>();
            for (var entry : entries) {
                assertEquals(new JsonPrimitive(false), entry.getAsJsonObject().get("required"));
                ids.add(entry.getAsJsonObject().get("id").getAsString());
            }
            assertFalse(ids.contains("create_connected:creative_fluid_vessel"));
            assertEquals(Set.of("create_connected:fluid_vessel", "fluid:gutter_outlet", "fluid:smart_gutter_outlet"), ids);
        }
    }
}
