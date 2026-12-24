package dimblend.experience.compat.jei;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import dimblend.experience.compat.jei.CdgDieselEngineJeiFormatting.BurnRateUnit;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.SharedConstants;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.fml.loading.LoadingModList;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class CdgDieselEngineJeiFormattingTest {

    @BeforeAll
    static void bootstrapMinecraft() {
        if (LoadingModList.get() == null) {
            LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        }
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void burnRateDefaultsToPerSecond() {
        assertEquals("0.5 mB/s", CdgDieselEngineJeiFormatting.burnRate(0.025F));
        assertEquals("1 mB/s", CdgDieselEngineJeiFormatting.burnRate(0.05F));
        assertEquals("0.667 mB/s", CdgDieselEngineJeiFormatting.burnRate(1.0F / 30.0F));
        assertEquals("0 mB/s", CdgDieselEngineJeiFormatting.burnRate(0.0F));
    }

    @Test
    void burnRateUnitCanBeSwitched() {
        assertEquals("0.025 mB/t", CdgDieselEngineJeiFormatting.burnRate(0.025F, BurnRateUnit.PER_TICK));
        assertEquals("0.5 mB/s (0.025 mB/t)", CdgDieselEngineJeiFormatting.burnRate(0.025F, BurnRateUnit.BOTH));
    }

    @Test
    void stressAndSpeedAreGroupedAndKeepOnlyRealFractions() {
        assertEquals("4,096 SU", CdgDieselEngineJeiFormatting.stress(4096.0F));
        assertEquals("16,384 SU", CdgDieselEngineJeiFormatting.stress(16384.0F));
        assertEquals("48 RPM", CdgDieselEngineJeiFormatting.speed(48.0F));
        // 数据包燃料的模块转速为奇数时，折半值带 .5，如实显示
        assertEquals("37.5 RPM", CdgDieselEngineJeiFormatting.speed(37.5F));
        assertEquals("1.5", CdgDieselEngineJeiFormatting.multiplier(1.5));
        assertEquals("2", CdgDieselEngineJeiFormatting.multiplier(2.0));
    }

    @Test
    void numbersIgnoreTheSystemLocale() {
        Locale previous = Locale.getDefault();
        try {
            Locale.setDefault(Locale.GERMANY);
            assertEquals("4,096 SU", CdgDieselEngineJeiFormatting.stress(4096.0F));
            assertEquals("0.5 mB/s", CdgDieselEngineJeiFormatting.burnRate(0.025F));
        } finally {
            Locale.setDefault(previous);
        }
    }

    @Test
    void unusableFuelsAreDroppedAndTheRestSortedByStressThenId() {
        List<Fluid> fluids = List.of(Fluids.LAVA);
        var sorted = CdgDieselEngineJeiFormatting.usableFuels(List.of(
                fuel("plantoil", fluids, 37.0F, 1280.0F),
                fuel("gasoline", fluids, 48.0F, 3072.0F),
                fuel("no_speed", fluids, 0.0F, 9999.0F),
                fuel("no_stress", fluids, 48.0F, 0.0F),
                fuel("no_fluid", List.of(), 48.0F, 9999.0F),
                fuel("biodiesel", fluids, 48.0F, 3072.0F),
                fuel("diesel", fluids, 48.0F, 4096.0F)));
        assertEquals(List.of("diesel", "biodiesel", "gasoline", "plantoil"),
                sorted.stream().map(entry -> entry.id().getPath()).toList());
    }

    @Test
    void enginesHaveDistinctCategoriesAndOnlyTheHugeOneRejectsTurbochargers() {
        assertEquals(List.of("cdg_diesel_engine_fuel", "cdg_modular_diesel_engine_fuel",
                        "cdg_huge_diesel_engine_fuel"),
                Arrays.stream(CdgDieselEngineKind.values()).map(kind -> kind.id).toList());
        assertTrue(CdgDieselEngineKind.NORMAL.acceptsTurbocharger);
        assertTrue(CdgDieselEngineKind.MODULAR.acceptsTurbocharger);
        assertFalse(CdgDieselEngineKind.HUGE.acceptsTurbocharger);
    }

    @Test
    void everyKeyIsTranslatedInAllThreeLanguages() throws IOException {
        List<String> withArgument = List.of(CdgDieselEngineJeiFormatting.STRESS_KEY,
                CdgDieselEngineJeiFormatting.SPEED_KEY, CdgDieselEngineJeiFormatting.BURN_RATE_KEY,
                CdgDieselEngineJeiFormatting.TURBO_MULTIPLIER_KEY);
        var keys = new HashSet<>(withArgument);
        keys.addAll(List.of(CdgDieselEngineJeiFormatting.TURBO_KEY, CdgDieselEngineJeiFormatting.NO_TURBO_KEY));
        for (CdgDieselEngineKind kind : CdgDieselEngineKind.values()) {
            keys.add(kind.titleKey());
            keys.add(kind.ratedHintKey());
        }
        for (String locale : List.of("zh_cn", "en_us", "zh_tw")) {
            var lang = JsonParser.parseString(Files.readString(langFile(locale), StandardCharsets.UTF_8))
                    .getAsJsonObject();
            var missing = new ArrayList<String>();
            for (String key : keys) {
                String text = lang.has(key) ? lang.get(key).getAsString() : "";
                if (text.isBlank() || text.contains("\uFFFD") || text.contains("%s") != withArgument.contains(key)) {
                    missing.add(key + "=" + text);
                }
            }
            assertEquals(List.of(), missing, locale);
        }
        assertEquals("最大应力: %s", JsonParser.parseString(Files.readString(langFile("zh_cn"),
                StandardCharsets.UTF_8)).getAsJsonObject().get(CdgDieselEngineJeiFormatting.STRESS_KEY).getAsString());
    }

    private static DieselEngineFuelEntry fuel(String id, List<Fluid> fluids, float speed, float strength) {
        return new DieselEngineFuelEntry(ResourceLocation.fromNamespaceAndPath("test", id), fluids, speed, strength,
                0.025F);
    }

    private static Path langFile(String locale) {
        Path file = Path.of("src/main/resources/assets/dimblend_experience/lang/" + locale + ".json");
        return Files.exists(file) ? file : Path.of("dimblend-experience").resolve(file);
    }
}
