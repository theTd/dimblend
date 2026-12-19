package dimblend.experience.compat.water;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dimblend.experience.audit.MixinSourceContractSupport;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 批次 1220（Q5 {@code void_all_water_open_end}）静态契约：
 * <ul>
 *   <li>{@code OpenEndedPipeWaterVoidMixin} 在 {@code OpenEndedPipe$OpenEndFluidHandler#fill} 的
 *       {@code HEAD} 以 {@code cancellable = true} 短路水（{@code require = 1, allow = 1, remap = false}），
 *       不碰 {@code drainInner} / {@code removeFluidFromSpace}（抽水功能不受影响）；</li>
 *   <li>{@code FluidRoutingWaterMixin#dimblend$pruneBeforeSplitting} 对 {@code OpenEndedPipe} 目标直接放行
 *       （{@code return false}，不再调用 {@code PipeWaterStatus.reject}）；</li>
 *   <li>mixin 登记在 {@code mixins}（common）列表并在 {@code DimBlendMixinPlugin} 里 Create + 目标类门控，
 *       且该门控排在 {@code .compat.water.} 兜底组之前（兜底要求 YAT）。</li>
 * </ul>
 */
class OpenEndedPipeWaterVoidContractTest {

    private static final String MIXIN_SOURCE =
            "src/main/java/dimblend/experience/mixin/compat/water/OpenEndedPipeWaterVoidMixin.java";
    private static final String ROUTING_SOURCE =
            "src/main/java/dimblend/experience/mixin/compat/water/FluidRoutingWaterMixin.java";
    private static final String PLUGIN_SOURCE =
            "src/main/java/dimblend/experience/mixin/DimBlendMixinPlugin.java";
    private static final String FILL_DESCRIPTOR =
            "fill(Lnet/neoforged/neoforge/fluids/FluidStack;Lnet/neoforged/neoforge/fluids/capability/IFluidHandler$FluidAction;)I";

    @Test
    void openEndedWaterVoidMixinShortCircuitsWaterFillAtHeadOnly() throws IOException {
        String raw = MixinSourceContractSupport.readSource(MIXIN_SOURCE);
        String source = MixinSourceContractSupport.stripComments(raw);
        String squashed = squash(source);

        assertTrue(squashed.contains(
                        "@Mixin(targets = \"com.simibubi.create.content.fluids.OpenEndedPipe$OpenEndFluidHandler\", remap = false)"),
                "must target Create's package-private inner handler by string target + remap = false");
        assertTrue(squashed.contains("@Inject(method = \"" + FILL_DESCRIPTOR + "\", "
                        + "at = @At(\"HEAD\"), cancellable = true, remap = false, require = 1, allow = 1)"),
                "must inject at fill HEAD, cancellable, pinned to exactly one match: " + squashed);
        assertTrue(squashed.contains("private void dimblend$voidWaterAtOpenEnd(FluidStack resource, "
                        + "IFluidHandler.FluidAction action, CallbackInfoReturnable<Integer> cir)"),
                "handler must be private instance method with the target parameters + CallbackInfoReturnable");
        assertTrue(source.contains("OpenEndedPipeWaterVoidRules.shouldVoidOpenEndFill(resource)"),
                "decision must go through the unit-tested pure rule");
        assertTrue(source.contains("cir.setReturnValue(OpenEndedPipeWaterVoidRules.voidedFillAmount(resource))"),
                "voided fill returns the full offered amount (same in SIMULATE and EXECUTE)");

        // Simulate: 同排入空的创造模式流体储罐，不写内部罐 / 不调 provideFluidToSpace / 不进世界。
        assertFalse(source.contains("provideFluidToSpace"),
                "water branch must bypass provideFluidToSpace entirely (never places water blocks)");
        assertFalse(source.contains("setBlock("), "mixin itself must never place blocks");
        assertFalse(source.contains("drainInner"), "pull side (drainInner) must not be touched");
        assertFalse(source.contains("removeFluidFromSpace"), "scooping world water must stay untouched");
        assertFalse(source.contains("@Redirect"), "no redirects needed; HEAD short-circuit is enough");
    }

    @Test
    void routingWaveForwardsDirtyWaterIntoOpenEndedPipeWithoutRejection() throws IOException {
        String source = MixinSourceContractSupport.stripComments(
                MixinSourceContractSupport.readSource(ROUTING_SOURCE));
        String squashed = squash(source);

        assertTrue(squashed.contains(
                        "if (pair.getSecond() instanceof OpenEndedPipe) { return false; }"),
                "open-ended pipes must be whitelisted like accepting sinks (no rejection recorded)");
        int openEnd = squashed.indexOf("pair.getSecond() instanceof OpenEndedPipe");
        int reject = squashed.indexOf("PipeWaterStatus.reject(world, face);");
        int accept = squashed.indexOf("WaterRules.acceptsDirtyPipeWater(");
        assertTrue(openEnd >= 0 && accept > openEnd && reject > openEnd,
                "the OpenEndedPipe check must come before the block whitelist and the rejection");
        assertTrue(squashed.contains("require = 1, allow = 1"),
                "the existing @WrapOperation pin counts must stay intact");
    }

    @Test
    void mixinIsRegisteredInTheCommonListAndGatedOnlyOnCreate() throws IOException {
        String json = read("src/main/resources/dimblend_experience.mixins.json");
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        List<String> common = strings(root.getAsJsonArray("mixins"));
        List<String> client = strings(root.getAsJsonArray("client"));

        assertTrue(common.contains("compat.water.OpenEndedPipeWaterVoidMixin"),
                "server-side fluid fill must be in the common mixins list");
        assertFalse(client.contains("compat.water.OpenEndedPipeWaterVoidMixin"),
                "must not be client-only");

        String plugin = MixinSourceContractSupport.stripComments(
                MixinSourceContractSupport.readSource(PLUGIN_SOURCE));
        String squashed = squash(plugin);
        int branch = squashed.indexOf("mixinClassName.endsWith(\".compat.water.OpenEndedPipeWaterVoidMixin\")");
        int fallback = squashed.indexOf("if (mixinClassName.contains(\".compat.water.\"))");
        assertTrue(branch >= 0, "plugin missing the OpenEndedPipeWaterVoidMixin gate branch");
        assertTrue(fallback > branch,
                "explicit branch must precede the .compat.water. fallback (which also requires YAT)");
        int nextBranch = squashed.indexOf("if (mixinClassName", branch + 10);
        assertTrue(nextBranch > branch, "could not delimit the OpenEndedPipeWaterVoidMixin gate branch");
        String branchText = squashed.substring(branch, nextBranch);
        assertTrue(branchText.contains("isLoaded(\"create\")"), "gate must require Create");
        assertTrue(branchText.contains(
                        "classPresent(\"com.simibubi.create.content.fluids.OpenEndedPipe\")"),
                "gate must check the outer OpenEndedPipe class is present");
        assertTrue(branchText.contains(
                        "classPresent(\"com.simibubi.create.content.fluids.OpenEndedPipe$OpenEndFluidHandler\")"),
                "gate must check the inner OpenEndFluidHandler class is present");
        assertFalse(branchText.contains("yet_another_thirst"),
                "water voiding must not depend on YAT being installed");
    }

    @Test
    void gameTestNowAssertsCleanDryOpenEndWithoutRejection() throws IOException {
        String source = read("src/main/java/dimblend/experience/gametest/WaterIntakeVoidGameTests.java");
        int method = source.indexOf("public static void voidIntakePressurizesOpenEndedPipe");
        assertTrue(method > 0);
        int end = source.indexOf("@GameTest", method);
        String body = end > 0 ? source.substring(method, end) : source.substring(method);
        assertTrue(body.contains("openEndState.is(Blocks.AIR)"),
                "open end must remain AIR (no water block placed)");
        assertTrue(body.contains("blocked == 0"),
                "open end must no longer record a dirty-water rejection");
        assertFalse(body.contains("blocked != 0"),
                "old rejection assertion (blocked != 0) must be gone");
    }

    private static String squash(String text) {
        return text.replaceAll("\\s+", " ").replace("( ", "(").replace(" )", ")");
    }

    private static List<String> strings(com.google.gson.JsonArray array) {
        assertNotNull(array, "missing mixin list in dimblend_experience.mixins.json");
        return java.util.stream.StreamSupport.stream(array.spliterator(), false)
                .map(e -> e.getAsString())
                .toList();
    }

    private static String read(String relativePath) throws IOException {
        Path moduleRoot = Path.of("").toAbsolutePath();
        List<Path> candidates = List.of(
                moduleRoot.resolve(relativePath),
                moduleRoot.resolve("dimblend-experience").resolve(relativePath));
        for (Path candidate : candidates) {
            if (Files.exists(candidate)) {
                return Files.readString(candidate, StandardCharsets.UTF_8);
            }
        }
        throw new IllegalStateException("Could not locate " + relativePath + " from " + moduleRoot);
    }
}