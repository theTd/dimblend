package dimblend.experience.compat.create.stockkeeperrequest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.experience.audit.MixinSourceContractSupport;
import java.io.IOException;
import org.junit.jupiter.api.Test;

/**
 * Static contract for the R2-D Ctrl step mixin on Create's {@code StockKeeperRequestScreen}.
 *
 * <p>Verified against the modpack's {@code create-1.21.1-6.0.10.jar} with {@code javap -p -c}:
 * {@code mouseClicked(DDI)Z} has exactly one {@code bipush 10} (offset 1003) and
 * {@code mouseScrolled(DDDD)Z} has exactly one {@code bipush 10} (offset 321), both right after
 * {@code hasControlDown()}. Headless JUnit never applies mixins, so this test pins the source
 * shape, the client-list registration and the plugin gate.</p>
 */
class StockKeeperCtrlStepMixinContractTest {

    private static final String MIXIN_SOURCE = "src/main/java/dimblend/experience/mixin/compat/create/"
            + "stockkeeperrequest/StockKeeperRequestScreenCtrlStepMixin.java";
    private static final String MIXIN_ID = "compat.create.stockkeeperrequest.StockKeeperRequestScreenCtrlStepMixin";

    @Test
    void ctrlStepMixinReplacesTheSingleTenConstantInBothMouseMethods() throws IOException {
        String stripped = MixinSourceContractSupport.stripComments(
                MixinSourceContractSupport.readSource(MIXIN_SOURCE));
        assertTrue(stripped.contains("@Mixin(StockKeeperRequestScreen.class)"),
                "must target Create's StockKeeperRequestScreen");
        assertTrue(stripped.contains(
                        "@ModifyConstant(method = \"mouseClicked(DDI)Z\", constant = @Constant(intValue = 10), "
                                + "require = 1, allow = 1)"),
                "mouseClicked(DDI)Z must pin its single bipush 10 with require = 1, allow = 1");
        assertTrue(stripped.contains(
                        "@ModifyConstant(method = \"mouseScrolled(DDDD)Z\", constant = @Constant(intValue = 10), "
                                + "require = 1, allow = 1)"),
                "mouseScrolled(DDDD)Z must pin its single bipush 10 with require = 1, allow = 1");
        assertTrue(stripped.contains("private int dimblend$ctrlClickStep(int original)"),
                "handler must be a private instance method");
        assertTrue(stripped.contains("private int dimblend$ctrlScrollStep(int original)"),
                "handler must be a private instance method");
        assertFalse(stripped.contains("static"),
                "no static mixin members: static fields crash apply and static handlers merge into the target");
        assertEquals(2, countOf(stripped, "return 8;"), "both Ctrl steps must become 8");
    }

    @Test
    void ctrlStepMixinIsRegisteredOnClientListAndGatedOnCreate() throws IOException {
        String json = MixinSourceContractSupport.readSource("src/main/resources/dimblend_experience.mixins.json");
        int commonStart = json.indexOf("\"mixins\"");
        int clientStart = json.indexOf("\"client\"");
        int injectorsStart = json.indexOf("\"injectors\"");
        assertTrue(commonStart > 0 && clientStart > commonStart && injectorsStart > clientStart,
                "expected mixins / client / injectors sections in mixins.json");
        int listed = json.indexOf("\"" + MIXIN_ID + "\"");
        assertTrue(listed > clientStart && listed < injectorsStart,
                "mixin must be listed in the client list (it touches a client Screen)");
        assertFalse(json.substring(commonStart, clientStart).contains("\"" + MIXIN_ID + "\""),
                "client-only mixin must not be in the common mixins list");

        String plugin = MixinSourceContractSupport.stripComments(
                MixinSourceContractSupport.readSource("src/main/java/dimblend/experience/mixin/DimBlendMixinPlugin.java"));
        int gate = plugin.indexOf("StockKeeperRequestScreenCtrlStepMixin");
        assertTrue(gate > 0, "DimBlendMixinPlugin must gate the Ctrl step mixin");
        int gateEnd = plugin.indexOf('}', gate);
        assertTrue(gateEnd > gate, "gate block must terminate");
        String gateText = plugin.substring(gate, gateEnd);
        assertTrue(gateText.contains("isLoaded(\"create\")"), "gate must require Create");
        assertTrue(gateText.contains(
                        "classPresent(\"com.simibubi.create.content.logistics.stockTicker.StockKeeperRequestScreen\")"),
                "gate must require the target class to be present");
    }

    private static int countOf(String text, String needle) {
        int count = 0;
        int from = 0;
        while (true) {
            int hit = text.indexOf(needle, from);
            if (hit < 0) {
                return count;
            }
            count++;
            from = hit + needle.length();
        }
    }
}