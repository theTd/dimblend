package dimblend.blocks.compat.create.redstonelink;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

/**
 * Static contract checks for the four new mixins: registered in the right mixin list, Create gated in the
 * plugin, vanilla targets keep default remapping, and every {@code @Inject} that can return/cancel declares
 * {@code cancellable = true} with pinned match counts (the failure mode is invisible until runtime).
 */
class RedstoneLinkMixinContractTest {

    private static final Path MIXIN_SOURCES = Path.of("src/main/java/dimblend/blocks/mixin/compat/create");
    private static final List<String> NEW_MIXINS = List.of(
            "RedstoneLinkBlockEntityMiniTorchMixin",
            "RedstoneLinkBlockMiniTorchMixin",
            "BlockBehaviourMiniTorchDropsMixin",
            "LinkRendererMiniTorchMixin");

    @Test
    void mixinsAreRegisteredInTheExpectedSections() throws IOException {
        JsonObject config;
        try (Reader reader = Files.newBufferedReader(
                Path.of("src/main/resources/dimblend_blocks.mixins.json"), StandardCharsets.UTF_8)) {
            config = JsonParser.parseReader(reader).getAsJsonObject();
        }
        var common = config.getAsJsonArray("mixins");
        var client = config.getAsJsonArray("client");
        assertTrue(common.asList().stream().map(e -> e.getAsString())
                .anyMatch("compat.create.RedstoneLinkBlockEntityMiniTorchMixin"::equals));
        assertTrue(common.asList().stream().map(e -> e.getAsString())
                .anyMatch("compat.create.RedstoneLinkBlockMiniTorchMixin"::equals));
        assertTrue(common.asList().stream().map(e -> e.getAsString())
                .anyMatch("compat.create.BlockBehaviourMiniTorchDropsMixin"::equals));
        assertTrue(client.asList().stream().map(e -> e.getAsString())
                .anyMatch("compat.create.LinkRendererMiniTorchMixin"::equals));
        assertFalse(common.asList().stream().map(e -> e.getAsString())
                .anyMatch("compat.create.LinkRendererMiniTorchMixin"::equals),
                "renderer mixin must stay client-only");
    }

    @Test
    void pluginGatesAllCreateMixinsOnCreateWithoutClassForName() throws IOException {
        String plugin = Files.readString(Path.of("src/main/java/dimblend/blocks/mixin/DimBlendBlocksMixinPlugin.java"));
        assertFalse(plugin.contains("Class.forName"), "plugin must use resource/mod-list checks, never Class.forName");
        for (String mixin : NEW_MIXINS) {
            assertTrue(plugin.contains("endsWith(\".compat.create." + mixin + "\")"),
                    "plugin missing gate for " + mixin);
        }
        int gateStart = plugin.indexOf("endsWith(\".compat.create.RedstoneLinkBlockEntityMiniTorchMixin\")");
        int gateEnd = plugin.indexOf("return isLoaded(\"create\");", gateStart);
        assertTrue(gateStart > 0, "missing Create gate block");
        assertTrue(gateEnd > gateStart, "new mixins must return isLoaded(\"create\")");
        String gateBlock = plugin.substring(plugin.lastIndexOf("if (", gateStart), gateEnd);
        for (String mixin : NEW_MIXINS) {
            assertTrue(gateBlock.contains("endsWith(\".compat.create." + mixin + "\")"),
                    mixin + " must be inside the isLoaded(\"create\") condition");
        }
    }

    @Test
    void blockBehaviourDropsMixinKeepsDefaultRemapAndTargetsVanillaClass() throws IOException {
        String source = readMixin("BlockBehaviourMiniTorchDropsMixin");
        assertTrue(source.contains("@Mixin(BlockBehaviour.class)"),
                "vanilla BlockBehaviour mixin must keep default remap");
        assertTrue(source.contains("state.is(AllBlocks.REDSTONE_LINK.get())"));
        assertTrue(source.contains("new ItemStack(Items.REDSTONE_TORCH)"));
    }

    @Test
    void createTargetMixinsUseRemapFalse() throws IOException {
        assertTrue(readMixin("RedstoneLinkBlockEntityMiniTorchMixin")
                .contains("@Mixin(value = RedstoneLinkBlockEntity.class, remap = false)"));
        assertTrue(readMixin("RedstoneLinkBlockMiniTorchMixin")
                .contains("@Mixin(value = RedstoneLinkBlock.class, remap = false)"));
        assertTrue(readMixin("LinkRendererMiniTorchMixin")
                .contains("@Mixin(value = LinkRenderer.class, remap = false)"));
    }

    @Test
    void linkRendererMiniTorchInjectsAtHeadBeforeCreateDistanceEarlyReturn() throws IOException {
        String source = readMixin("LinkRendererMiniTorchMixin");
        assertTrue(source.contains(
                        "@Inject(method = \"renderOnBlockEntity\", at = @At(\"HEAD\"), require = 1, allow = 1, remap = false)"),
                "mini torch must render at HEAD so Create's filterItemRenderDistance early return "
                        + "(default 10 blocks) and Sable plot-coordinate distance check cannot skip it");
        assertFalse(source.contains("@At(\"TAIL\")"),
                "@At(\"TAIL\") is only reached beyond Create's distance early return and vanishes on Sable sublevels");
    }

    @Test
    void everyInjectCanCancelOnlyWhenMarkedCancellable() throws IOException {
        for (String mixin : NEW_MIXINS) {
            String source = readMixin(mixin);
            int cursor = 0;
            int injectCount = 0;
            while (true) {
                int start = source.indexOf("@Inject(", cursor);
                if (start < 0) {
                    break;
                }
                injectCount++;
                int annotationEnd = matching(source, start + "@Inject".length(), '(', ')');
                String annotation = source.substring(start, annotationEnd + 1);
                int bodyStart = source.indexOf('{', annotationEnd);
                assertTrue(bodyStart > 0, mixin + " @Inject without method body");
                int bodyEnd = matching(source, bodyStart, '{', '}');
                String body = source.substring(bodyStart, bodyEnd + 1);
                if (mixin.equals("BlockBehaviourMiniTorchDropsMixin")) {
                    assertTrue(annotation.contains("require = 2") && annotation.contains("allow = 2"),
                            mixin + " must match both areturn points of BlockBehaviour#getDrops: " + annotation);
                } else {
                    assertTrue(annotation.contains("require = 1") && annotation.contains("allow = 1"),
                            mixin + " must pin match counts: " + annotation);
                }
                if (body.contains("setReturnValue") || body.contains("cir.cancel")) {
                    assertTrue(annotation.contains("cancellable = true"),
                            mixin + " mutates the injection return without cancellable = true: " + annotation);
                }
                cursor = bodyEnd + 1;
            }
            assertTrue(injectCount > 0, mixin + " has no @Inject");
        }
    }

    private static String readMixin(String simpleName) throws IOException {
        Path path = MIXIN_SOURCES.resolve(simpleName + ".java");
        assertTrue(Files.exists(path), "missing mixin source " + path);
        return Files.readString(path);
    }

    /** Returns the index of the closing delimiter matching the opener at {@code openIndex}. */
    private static int matching(String source, int openIndex, char open, char close) {
        int depth = 0;
        boolean inString = false;
        boolean inChar = false;
        for (int i = openIndex; i < source.length(); i++) {
            char c = source.charAt(i);
            if (inString) {
                if (c == '\\') {
                    i++;
                } else if (c == '"') {
                    inString = false;
                }
                continue;
            }
            if (inChar) {
                if (c == '\\') {
                    i++;
                } else if (c == '\'') {
                    inChar = false;
                }
                continue;
            }
            if (c == '"') {
                inString = true;
            } else if (c == '\'') {
                inChar = true;
            } else if (c == open) {
                depth++;
            } else if (c == close) {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        throw new IllegalArgumentException("unbalanced " + open + close + " in mixin source");
    }
}
