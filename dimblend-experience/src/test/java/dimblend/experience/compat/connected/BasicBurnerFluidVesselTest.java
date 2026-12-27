package dimblend.experience.compat.connected;

import static dimblend.experience.audit.MixinSourceContractSupport.*;
import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import java.io.IOException;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

class BasicBurnerFluidVesselTest {
    @Test
    void onlyNormalHorizontalVesselNeedsAnAdditionalRule() {
        assertTrue(BasicBurnerFluidVessel.accepts(ResourceLocation.parse("create_connected:fluid_vessel")));
        for (String id : List.of("create:basin", "create:fluid_tank", "createpropulsion:platinum_fluid_tank",
                "other:fluid_vessel", "create_connected:creative_fluid_vessel")) {
            assertFalse(BasicBurnerFluidVessel.accepts(ResourceLocation.parse(id)), id);
        }
    }

    @Test
    void allFourBoilerHooksAreGatedCancellableAndHaveExactlyOneTarget() throws IOException {
        String root = "src/main/java/dimblend/experience/mixin/";
        var entries = JsonParser.parseString(readSource("src/main/resources/dimblend_experience.mixins.json"))
                .getAsJsonObject().getAsJsonArray("mixins");
        String plugin = stripComments(readSource(root + "DimBlendMixinPlugin.java"));
        assertTrue(plugin.contains("isLoaded(\"createlowheated\") && isLoaded(\"create_connected\")"));
        assertTrue(plugin.contains("isLoaded(\"create\") && isLoaded(\"createpropulsion\")"));
        for (String name : List.of("compat.connected.BasicBurnerFluidVesselMixin", "compat.create.PlatinumTankSteamEngineMixin",
                "compat.create.PlatinumTankWhistleMixin", "compat.create.PlatinumTankBoilerMixin")) {
            assertTrue(entries.contains(new JsonPrimitive(name)), name);
            assertTrue(plugin.contains("." + name + "\""), name);
            String source = stripComments(readSource(root + name.replace('.', '/') + ".java"));
            assertTrue(source.contains("@Mixin("), name);
            assertTrue(findInjectCallbackProblems(source).isEmpty(), name);
            int start = source.indexOf('(', source.indexOf("@Inject("));
            String inject = source.substring(start, matching(source, start, '(', ')'));
            assertTrue(inject.contains("cancellable = true"), name);
            assertTrue(inject.contains("require = 1, allow = 1"), name);
            assertFalse(source.contains(".clone()"), name);
            assertFalse(source.contains("import zeh.createlowheated."), name);
            assertFalse(source.contains("import dev.propulsionteam."), name);
        }
        assertFalse(BasicBurnerFluidVessel.class.getPackageName().contains(".mixin."));
        assertFalse(dimblend.experience.compat.create.PlatinumFluidTankBoilerRules.class.getPackageName().contains(".mixin."));
    }
}
