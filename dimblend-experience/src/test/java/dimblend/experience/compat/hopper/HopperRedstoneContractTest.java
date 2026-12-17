package dimblend.experience.compat.hopper;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/**
 * 漏斗免疫红石（Batch 1217 #7）的静态源码契约。
 *
 * <p>单测不应用 mixin、也起不了世界，所以按仓库既有做法钉源码：注入点描述符、require/allow、
 * 是否 static、以及 mixin 是否注册在公共数组里。任何一条被改回「仍可被红石停用」都在 CI 就红。</p>
 */
class HopperRedstoneContractTest {

    private static final String HOPPER_BLOCK_MIXIN =
            "src/main/java/dimblend/experience/mixin/HopperBlockRedstoneMixin.java";
    private static final String HOPPER_BE_MIXIN =
            "src/main/java/dimblend/experience/mixin/HopperBlockEntityRedstoneMixin.java";
    private static final String HAS_NEIGHBOR_SIGNAL =
            "Lnet/minecraft/world/level/Level;hasNeighborSignal(Lnet/minecraft/core/BlockPos;)Z";

    @Test
    void hopperBlockMixinRedirectsTheOnlyPowerQueryToFalse() throws IOException {
        String source = read(HOPPER_BLOCK_MIXIN);
        assertTrue(source.contains("@Mixin(HopperBlock.class)"), "target must be vanilla HopperBlock");
        assertTrue(source.contains("@Redirect"), "the power query must be redirected at its call site");
        assertTrue(source.contains("method = \"checkPoweredState\""),
                "the redirect must sit on HopperBlock.checkPoweredState");
        assertTrue(source.contains(HAS_NEIGHBOR_SIGNAL),
                "must pin the exact Level#hasNeighborSignal(BlockPos) descriptor");
        assertTrue(source.contains("require = 1"), "injection count must be pinned");
        assertTrue(source.contains("allow = 1"), "injection count must be pinned");
        assertTrue(source.contains("private boolean dimblend$neverPowered(Level level, BlockPos pos)"),
                "handler must be the instance redirect returning the constant false");
        assertTrue(source.contains("return false;"), "redstone power must never disable the hopper");
        String code = stripComments(source);
        assertFalse(code.contains("getAnalogOutputSignal"),
                "comparator output (getAnalogOutputSignal) must stay untouched");
        assertFalse(hasPublicMember(code), "mixin handlers must stay private (AGENTS.md)");
    }

    @Test
    void hopperBlockEntityMixinHealsLegacyDisabledHoppersAtTickHead() throws IOException {
        String source = read(HOPPER_BE_MIXIN);
        assertTrue(source.contains("@Mixin(HopperBlockEntity.class)"), "target must be HopperBlockEntity");
        assertTrue(source.contains("@Inject(method = \"pushItemsTick\", at = @At(\"HEAD\")"),
                "legacy heal must run at the head of the static pushItemsTick tick hook");
        assertTrue(source.contains("require = 1"), "injection count must be pinned");
        assertTrue(source.contains("allow = 1"), "injection count must be pinned");
        assertTrue(source.contains("private static void dimblend$healLegacyDisabledHopper("),
                "pushItemsTick is static, so the handler must be private static");
        assertTrue(source.contains("!state.getValue(HopperBlock.ENABLED)"),
                "only a hopper whose blockstate is still disabled is touched");
        assertTrue(source.contains("state.setValue(HopperBlock.ENABLED, true)"),
                "legacy disabled hoppers are flipped back to enabled");
        assertTrue(source.contains("level.setBlock(pos,"),
                "the healed state must be written back to the level");
        assertFalse(hasPublicMember(stripComments(source)),
                "mixin handlers must stay private (AGENTS.md)");
    }

    @Test
    void bothHopperRedstoneMixinsAreRegisteredInTheCommonArray() throws IOException {
        Path json = moduleRoot().resolve("src/main/resources/dimblend_experience.mixins.json");
        String text = Files.readString(json, StandardCharsets.UTF_8);
        int client = text.indexOf("\"client\"");
        assertTrue(client > 0, "mixins json must have a client array");
        for (String name : new String[] {"HopperBlockRedstoneMixin", "HopperBlockEntityRedstoneMixin"}) {
            int at = text.indexOf("\"" + name + "\"");
            assertTrue(at > 0, name + " must be registered in dimblend_experience.mixins.json");
            assertTrue(at < client, name + " must stay in the common (mixins) array, not client");
        }
    }

    /** 去掉块注释与行注释后再做「不许出现 public」之类的负向断言（类声明本身是 public abstract）。 */
    private static String stripComments(String source) {
        return source.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("//[^\\n]*", "");
    }

    private static boolean hasPublicMember(String code) {
        String membersOnly = code.replaceAll("public\\s+abstract\\s+class\\s+\\w+", "");
        return membersOnly.contains("public ");
    }

    private static Path moduleRoot() {
        Path cwd = Path.of("").toAbsolutePath();
        Path direct = cwd.resolve("src/main/java/dimblend/experience/mixin");
        if (Files.isDirectory(direct)) {
            return cwd;
        }
        Path nested = cwd.resolve("dimblend-experience");
        if (Files.isDirectory(nested.resolve("src/main/java"))) {
            return nested;
        }
        return cwd;
    }

    private static String read(String relative) throws IOException {
        Path path = moduleRoot().resolve(relative);
        assertTrue(Files.isRegularFile(path), "missing " + path);
        return Files.readString(path, StandardCharsets.UTF_8);
    }
}