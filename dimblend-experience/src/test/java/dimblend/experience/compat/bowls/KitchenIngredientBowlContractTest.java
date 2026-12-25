package dimblend.experience.compat.bowls;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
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
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * Static contract for the pot ingredient container fix
 * ({@code KitchenIngredientBowlMixin} / {@code KitchenBulkIngredientBowlMixin} +
 * {@link KitchenIngredientBowls}). Headless JUnit never applies Mixins, so these checks pin:
 * <ol>
 *   <li>registration + {@code DimBlendMixinPlugin} gating on cookery / contraption presence;</li>
 *   <li>the four / two targets and the exact two {@code @WrapOperation}s plus one
 *       {@code @ModifyExpressionValue} each, still {@code require = 1, allow = 1};</li>
 *   <li>the bowl decision lives in the pure {@link KitchenIngredientBowls} policy (the mixins no
 *       longer compare against {@code Items.BOWL} / {@code Items.AIR} themselves);</li>
 *   <li>(when the real mod jars are present) ASM confirms every {@code addIngredient} /
 *       {@code addAllIngredients} method still has exactly one container call, one give call and
 *       one store call - the counts {@code require = 1, allow = 1} depend on.</li>
 * </ol>
 */
class KitchenIngredientBowlContractTest {

    private static final String SINGLE_MIXIN =
            "src/main/java/dimblend/experience/mixin/compat/bowls/KitchenIngredientBowlMixin.java";
    private static final String BULK_MIXIN =
            "src/main/java/dimblend/experience/mixin/compat/bowls/KitchenBulkIngredientBowlMixin.java";
    private static final String POLICY_SOURCE =
            "src/main/java/dimblend/experience/compat/bowls/KitchenIngredientBowls.java";
    private static final String PLUGIN_SOURCE =
            "src/main/java/dimblend/experience/mixin/DimBlendMixinPlugin.java";

    private static final String COOKERY_POT =
            "com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.PotBlockEntity";
    private static final String COOKERY_STOCKPOT =
            "com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.StockpotBlockEntity";
    private static final String CONTRAPTION_POT =
            "com.sshakusora.kaleidoscope_contraption.content.behaviour.interaction.PotBlockMovingInteraction";
    private static final String CONTRAPTION_STOCKPOT =
            "com.sshakusora.kaleidoscope_contraption.content.behaviour.interaction.StockpotBlockInteraction";

    private static final List<String> COOKERY_TARGETS = List.of(COOKERY_POT, COOKERY_STOCKPOT);
    private static final List<String> CONTRAPTION_TARGETS = List.of(CONTRAPTION_POT, CONTRAPTION_STOCKPOT);

    private static final String ITEM_UTILS = "com/github/ysbbbbbb/kaleidoscopecookery/util/ItemUtils";
    private static final String CONTAINER_DESC = "(Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/world/item/Item;";
    private static final String GIVE_DESC =
            "(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;)V";
    private static final String STORE_DESC = "(I)Lnet/minecraft/world/item/ItemStack;";

    private static final String ADD_INGREDIENT_OWNER_DESC =
            "(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/LivingEntity;"
                    + "Lnet/minecraft/world/item/ItemStack;)Z";
    private static final String ADD_ALL_DESC =
            "(Ljava/util/List;Lnet/minecraft/world/entity/LivingEntity;)V";
    private static final String CONTRAPTION_ADD_DESC =
            "(Lnet/minecraft/world/entity/player/Player;"
                    + "Lcom/simibubi/create/content/contraptions/AbstractContraptionEntity;"
                    + "Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;"
                    + "Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/world/item/ItemStack;"
                    + "Lnet/minecraft/world/level/levelgen/structure/templatesystem/StructureTemplate$StructureBlockInfo;)Z";

    private static final Path MODS_DIR = Path.of("E:\\misc\\TrainTripWorld\\mods");

    // ------------------------------------------------------------------ registration / gating

    @Test
    void bothKitchenIngredientMixinsAreRegisteredOnceInCommonList() throws IOException {
        JsonObject json = JsonParser.parseString(MixinSourceContractSupport.readSource(
                "src/main/resources/dimblend_experience.mixins.json")).getAsJsonObject();
        List<String> common = strings(json.getAsJsonArray("mixins"));
        List<String> client = strings(json.getAsJsonArray("client"));
        for (String mixin : List.of(
                "compat.bowls.KitchenIngredientBowlMixin",
                "compat.bowls.KitchenBulkIngredientBowlMixin")) {
            assertEquals(1, common.stream().filter(mixin::equals).count(),
                    "common mixins list must contain exactly one " + mixin);
            assertFalse(client.contains(mixin), mixin + " must not be client-only");
        }
    }

    @Test
    void pluginGatesKitchenMixinsOnCookeryAndContraptionPresence() throws IOException {
        String plugin = MixinSourceContractSupport.stripComments(
                MixinSourceContractSupport.readSource(PLUGIN_SOURCE));
        assertTrue(plugin.contains("mixinClassName.contains(\".compat.bowls.\")"),
                "DimBlendMixinPlugin must keep the explicit compat.bowls gate");
        assertTrue(plugin.contains("return applyBowlMixin(targetClassName);"));
        assertTrue(plugin.contains("target.startsWith(\"net.minecraft.\")"));
        assertTrue(plugin.contains("name.startsWith(\"com.github.ysbbbbbb.kaleidoscopecookery.\") -> \"kaleidoscope_cookery\""),
                "cookery targets must require the kaleidoscope_cookery mod");
        assertTrue(plugin.contains("name.startsWith(\"com.sshakusora.kaleidoscope_contraption.\") -> \"kaleidoscope_contraption\""),
                "contraption targets must require the kaleidoscope_contraption mod");
        assertTrue(plugin.contains("return modId != null && isLoaded(modId) && classPresent(target);"),
                "gate must also require the target class to be present");
    }

    // ------------------------------------------------------------------ mixin source contract

    @Test
    void singleIngredientMixinPinsFourTargetsAndDelegatesToThePolicy() throws IOException {
        String stripped = MixinSourceContractSupport.stripComments(
                MixinSourceContractSupport.readSource(SINGLE_MIXIN));
        List<String> targets = new ArrayList<>(COOKERY_TARGETS);
        targets.addAll(CONTRAPTION_TARGETS);
        assertMixinStructure(stripped, targets);
    }

    @Test
    void bulkIngredientMixinPinsTwoTargetsAndDelegatesToThePolicy() throws IOException {
        String stripped = MixinSourceContractSupport.stripComments(
                MixinSourceContractSupport.readSource(BULK_MIXIN));
        assertMixinStructure(stripped, COOKERY_TARGETS);
    }

    private static void assertMixinStructure(String stripped, List<String> expectedTargets) {
        int mixinStart = stripped.indexOf("@Mixin");
        assertTrue(mixinStart >= 0, "missing @Mixin annotation");
        int targetsOpen = stripped.indexOf('{', mixinStart);
        int targetsClose = MixinSourceContractSupport.matching(stripped, targetsOpen, '{', '}');
        String targetsBlock = stripped.substring(targetsOpen, targetsClose + 1);
        for (String target : expectedTargets) {
            assertEquals(1, countOccurrences(targetsBlock, "\"" + target + "\""),
                    "mixin targets block must list " + target + " exactly once");
        }
        assertEquals(expectedTargets.size() * 2, countOccurrences(targetsBlock, "\""),
                "mixin targets block must contain no extra entries");
        assertTrue(stripped.contains("remap = false"), "mixin must keep remap = false");

        assertEquals(2, countOccurrences(stripped, "@WrapOperation"),
                "each kitchen mixin wraps the container lookup and the give call");
        assertEquals(1, countOccurrences(stripped, "@ModifyExpressionValue"),
                "each kitchen mixin rewrites the stored-ingredient expression exactly once");
        for (String annotationName : List.of("@WrapOperation", "@ModifyExpressionValue")) {
            int cursor = 0;
            while (true) {
                int at = stripped.indexOf(annotationName, cursor);
                if (at < 0) {
                    break;
                }
                int paren = stripped.indexOf('(', at);
                int end = MixinSourceContractSupport.matching(stripped, paren, '(', ')');
                String compact = stripped.substring(at, end + 1).replaceAll("\\s+", "");
                assertTrue(compact.contains("require=1,allow=1"),
                        annotationName + " must keep require = 1, allow = 1: " + compact);
                cursor = end + 1;
            }
        }

        String containerBody = methodBody(stripped, "dimblend$ingredientContainer");
        String compactContainer = containerBody.replaceAll("\\s+", " ");
        assertTrue(compactContainer.contains(
                        "KitchenIngredientBowls.Resolution resolution = KitchenIngredientBowls.resolve(ingredient, original.call(ingredient));"),
                "container wrapper must delegate to the pure policy: " + compactContainer);
        assertTrue(compactContainer.contains("ceramic.set(resolution.ceramicBowl());"),
                "container wrapper must record the ceramic share flag from the policy");
        assertTrue(compactContainer.contains("return resolution.container();"),
                "container wrapper must return the policy's container");
        assertFalse(containerBody.contains("Items."),
                "bowl/air decision must stay inside KitchenIngredientBowls, not the mixin");
        assertFalse(containerBody.contains("CeramicBowls."),
                "marker/terracotta decisions must stay inside KitchenIngredientBowls, not the mixin");

        String storeBody = methodBody(stripped, "dimblend$storeIngredient").replaceAll("\\s+", " ");
        assertTrue(storeBody.contains("return ceramic.get() ? CeramicBowls.withoutMarker(ingredient) : ingredient;"),
                "stored ingredient must lose the ceramic marker whenever the policy flagged a ceramic serving");

        String giveBody = methodBody(stripped, "dimblend$giveContainer").replaceAll("\\s+", " ");
        assertTrue(giveBody.contains("if (!CeramicBowls.isEmptyCeramic(container) || !user.hasInfiniteMaterials())"),
                "creative players must not receive a returned terracotta bowl");

        assertFalse(Pattern.compile("(?m)^\\s*(?:public|protected)\\s+[^\\n;={]*\\(").matcher(stripped).find(),
                "mixin must not declare public/protected methods");
        assertFalse(Pattern.compile("\\bstatic\\b").matcher(between(stripped, "class ", "{")).find(),
                "mixin handlers must stay private instance methods");
    }

    // ------------------------------------------------------------------ pure policy contract

    @Test
    void policyHasNoCompileTimeCookeryTypesAndKeepsAllThreeBowlCases() throws IOException {
        String stripped = MixinSourceContractSupport.stripComments(
                MixinSourceContractSupport.readSource(POLICY_SOURCE));
        assertFalse(stripped.contains("com.github.ysbbbbbb"), "policy must not reference cookery classes");
        assertFalse(stripped.contains("com.sshakusora"), "policy must not reference contraption classes");
        for (String marker : List.of(
                "public final class KitchenIngredientBowls",
                "public record Resolution(Item container, boolean ceramicBowl)",
                "public boolean stripMarker()",
                "public static Resolution resolve(ItemStack ingredient, Item container)",
                "public static boolean isBowlServed(ItemStack ingredient, Item container)",
                "container == Items.BOWL",
                "container == Items.AIR",
                "CookedRiceBowlReturn.isCookedRice(ingredient)",
                "ingredient.getItem().getCraftingRemainingItem(ingredient).is(Items.BOWL)",
                "CeramicBowls.isMarked(ingredient)",
                "new Resolution(Items.AIR, false)",
                "CeramicBowls.emptyBowl(1).getItem(), true")) {
            assertTrue(stripped.contains(marker), "KitchenIngredientBowls missing: " + marker);
        }
    }

    // ------------------------------------------------------------------ real jar bytecode (when present)

    @Test
    void realKitchenJarsPinExactlyOneContainerGiveAndStoreCall() throws IOException {
        Path cookeryJar = findJar("kaleidoscopecookery");
        Path contraptionJar = findJar("kaleidoscope_contraption");
        if (cookeryJar == null || contraptionJar == null) {
            return;
        }
        record Target(Path jar, String className, String methodName, String descriptor,
                      String storeMethod, String storeDesc) {
        }
        List<Target> targets = List.of(
                new Target(cookeryJar, COOKERY_POT, "addIngredient", ADD_INGREDIENT_OWNER_DESC, "split", STORE_DESC),
                new Target(cookeryJar, COOKERY_STOCKPOT, "addIngredient", ADD_INGREDIENT_OWNER_DESC, "split", STORE_DESC),
                new Target(cookeryJar, COOKERY_POT, "addAllIngredients", ADD_ALL_DESC, "copyWithCount", STORE_DESC),
                new Target(cookeryJar, COOKERY_STOCKPOT, "addAllIngredients", ADD_ALL_DESC, "copyWithCount", STORE_DESC),
                new Target(contraptionJar, CONTRAPTION_POT, "addIngredient", CONTRAPTION_ADD_DESC, "split", STORE_DESC),
                new Target(contraptionJar, CONTRAPTION_STOCKPOT, "addIngredient", CONTRAPTION_ADD_DESC, "split", STORE_DESC));
        for (Target target : targets) {
            String where = target.className() + "#" + target.methodName();
            try (ZipFile zip = new ZipFile(target.jar().toFile())) {
                ClassNode node = readJarClass(zip, target.className().replace('.', '/'));
                long overloads = node.methods.stream()
                        .filter(method -> method.name.equals(target.methodName())).count();
                assertEquals(1, overloads, where + " must have exactly one overload for the undecorated mixin target");
                MethodNode method = findMethod(node, target.methodName(), target.descriptor());
                assertNotNull(method, where + " descriptor drifted: " + target.descriptor());

                int containerCalls = 0;
                int giveCalls = 0;
                int storeCalls = 0;
                for (AbstractInsnNode insn = method.instructions.getFirst(); insn != null; insn = insn.getNext()) {
                    if (!(insn instanceof MethodInsnNode call) || call.getOpcode() != Opcodes.INVOKESTATIC
                            && call.getOpcode() != Opcodes.INVOKEVIRTUAL) {
                        continue;
                    }
                    if (call.owner.equals(ITEM_UTILS) && call.name.equals("getContainerItem")
                            && call.desc.equals(CONTAINER_DESC)) {
                        containerCalls++;
                    } else if (call.owner.equals(ITEM_UTILS) && call.name.equals("getItemToLivingEntity")
                            && call.desc.equals(GIVE_DESC)) {
                        giveCalls++;
                    } else if (call.owner.equals("net/minecraft/world/item/ItemStack")
                            && call.name.equals(target.storeMethod()) && call.desc.equals(target.storeDesc())) {
                        storeCalls++;
                    }
                }
                assertEquals(1, containerCalls, where + ": getContainerItem call count vs require/allow = 1");
                assertEquals(1, giveCalls, where + ": getItemToLivingEntity call count vs require/allow = 1");
                assertEquals(1, storeCalls, where + ": " + target.storeMethod()
                        + " call count vs require/allow = 1");
            }
        }
    }

    // ------------------------------------------------------------------ helpers

    private static String methodBody(String source, String methodName) {
        int nameIdx = source.indexOf(methodName + "(");
        assertTrue(nameIdx >= 0, "missing handler: " + methodName);
        int bodyOpen = source.indexOf('{', nameIdx);
        assertTrue(bodyOpen >= 0, "missing handler body: " + methodName);
        int bodyClose = MixinSourceContractSupport.matching(source, bodyOpen, '{', '}');
        return source.substring(bodyOpen, bodyClose + 1);
    }

    private static String between(String source, String start, String end) {
        int from = source.indexOf(start);
        assertTrue(from >= 0, "missing '" + start + "'");
        int to = source.indexOf(end, from + start.length());
        assertTrue(to > from, "missing '" + end + "' after '" + start + "'");
        return source.substring(from + start.length(), to);
    }

    private static Path findJar(String token) throws IOException {
        if (!Files.isDirectory(MODS_DIR)) {
            return null;
        }
        try (Stream<Path> stream = Files.list(MODS_DIR)) {
            return stream.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().contains(token))
                    .filter(path -> path.getFileName().toString().endsWith(".jar"))
                    .sorted()
                    .findFirst()
                    .orElse(null);
        }
    }

    private static ClassNode readJarClass(ZipFile zip, String internalName) throws IOException {
        ZipEntry entry = zip.getEntry(internalName + ".class");
        assertNotNull(entry, "missing class in kitchen jar: " + internalName);
        ClassNode node = new ClassNode();
        try (var input = zip.getInputStream(entry)) {
            new ClassReader(input.readAllBytes()).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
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

    private static List<String> strings(JsonArray array) {
        List<String> out = new ArrayList<>();
        for (var element : array) {
            out.add(element.getAsString());
        }
        return out;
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