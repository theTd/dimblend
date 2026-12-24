package dimblend.experience.compat.cdg;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import com.jesz.createdieselgenerators.fuel_type.FuelType;
import com.jesz.createdieselgenerators.fuel_type.FuelType.PerEngineProperties;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.neoforged.fml.loading.LoadingModList;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** 单测不应用 mixin；{@code FuelType} 三个出口的实际改写由 CdgSmallEngineBalanceGameTests 验证。 */
class CdgSmallEngineBalanceTest {

    /** 折半后最小柴油引擎的目标值：转速 / 应力 / mB/t。 */
    private static final Map<String, PerEngineProperties> TARGETS = Map.of(
            "biodiesel", new PerEngineProperties(48.0F, 3072.0F, 0.025F),
            "diesel", new PerEngineProperties(48.0F, 4096.0F, 0.025F),
            "ethanol", new PerEngineProperties(48.0F, 1536.0F, 0.025F),
            "gasoline", new PerEngineProperties(48.0F, 3072.0F, 0.025F),
            "plantoil", new PerEngineProperties(37.0F, 1280.0F, 0.025F));

    @BeforeAll
    static void bootstrapMinecraft() {
        if (LoadingModList.get() == null) {
            LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        }
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void everyBundledFuelHitsItsTarget() throws IOException {
        for (var target : TARGETS.entrySet()) {
            assertEquals(target.getValue(),
                    CdgSmallEngineBalance.smallEngine(bundled(target.getKey(), "normal"),
                            bundled(target.getKey(), "modular")),
                    target.getKey());
        }
    }

    @Test
    void missingModularKeepsTheOriginal() {
        var original = new PerEngineProperties(96.0F, 6144.0F, 0.05F);
        assertSame(original, CdgSmallEngineBalance.smallEngine(original, null));
        assertNull(CdgSmallEngineBalance.smallEngine(null, null));
    }

    @Test
    void emptyFuelStaysZeroAndNotFlammable() {
        var halved = CdgSmallEngineBalance.smallEngine(FuelType.EMPTY.normal(), FuelType.EMPTY.modular());
        assertEquals(new PerEngineProperties(0.0F, 0.0F, 0.0F), halved);
        assertFalse(withNormal(halved, FuelType.EMPTY.modular()).isFlammable());
    }

    @Test
    void halvedFuelsStayFlammable() throws IOException {
        for (String fuel : TARGETS.keySet()) {
            var modular = bundled(fuel, "modular");
            var halved = CdgSmallEngineBalance.smallEngine(bundled(fuel, "normal"), modular);
            assertTrue(withNormal(halved, modular).isFlammable(), fuel);
        }
    }

    @Test
    void reapplyingToASyncedFuelDoesNotHalveTwice() {
        var modular = new PerEngineProperties(96.0F, 8192.0F, 0.05F);
        var server = CdgSmallEngineBalance.smallEngine(new PerEngineProperties(96.0F, 6144.0F, 0.05F), modular);
        assertEquals(server, CdgSmallEngineBalance.smallEngine(server, modular));
    }

    @Test
    void turbochargerMultipliesTheHalvedRating() {
        // 与 CDG 引擎同式：容量 = strength×倍率 / (speed×倍率)，涡轮抬的是转速，最大应力随之 ×1.5
        var diesel = CdgSmallEngineBalance.smallEngine(null, new PerEngineProperties(96.0F, 8192.0F, 0.05F));
        float turbo = 1.5F;
        float ratedSpeed = diesel.speed() * turbo;
        float capacity = diesel.strength() * turbo / ratedSpeed;
        assertEquals(72.0F, ratedSpeed);
        assertEquals(6144.0F, CdgStressMath.maxStress(capacity, ratedSpeed), 0.01F);
    }

    /** 读 CDG 1.3.15 jar 自带的燃料数据，上游改数值时本测试会红。 */
    private static PerEngineProperties bundled(String fuel, String engine) throws IOException {
        String path = "/data/createdieselgenerators/createdieselgenerators/fuel_type/" + fuel + ".json";
        try (var stream = FuelType.class.getResourceAsStream(path)) {
            var json = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8))
                    .getAsJsonObject().getAsJsonObject(engine);
            return new PerEngineProperties(json.get("speed").getAsFloat(), json.get("strength").getAsFloat(),
                    json.get("burn_rate").getAsFloat());
        }
    }

    private static FuelType withNormal(PerEngineProperties normal, PerEngineProperties modular) {
        return new FuelType(null, normal, modular, modular, 1.0F, 1.0F);
    }
}
