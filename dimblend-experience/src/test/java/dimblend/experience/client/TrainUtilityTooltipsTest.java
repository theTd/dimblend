package dimblend.experience.client;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

class TrainUtilityTooltipsTest {
    @Test
    void matchesAllSevenLiftWingsAndSails() {
        for (String path : List.of("wing", "tempered_wing", "copycat_wing", "copycat_wing_8", "copycat_wing_12")) {
            assertTrue(TrainUtilityTooltips.isTrainWing(ResourceLocation.parse("createpropulsion:" + path)), path);
        }
        for (String id : List.of("create:white_sail", "create:sail_frame")) {
            assertTrue(TrainUtilityTooltips.isTrainWing(ResourceLocation.parse(id)), id);
        }
        for (String id : List.of("simulated:white_symmetric_sail",
                "createpropulsion:thruster", "createpropulsion:creative_vector_thruster",
                "createpropulsion:copycat_wing_16", "other:wing", "minecraft:elytra")) {
            assertFalse(TrainUtilityTooltips.isTrainWing(ResourceLocation.parse(id)), id);
        }
    }

    @Test
    void diagramAndWingTranslationsPreserveTuningLabels() throws IOException {
        checkLanguage("zh_cn", "行进扰动", "转向架推进", "转向架刹车", "用于列车时 车速越快 车厢越轻",
                "列车随机晃动附加横向力", "默认：100 pN。范围：0-1000 pN，精度：1。设为 0 时不施加附加横向力。");
        checkLanguage("zh_tw", "行進擾動", "轉向架推進", "轉向架煞車", "用於列車時 車速越快 車廂越輕",
                null, null);
        checkLanguage("en_us", "Travel Disturbance", "Bogie Drive", "Bogie Brake",
                "On trains, the faster you go, the lighter the carriage feels.",
                "Train lateral force", "Default: 100 pN. Range: 0-1000 pN, step: 1. 0 disables lateral force.");
    }

    private void checkLanguage(String locale, String travel, String drive, String brake, String wing,
                               String shake, String description) throws IOException {
        try (var stream = getClass().getResourceAsStream("/assets/dimblend_experience/lang/" + locale + ".json")) {
            assertNotNull(stream, locale);
            var language = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
            assertEquals(travel, language.get("force_group.dimblend_experience.lateral_force").getAsString());
            assertEquals(drive, language.get("force_group.dimblend_experience.bogey_drive").getAsString());
            assertEquals(brake, language.get("force_group.dimblend_experience.bogey_brake").getAsString());
            assertEquals(wing, language.get("tooltip.dimblend_experience.wing.train").getAsString());
            String key = "screen.dimblend_experience.tuning.shake_force";
            if (shake == null) {
                assertFalse(language.has(key));
                assertFalse(language.has(key + ".description"));
            } else {
                assertEquals(shake, language.get(key).getAsString());
                assertEquals(description, language.get(key + ".description").getAsString());
            }
        }
    }
}
