package dimblend.experience.compat.create;

import static dimblend.experience.audit.MixinSourceContractSupport.readSource;
import static dimblend.experience.audit.MixinSourceContractSupport.stripComments;
import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

class PlatinumFluidTankBoilerRulesTest {
    @Test
    void restrictsOnlyPropulsionPlatinum() {
        assertTrue(PlatinumFluidTankBoilerRules.isPlatinum(ResourceLocation.parse("createpropulsion:platinum_fluid_tank")));
        for (String id : List.of("create:fluid_tank", "create_connected:fluid_vessel",
                "other:platinum_fluid_tank", "createpropulsion:fluid_tank")) {
            assertFalse(PlatinumFluidTankBoilerRules.isPlatinum(ResourceLocation.parse(id)), id);
        }
    }

    @Test
    void noPlatinumInEitherColdSweatTagOrTheExplicitHeatSources() throws IOException {
        for (String tag : List.of("fluid_container_block", "fluid_tank_block")) {
            String path = "/data/create_cold_sweat/tags/block/" + tag + ".json";
            try (var stream = getClass().getResourceAsStream(path)) {
                if (stream == null) {
                    assertEquals("fluid_tank_block", tag);
                    continue;
                }
                assertFalse(new String(stream.readAllBytes(), StandardCharsets.UTF_8).contains("platinum_fluid_tank"));
            }
        }
        for (String file : List.of("ColdSweatHeatSources", "PropulsionHeatCompat")) {
            String code = stripComments(readSource(
                    "src/main/java/dimblend/experience/compat/coldsweat/" + file + ".java"));
            assertFalse(code.contains("platinum_fluid_tank"));
            assertFalse(code.contains("PlatinumFluidTank"));
        }
    }

    @Test
    void staleWhistlesAndSavedBoilerStateCannotReactivatePlatinum() throws IOException {
        String mixin = stripComments(readSource(
                "src/main/java/dimblend/experience/mixin/compat/create/PlatinumTankBoilerMixin.java"));
        assertTrue(mixin.contains("BoilerData;read(Lnet/minecraft/nbt/CompoundTag;I)V"));
        assertTrue(mixin.contains("? new CompoundTag() : boiler"));
        assertTrue(mixin.contains("tank.boiler.clear()"));
        assertTrue(mixin.contains("tank.boiler.attachedWhistles = 0"));
        assertTrue(mixin.contains("refreshCapability();"));
        assertTrue(mixin.contains("ci.cancel()"));
    }
}
