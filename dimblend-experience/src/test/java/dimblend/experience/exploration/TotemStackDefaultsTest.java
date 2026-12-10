package dimblend.experience.exploration;

import com.google.gson.JsonParser;
import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import net.neoforged.fml.loading.LoadingModList;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStreamReader;
import java.util.List;
import java.util.Map;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class TotemStackDefaultsTest {
    @BeforeAll
    static void bootstrapMinecraft() {
        if (LoadingModList.get() == null) {
            LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        }
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void defaultsSetBothNameAndStackSize() {
        var builder = DataComponentPatch.builder();
        TotemStackDefaults.applyDefaults(builder);
        var defaults = builder.build();
        assertEquals(Component.translatable("item.dimblend_experience.safe_totem"),
                defaults.get(DataComponents.ITEM_NAME).orElseThrow());
        assertEquals(16, defaults.get(DataComponents.MAX_STACK_SIZE).orElseThrow());
    }

    @Test
    void translatedNameExistsInAllThreeLocales() throws IOException {
        for (var locale : Map.of("en_us", "Safe Totem", "zh_cn", "保险箱图腾", "zh_tw", "保險箱圖騰").entrySet()) {
            String path = "/assets/dimblend_experience/lang/" + locale.getKey() + ".json";
            try (var stream = getClass().getResourceAsStream(path)) {
                assertNotNull(stream, path);
                var names = JsonParser.parseReader(new InputStreamReader(stream, UTF_8)).getAsJsonObject();
                assertEquals(locale.getValue(), names.get(TotemStackDefaults.NAME_KEY).getAsString(), path);
            }
        }
    }
}
