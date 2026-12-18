package dimblend.compat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.TestSourceTree;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Voidscape 五台目标机器（collector / coop / defuser / germinator / infuser）储罐 10000 mB → 1000 mB 的
 * 源码契约测试。单测不应用 mixin、也起不了 Voidscape 的 BlockEntity，按仓库既有做法（见
 * {@code VoidscapeDefuserContractTest} / {@code SableAttackPushCapContractTest}）钉死注入点与成员纪律：
 * <ul>
 *   <li>构造器常量 {@code @ModifyConstant}：真实的 Voidscape 1.9.588 构造器描述符是
 *       {@code <init>(BlockPos, BlockState)V}（不是带 BlockEntityType 的三参构造），全类唯一一处 10000；</li>
 *   <li>读档 clamp {@code @Inject}：目标是各类自己声明的
 *       {@code loadAdditional(CompoundTag, HolderLookup$Provider)V}，注入点在 {@code TAIL}；</li>
 *   <li>{@code require = 1, allow = 1, remap = false} 全部钉死，Voidscape 升级改签名时启动期硬失败；</li>
 *   <li>Hatchery / Liquifier / Well 三台除外机器没有任何容量缩减 mixin；</li>
 *   <li>mixin 类内不出现非 private static 成员，helper 放在普通包。</li>
 * </ul>
 */
class VoidscapeTankCapacityContractTest {

    private record Target(String mixin, String targetClass) {}

    private static final List<Target> TARGETS = List.of(
            new Target("CollectorBlockEntityMixin", "CollectorBlockEntity"),
            new Target("CoopBlockEntityMixin", "CoopBlockEntity"),
            new Target("DefuserBlockEntityMixin", "DefuserBlockEntity"),
            new Target("GerminatorBlockEntityMixin", "GerminatorBlockEntity"),
            new Target("InfuserBlockEntityMixin", "InfuserBlockEntity"));

    private static final List<String> EXCLUDED_CLASSES = List.of(
            "HatcheryBlockEntity", "LiquifierBlockEntity", "WellBlockEntity");

    private static final String CONSTRUCTOR_DESCRIPTOR =
            "<init>(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)V";

    private static final String LOAD_ADDITIONAL_DESCRIPTOR =
            "loadAdditional(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/HolderLookup$Provider;)V";

    private static String source(String relative) throws IOException {
        return Files.readString(TestSourceTree.mainFile(relative), StandardCharsets.UTF_8);
    }

    private static String mixinSource(String mixin) throws IOException {
        return joined(source("java/dimblend/mixin/voidscape/" + mixin + ".java"));
    }

    /** Joins Java adjacent string-literal concatenations so annotation descriptors can be pinned. */
    private static String joined(String javaSource) {
        return javaSource.replaceAll("\"\\s*\\+\\s*\"", "");
    }

    private static String normalizeWhitespace(String text) {
        return text.replaceAll("\\s+", " ").trim();
    }

    /**
     * Extracts the balanced {@code @Annotation(...)} block whose body contains {@code mustContain}.
     * Handles string literals (which themselves contain parentheses in JVM descriptors).
     */
    private static String annotationBlock(String javaSource, String annotation, String mustContain) {
        Matcher matcher = Pattern.compile(Pattern.quote(annotation) + "\\s*\\(").matcher(javaSource);
        while (matcher.find()) {
            int i = matcher.end();
            int depth = 1;
            boolean inString = false;
            for (; i < javaSource.length() && depth > 0; i++) {
                char c = javaSource.charAt(i);
                if (inString) {
                    if (c == '\\') {
                        i++;
                    } else if (c == '"') {
                        inString = false;
                    }
                } else if (c == '"') {
                    inString = true;
                } else if (c == '(') {
                    depth++;
                } else if (c == ')') {
                    depth--;
                }
            }
            if (depth != 0) {
                return null;
            }
            String block = javaSource.substring(matcher.start(), i);
            if (block.contains(mustContain)) {
                return block;
            }
        }
        return null;
    }

    /** Removes comments and string/char literals so keyword scans cannot be fooled by prose. */
    private static String stripCommentsAndLiterals(String javaSource) {
        StringBuilder out = new StringBuilder(javaSource.length());
        int i = 0;
        int n = javaSource.length();
        while (i < n) {
            char c = javaSource.charAt(i);
            if (c == '/' && i + 1 < n && javaSource.charAt(i + 1) == '/') {
                while (i < n && javaSource.charAt(i) != '\n') {
                    i++;
                }
            } else if (c == '/' && i + 1 < n && javaSource.charAt(i + 1) == '*') {
                i += 2;
                while (i + 1 < n && !(javaSource.charAt(i) == '*' && javaSource.charAt(i + 1) == '/')) {
                    i++;
                }
                i += 2;
            } else if (c == '"' || c == '\'') {
                char quote = c;
                i++;
                while (i < n) {
                    char d = javaSource.charAt(i++);
                    if (d == '\\' && i < n) {
                        i++;
                    } else if (d == quote) {
                        break;
                    }
                }
                out.append(' ');
            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }

    @Test
    void allFiveMixinsAreRegisteredInTheCommonArray() throws IOException {
        String json = source("resources/dimblend.mixins.json");
        int client = json.indexOf("\"client\"");
        assertTrue(client > 0, "client array");
        for (Target target : TARGETS) {
            String entry = "\"voidscape." + target.mixin() + "\"";
            int index = json.indexOf(entry);
            assertTrue(index > 0, entry + " must be registered in dimblend.mixins.json");
            assertTrue(index < client, entry + " must be in the common mixins array");
        }
        assertTrue(json.contains("\"plugin\": \"dimblend.mixin.DimBlendMixinPlugin\""));
    }

    @Test
    void allFiveMixinsTargetTheCorrectVoidscapeBlockEntity() throws IOException {
        for (Target target : TARGETS) {
            String mixin = mixinSource(target.mixin());
            assertTrue(
                    mixin.contains("@Mixin(targets = \"tamaized.voidscape.block.entity." + target.targetClass()
                            + "\", remap = false)"),
                    target.mixin() + " must target " + target.targetClass());
        }
    }

    @Test
    void allFiveShrinkTheUniqueConstructorTankConstantFrom10000To1000() throws IOException {
        for (Target target : TARGETS) {
            String mixin = mixinSource(target.mixin());
            String block = annotationBlock(mixin, "@ModifyConstant", CONSTRUCTOR_DESCRIPTOR);
            assertNotNull(block, target.mixin() + " must declare @ModifyConstant on the constructor " + CONSTRUCTOR_DESCRIPTOR);
            String normalized = normalizeWhitespace(block);
            assertTrue(normalized.contains("method = \"" + CONSTRUCTOR_DESCRIPTOR + "\""), target.mixin() + " constructor descriptor");
            assertTrue(normalized.contains("constant = @Constant(intValue = 10000)"), target.mixin() + " must target int 10000");
            assertTrue(normalized.contains("remap = false"), target.mixin() + " remap = false");
            assertTrue(normalized.contains("require = 1"), target.mixin() + " require = 1");
            assertTrue(normalized.contains("allow = 1"), target.mixin() + " allow = 1");

            assertTrue(
                    mixin.contains("private int dimblend$shrinkFluidTankCapacity(int original)"),
                    target.mixin() + " must have the private instance ModifyConstant handler");
            assertTrue(
                    mixin.contains("return VoidscapeTankRules.SHRUNK_CAPACITY_MB;"),
                    target.mixin() + " handler must return VoidscapeTankRules.SHRUNK_CAPACITY_MB");
            assertFalse(
                    mixin.contains("BlockEntityType;Lnet/minecraft/core/BlockPos"),
                    target.mixin() + " must not use the wrong three-argument constructor descriptor");
        }
    }

    @Test
    void allFiveClampOverCapacityFluidAtLoadAdditionalTail() throws IOException {
        for (Target target : TARGETS) {
            String mixin = mixinSource(target.mixin());
            String block = annotationBlock(mixin, "@Inject", LOAD_ADDITIONAL_DESCRIPTOR);
            assertNotNull(block, target.mixin() + " must declare @Inject on " + LOAD_ADDITIONAL_DESCRIPTOR);
            String normalized = normalizeWhitespace(block);
            assertTrue(normalized.contains("method = \"" + LOAD_ADDITIONAL_DESCRIPTOR + "\""), target.mixin() + " loadAdditional descriptor");
            assertTrue(normalized.contains("at = @At(\"TAIL\")"), target.mixin() + " must clamp at loadAdditional TAIL");
            assertTrue(normalized.contains("remap = false"), target.mixin() + " remap = false");
            assertTrue(normalized.contains("require = 1"), target.mixin() + " require = 1");
            assertTrue(normalized.contains("allow = 1"), target.mixin() + " allow = 1");

            assertTrue(
                    mixin.contains(
                            "private void dimblend$clampLoadedFluid(CompoundTag tag, HolderLookup.Provider registries, CallbackInfo ci)"),
                    target.mixin() + " must have the private instance loadAdditional callback");
            assertTrue(
                    mixin.contains("VoidscapeTankRules.clampLoadedFluid(this);"),
                    target.mixin() + " must delegate clamping to VoidscapeTankRules via reflection helper");
            assertFalse(
                    mixin.contains("@Shadow("),
                    target.mixin() + " must not declare @Shadow fields (Voidscape mixin convention, see VoidscapeGerminatorTest)");
            assertFalse(
                    mixin.contains("this.fluids"),
                    target.mixin() + " must not access the target fluids field directly");
        }
    }

    @Test
    void excludedMachinesHaveNoCapacityShrinkingMixin() throws IOException {
        Path voidscapeMixinDir = TestSourceTree.mainFile("java/dimblend/mixin/voidscape");
        try (Stream<Path> files = Files.list(voidscapeMixinDir)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                String name = file.getFileName().toString();
                String mixin = joined(Files.readString(file, StandardCharsets.UTF_8));
                for (String excluded : EXCLUDED_CLASSES) {
                    String simple = excluded.replace("BlockEntity", "");
                    assertFalse(name.contains(simple + "BlockEntityMixin"),
                            "excluded machine must not have a mixin: " + name);
                    assertFalse(mixin.contains("\"" + excluded + "\""),
                            name + " must not target excluded machine " + excluded);
                }
            }
        }
        String json = source("resources/dimblend.mixins.json");
        for (String excluded : EXCLUDED_CLASSES) {
            String simple = excluded.replace("BlockEntity", "");
            assertFalse(json.contains(simple + "BlockEntityMixin"), "excluded machine mixin in config: " + simple);
            assertFalse(json.contains(excluded), "excluded machine class in config: " + excluded);
            assertFalse(Files.exists(TestSourceTree.mainFile(
                    "java/dimblend/mixin/voidscape/" + simple + "BlockEntityMixin.java")),
                    "excluded machine mixin file exists: " + simple);
        }
        // 公开常量只描述 10000 -> 1000；helper 本身不针对具体机器类做任何分支。
        String rules = source("java/dimblend/compat/VoidscapeTankRules.java");
        for (String excluded : EXCLUDED_CLASSES) {
            assertFalse(rules.contains(excluded + "."), "helper must not reference excluded machine " + excluded);
        }
        assertTrue(rules.contains("public static final int ORIGINAL_CAPACITY_MB = 10_000;"));
        assertTrue(rules.contains("public static final int SHRUNK_CAPACITY_MB = 1_000;"));
    }

    @Test
    void mixinClassesIntroduceNoNonPrivateStaticMembersAndKeepHelperOutsideMixinPackage() throws IOException {
        for (Target target : TARGETS) {
            String raw = source("java/dimblend/mixin/voidscape/" + target.mixin() + ".java");
            String code = stripCommentsAndLiterals(joined(raw));

            Matcher staticMatcher = Pattern.compile("\\bstatic\\b").matcher(code);
            while (staticMatcher.find()) {
                int lineStart = code.lastIndexOf('\n', staticMatcher.start()) + 1;
                String prefix = code.substring(lineStart, staticMatcher.start());
                assertTrue(
                        prefix.contains("private"),
                        target.mixin() + " has a non-private static member: " + firstLine(code, staticMatcher.start()));
                assertFalse(
                        prefix.contains("public") || prefix.contains("protected"),
                        target.mixin() + " static member must not be public/protected");
            }
            assertEquals(
                    1,
                    Pattern.compile("\\bclass\\b").matcher(code).results().count(),
                    target.mixin() + " must contain only the mixin class itself (no helper/DTO classes)");
            assertFalse(
                    Pattern.compile("(?m)^\\s*(?:public|protected)\\s+(?!abstract\\s+class\\b)")
                            .matcher(code)
                            .find(),
                    target.mixin() + " must not declare public/protected fields or methods");
        }
        assertTrue(Files.exists(TestSourceTree.mainFile("java/dimblend/compat/VoidscapeTankRules.java")));
        assertFalse(Files.exists(TestSourceTree.mainFile("java/dimblend/mixin/voidscape/VoidscapeTankRules.java")));
    }

    @Test
    void mixinPluginKeepsVoidscapeGatingForTheNewInjectors() throws IOException {
        String plugin = source("java/dimblend/mixin/DimBlendMixinPlugin.java");
        assertTrue(plugin.contains("\"dimblend.mixin.voidscape.\""), "must gate the whole voidscape mixin group");
        assertTrue(plugin.contains("if (!VOIDSCAPE_PRESENT)"), "must skip voidscape mixins when Voidscape is absent");
        assertTrue(plugin.contains("DefuserBlockEntityMixin"), "Defuser mixin probe");
        assertTrue(plugin.contains("GerminatorBlockEntityMixin"), "Germinator mixin probe");
        assertTrue(plugin.contains("CoopBlockEntityMixin"), "Coop mixin probe");
        for (Target target : TARGETS) {
            String json = source("resources/dimblend.mixins.json");
            assertTrue(json.contains("\"voidscape." + target.mixin() + "\""),
                    target.mixin() + " stays registered");
        }
    }

    private static String firstLine(String code, int index) {
        int start = code.lastIndexOf('\n', index) + 1;
        int end = code.indexOf('\n', index);
        return code.substring(start, end < 0 ? code.length() : end);
    }
}