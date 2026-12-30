package dimblend.experience.compat.createitemdrawers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dimblend.experience.audit.MixinSourceContractSupport;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * Static Mixin / wiring / reflection-bridge contract for the {@code create_item_drawers}
 * compatibility fixes. Headless JUnit never applies Mixins, so these checks stand in for
 * apply-time failures, and (when the real mod jar is present) ASM-verify that the exact target
 * class/method descriptors pinned by the mixins and the access bridge exist in the jar.
 */
class CreateItemDrawersMixinContractTest {

    private static final String HANDLER_MIXIN =
            "src/main/java/dimblend/experience/mixin/compat/createitemdrawers/DrawerItemHandlerMixin.java";
    private static final String UNPACKING_MIXIN =
            "src/main/java/dimblend/experience/mixin/compat/createitemdrawers/DrawerUnpackingHandlerMixin.java";
    private static final String MIXIN_PACKAGE_DIR =
            "src/main/java/dimblend/experience/mixin/compat/createitemdrawers";
    private static final String PLUGIN_SOURCE =
            "src/main/java/dimblend/experience/mixin/DimBlendMixinPlugin.java";
    private static final String ACCESS_SOURCE =
            "src/main/java/dimblend/experience/compat/createitemdrawers/CreateItemDrawersAccess.java";
    private static final String RULES_SOURCE =
            "src/main/java/dimblend/experience/compat/createitemdrawers/CreateItemDrawersSlotRules.java";

    private static final String HANDLER_TARGET = "dev.emythiel.createitemdrawers.storage.DrawerItemHandler";
    private static final String UNPACKING_TARGET = "dev.emythiel.createitemdrawers.storage.DrawerUnpackingHandler";

    private static final String HANDLER_METHOD = "isItemValid(ILnet/minecraft/world/item/ItemStack;)Z";
    private static final String UNPACKING_METHOD =
            "unpack(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;"
                    + "Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/Direction;"
                    + "Ljava/util/List;"
                    + "Lcom/simibubi/create/content/logistics/stockTicker/PackageOrderWithCrafts;Z)Z";

    private static final Path REAL_DRAWER_JAR =
            Path.of("E:\\misc\\TrainTripWorld\\mods\\create_item_drawers-mc1.21.1+1.2.2.jar");

    // ------------------------------------------------------------------ registration / gating

    @Test
    void bothDrawerMixinsAreRegisteredOnceInCommonList() throws IOException {
        JsonObject json = JsonParser.parseString(MixinSourceContractSupport.readSource(
                "src/main/resources/dimblend_experience.mixins.json")).getAsJsonObject();
        List<String> common = strings(json.getAsJsonArray("mixins"));
        List<String> client = strings(json.getAsJsonArray("client"));
        for (String mixin : List.of(
                "compat.createitemdrawers.DrawerItemHandlerMixin",
                "compat.createitemdrawers.DrawerUnpackingHandlerMixin")) {
            assertEquals(1, common.stream().filter(mixin::equals).count(),
                    "common mixins list must contain exactly one " + mixin);
            assertFalse(client.contains(mixin), mixin + " must not be client-only");
        }
    }

    @Test
    void pluginGatesBothDrawerMixinsOnModPresenceAndTargetClasses() throws IOException {
        String plugin = MixinSourceContractSupport.stripComments(
                MixinSourceContractSupport.readSource(PLUGIN_SOURCE));
        int gate = plugin.indexOf("mixinClassName.contains(\".compat.createitemdrawers.\")");
        assertTrue(gate >= 0, "DimBlendMixinPlugin must have an explicit createitemdrawers gate");
        int blockOpen = plugin.indexOf('{', gate);
        assertTrue(blockOpen > gate, "gate must open a block");
        int blockClose = MixinSourceContractSupport.matching(plugin, blockOpen, '{', '}');
        String region = plugin.substring(gate, blockClose + 1);

        assertTrue(region.contains("mixinClassName.endsWith(\".DrawerItemHandlerMixin\")"));
        assertTrue(region.contains("mixinClassName.endsWith(\".DrawerUnpackingHandlerMixin\")"));
        assertTrue(region.contains("mixinClassName.endsWith(\".DrawerSlotEnchantedBookMixin\")"));
        assertTrue(region.contains("mixinClassName.endsWith(\".DrawerWailaEnchantmentMixin\")"));
        assertEquals(4, countOccurrences(region, "isLoaded(\"create_item_drawers\")"),
                "all four drawer mixins must require create_item_drawers");
        assertEquals(2, countOccurrences(region, "isLoaded(\"create\")"),
                "handler and unpacking drawer mixins must require create");

        for (String className : List.of(
                HANDLER_TARGET,
                UNPACKING_TARGET,
                "dev.emythiel.createitemdrawers.block.entity.DrawerStorageBlockEntity",
                "dev.emythiel.createitemdrawers.storage.DrawerStorage",
                "dev.emythiel.createitemdrawers.storage.DrawerSlot")) {
            assertTrue(region.contains("classPresent(\"" + className + "\")"),
                    "gate missing classPresent for " + className);
        }
    }

    // ------------------------------------------------------------------ mixin hygiene

    @Test
    void mixinsArePseudoStringTargetsWithStrictPrivateInstanceInjectors() throws IOException {
        record Spec(String path, String target, String method, String at, int require, int allow,
                    String accessCall) {
        }
        List<Spec> specs = List.of(
                new Spec(
                        HANDLER_MIXIN,
                        HANDLER_TARGET,
                        HANDLER_METHOD,
                        "RETURN",
                        4,
                        4,
                        "CreateItemDrawersAccess.shouldDeferEmptySlot(this, slot, stack)"),
                new Spec(
                        UNPACKING_MIXIN,
                        UNPACKING_TARGET,
                        UNPACKING_METHOD,
                        "HEAD",
                        1,
                        1,
                        "CreateItemDrawersAccess.unpackAtomic(level, pos, items, simulate)"));

        for (Spec spec : specs) {
            String raw = MixinSourceContractSupport.readSource(spec.path());
            String stripped = MixinSourceContractSupport.stripComments(raw);
            assertTrue(stripped.contains("@Pseudo"), spec.path() + " must be @Pseudo");
            assertTrue(stripped.contains("@Mixin(targets = \"" + spec.target() + "\", remap = false)"),
                    spec.path() + " must target " + spec.target() + " with remap = false");
            assertEquals(1, countOccurrences(stripped, "class "),
                    spec.path() + " must declare only the mixin class itself");
            assertEquals(List.of(), MixinSourceContractSupport.findInjectCallbackProblems(stripped),
                    spec.path() + " has malformed @Inject handler");

            int injectIndex = stripped.indexOf("@Inject");
            assertTrue(injectIndex >= 0, spec.path() + " must declare @Inject");
            int paren = stripped.indexOf('(', injectIndex);
            int annotationEnd = MixinSourceContractSupport.matching(stripped, paren, '(', ')');
            String annotation = stripped.substring(injectIndex, annotationEnd + 1);
            String compact = annotation.replaceAll("\\s+", "");
            assertTrue(compact.contains("remap=false"), spec.path() + " injector must pin remap = false");
            assertEquals(spec.require(), annotationIntValue(annotation, "require"),
                    spec.path() + " injector must pin require = " + spec.require());
            assertEquals(spec.allow(), annotationIntValue(annotation, "allow"),
                    spec.path() + " injector must pin allow = " + spec.allow());
            assertTrue(compact.contains("cancellable=true"), spec.path() + " injector must be cancellable");
            assertTrue(compact.contains("at=@At(\"" + spec.at() + "\")"),
                    spec.path() + " must inject at " + spec.at());
            assertEquals(spec.method(), annotationStringValue(annotation, "method"),
                    spec.path() + " method descriptor drifted");

            int bodyOpen = stripped.indexOf('{', annotationEnd + 1);
            assertTrue(bodyOpen > annotationEnd, spec.path() + " missing handler body");
            String header = stripped.substring(annotationEnd + 1, bodyOpen).trim();
            assertTrue(header.startsWith("private void dimblend$"),
                    spec.path() + " handler must be a private instance method: " + header);
            assertFalse(Pattern.compile("\\bstatic\\b").matcher(header).find(),
                    spec.path() + " handler must not be static");

            int bodyClose = MixinSourceContractSupport.matching(stripped, bodyOpen, '{', '}');
            String body = stripped.substring(bodyOpen, bodyClose + 1);
            assertTrue(body.contains(spec.accessCall()),
                    spec.path() + " handler must call " + spec.accessCall());
            assertTrue(body.contains("cir.setReturnValue("),
                    spec.path() + " handler must return through the callback");

            assertFalse(Pattern.compile("(?m)^\\s*(?:public|protected)\\s+[^\\n;={]*\\(").matcher(stripped).find(),
                    spec.path() + " must not declare public/protected methods");
            assertFalse(stripped.contains("public static"), spec.path() + " must not declare static members");
        }

        String handlerBody = handlerInjectBody();
        assertTrue(handlerBody.contains("cir.getReturnValueZ()"),
                "DrawerItemHandlerMixin must only flip a true base result");
        assertTrue(handlerBody.contains("cir.setReturnValue(false)"));

        String unpacking = MixinSourceContractSupport.stripComments(
                MixinSourceContractSupport.readSource(UNPACKING_MIXIN));
        assertTrue(unpacking.contains("@Coerce Object orderContext"),
                "PackageOrderWithCrafts parameter must be bridged with @Coerce Object");
    }

    @Test
    void mixinPackageContainsOnlyMixinClasses() throws IOException {
        Path mixinDir = moduleRoot().resolve(MIXIN_PACKAGE_DIR);
        assertTrue(Files.isDirectory(mixinDir), "missing mixin package dir " + mixinDir);
        List<String> files;
        try (Stream<Path> stream = Files.list(mixinDir)) {
            files = stream.filter(Files::isRegularFile)
                    .map(path -> path.getFileName().toString())
                    .sorted()
                    .toList();
        }
        assertEquals(List.of(
                        "DrawerItemHandlerMixin.java",
                        "DrawerSlotEnchantedBookMixin.java",
                        "DrawerUnpackingHandlerMixin.java"), files,
                "mixin package must contain only the registered mixin classes (AGENTS.md discipline)");
        for (String file : files) {
            String source = MixinSourceContractSupport.stripComments(
                    MixinSourceContractSupport.readSource(MIXIN_PACKAGE_DIR + "/" + file));
            assertTrue(source.contains("@Mixin"), file + " must be a registered mixin");
        }
    }

    // ------------------------------------------------------------------ reflection bridge

    @Test
    void accessBridgeHasNoCompileTimeDrawerImportsAndPinsReflectiveTargets() throws IOException {
        String access = MixinSourceContractSupport.readSource(ACCESS_SOURCE);
        String rules = MixinSourceContractSupport.readSource(RULES_SOURCE);
        assertFalse(access.contains("import dev.emythiel"), "access bridge must not compile-depend on the drawer mod");
        assertFalse(rules.contains("import dev.emythiel"), "pure rules must not reference drawer mod types");

        for (String marker : List.of(
                "\"dev.emythiel.createitemdrawers.storage.DrawerItemHandler\"",
                "\"dev.emythiel.createitemdrawers.storage.DrawerStorage\"",
                "\"dev.emythiel.createitemdrawers.storage.DrawerSlot\"",
                "\"dev.emythiel.createitemdrawers.block.entity.DrawerStorageBlockEntity\"",
                "\"getStorage\"",
                "\"getSlotCount\"",
                "\"getSlot\"",
                "\"getCapacity\"",
                "\"insert\"",
                "\"getStoredItem\"",
                "\"getCount\"",
                "\"isLockMode\"",
                "\"isVoidMode\"",
                "\"canAccept\"",
                "\"setChangedAndSync\"",
                "MethodHandle",
                "invokeWithArguments")) {
            assertTrue(access.contains(marker), "CreateItemDrawersAccess missing " + marker);
        }
        for (String marker : List.of(
                "shouldDeferEmptySlot(",
                "planUnpack(",
                "SlotSnapshot",
                "PlannedInsert",
                "UnpackPlan",
                "voidMode",
                "lockMode")) {
            assertTrue(rules.contains(marker), "CreateItemDrawersSlotRules missing " + marker);
        }
    }

    // ------------------------------------------------------------------ real jar bytecode (when present)

    @Test
    void realDrawerJarMatchesPinnedDescriptorsWhenPresent() throws IOException {
        if (!Files.isRegularFile(REAL_DRAWER_JAR)) {
            return;
        }
        try (ZipFile zip = new ZipFile(REAL_DRAWER_JAR.toFile())) {
            ClassNode itemHandler = readJarClass(zip, "dev/emythiel/createitemdrawers/storage/DrawerItemHandler");
            MethodNode isItemValid = findMethod(itemHandler, "isItemValid",
                    "(ILnet/minecraft/world/item/ItemStack;)Z");
            assertNotNull(isItemValid, "DrawerItemHandler#isItemValid descriptor mismatch vs mixin target");
            int returnCount = 0;
            for (AbstractInsnNode insn = isItemValid.instructions.getFirst(); insn != null; insn = insn.getNext()) {
                if (insn.getOpcode() == Opcodes.IRETURN) {
                    returnCount++;
                }
            }
            assertEquals(4, returnCount,
                    "DrawerItemHandlerMixin pins require/allow = 4 for isItemValid's RETURN injection points");
            assertTrue(hasMethod(itemHandler, "getStorage", "()Ldev/emythiel/createitemdrawers/storage/DrawerStorage;"),
                    "DrawerItemHandler#getStorage missing/changed");

            ClassNode storage = readJarClass(zip, "dev/emythiel/createitemdrawers/storage/DrawerStorage");
            assertTrue(hasMethod(storage, "getSlotCount", "()I"));
            assertTrue(hasMethod(storage, "getSlot", "(I)Ldev/emythiel/createitemdrawers/storage/DrawerSlot;"));
            assertTrue(hasMethod(storage, "getCapacity", "(ILnet/minecraft/world/item/ItemStack;)I"));
            assertTrue(hasMethod(storage, "insert",
                    "(ILnet/minecraft/world/item/ItemStack;Z)Lnet/minecraft/world/item/ItemStack;"));

            ClassNode slot = readJarClass(zip, "dev/emythiel/createitemdrawers/storage/DrawerSlot");
            assertTrue(hasMethod(slot, "getStoredItem", "()Lnet/minecraft/world/item/ItemStack;"));
            assertTrue(hasMethod(slot, "getCount", "()I"));
            assertTrue(hasMethod(slot, "isLockMode", "()Z"));
            assertTrue(hasMethod(slot, "isVoidMode", "()Z"));
            assertTrue(hasMethod(slot, "canAccept", "(Lnet/minecraft/world/item/ItemStack;)Z"));

            ClassNode unpacking = readJarClass(zip,
                    "dev/emythiel/createitemdrawers/storage/DrawerUnpackingHandler");
            assertTrue(hasMethod(unpacking, "unpack", methodDescriptor(UNPACKING_METHOD)),
                    "DrawerUnpackingHandler#unpack descriptor mismatch vs mixin target");

            ClassNode blockEntity = readJarClass(zip,
                    "dev/emythiel/createitemdrawers/block/entity/DrawerStorageBlockEntity");
            assertTrue(hasMethod(blockEntity, "getStorage",
                    "()Ldev/emythiel/createitemdrawers/storage/DrawerStorage;"));

            ClassNode baseBlockEntity = readJarClass(zip,
                    "dev/emythiel/createitemdrawers/block/base/BaseDrawerBlockEntity");
            assertTrue(hasMethod(baseBlockEntity, "setChangedAndSync", "()V"));

            ClassNode rulesClass = readJarClass(zip,
                    "dev/emythiel/createitemdrawers/registry/ModTags$Items");
            assertNotNull(rulesClass, "ModTags sanity check");
        }
    }

    // ------------------------------------------------------------------ helpers

    private static String handlerInjectBody() throws IOException {
        String stripped = MixinSourceContractSupport.stripComments(
                MixinSourceContractSupport.readSource(HANDLER_MIXIN));
        int injectIndex = stripped.indexOf("@Inject");
        int paren = stripped.indexOf('(', injectIndex);
        int annotationEnd = MixinSourceContractSupport.matching(stripped, paren, '(', ')');
        int bodyOpen = stripped.indexOf('{', annotationEnd + 1);
        int bodyClose = MixinSourceContractSupport.matching(stripped, bodyOpen, '{', '}');
        return stripped.substring(bodyOpen, bodyClose + 1);
    }

    private static String methodDescriptor(String javaSignature) {
        int paren = javaSignature.indexOf('(');
        String name = javaSignature.substring(0, paren);
        String rest = javaSignature.substring(paren + 1);
        int close = rest.indexOf(')');
        String params = rest.substring(0, close);
        String returnType = rest.substring(close + 1);
        return "(" + params + ")" + returnType;
    }

    private static ClassNode readJarClass(ZipFile zip, String internalName) throws IOException {
        ZipEntry entry = zip.getEntry(internalName + ".class");
        assertNotNull(entry, "missing class in real drawer jar: " + internalName);
        ClassNode node = new ClassNode();
        try (var input = zip.getInputStream(entry)) {
            new ClassReader(input.readAllBytes()).accept(
                    node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
        return node;
    }

    private static MethodNode findMethod(ClassNode node, String name, String descriptor) {
        for (MethodNode method : node.methods) {
            if (method.name.equals(name) && method.desc.equals(descriptor)) {
                return method;
            }
        }
        return null;
    }

    private static boolean hasMethod(ClassNode node, String name, String descriptor) {
        return findMethod(node, name, descriptor) != null;
    }

    private static int annotationIntValue(String annotation, String attribute) {
        var matcher = Pattern.compile("\\b" + Pattern.quote(attribute) + "\\s*=\\s*(-?\\d+)")
                .matcher(annotation);
        assertTrue(matcher.find(), "annotation missing int attribute " + attribute + ": " + annotation);
        return Integer.parseInt(matcher.group(1));
    }

    private static String annotationStringValue(String annotation, String attribute) {
        int attr = annotation.indexOf(attribute);
        assertTrue(attr >= 0, "annotation missing attribute " + attribute + ": " + annotation);
        int eq = annotation.indexOf('=', attr + attribute.length());
        assertTrue(eq > attr, "annotation attribute missing '=': " + attribute);
        StringBuilder out = new StringBuilder();
        int i = eq + 1;
        while (i < annotation.length()) {
            char c = annotation.charAt(i);
            if (c == '"') {
                int j = i + 1;
                while (j < annotation.length()) {
                    char ch = annotation.charAt(j);
                    if (ch == '\\') {
                        j += 2;
                        continue;
                    }
                    if (ch == '"') {
                        break;
                    }
                    j++;
                }
                out.append(annotation, i + 1, j);
                i = j + 1;
            } else if (c == '+' || Character.isWhitespace(c)) {
                i++;
            } else {
                break;
            }
        }
        return out.toString();
    }

    private static List<String> strings(com.google.gson.JsonArray array) {
        List<String> out = new ArrayList<>();
        for (var element : array) {
            out.add(element.getAsString());
        }
        return out;
    }

    private static Path moduleRoot() {
        for (Path dir = Path.of("").toAbsolutePath(); dir != null; dir = dir.getParent()) {
            if (Files.isRegularFile(dir.resolve("src/main/java/dimblend/experience/DimBlend.java"))) {
                return dir;
            }
            Path nested = dir.resolve("dimblend-experience/src/main/java/dimblend/experience/DimBlend.java");
            if (Files.isRegularFile(nested)) {
                return dir.resolve("dimblend-experience");
            }
        }
        throw new IllegalStateException("cannot locate dimblend-experience module root");
    }

    private static int countOccurrences(String text, String needle) {
        int count = 0;
        int index = 0;
        while ((index = text.indexOf(needle, index)) >= 0) {
            count++;
            index += needle.length();
        }
        return count;
    }
}