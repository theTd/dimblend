package dimblend.experience.compat.cdg;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import dimblend.experience.audit.MixinSourceContractSupport;
import java.io.IOException;
import java.util.List;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;

/**
 * 1224 三个 mixin 的静态契约：单测不应用 mixin，这里直接在 Create / CDG 的字节码上数注入点，
 * 任何一处不再是 1 就说明 {@code require = 1, allow = 1} 会在实机启动时失败。
 */
class DieselDesyncMixinContractTest {

    private static final String KINETIC = "com/simibubi/create/content/kinetics/base/KineticBlockEntity";
    private static final String ENGINES = "com/jesz/createdieselgenerators/content/diesel_engine/";
    private static final List<String> ENGINE_CLASSES = List.of(
            ENGINES + "huge/HugeDieselEngineBlockEntity",
            ENGINES + "normal/DieselEngineBlockEntity",
            ENGINES + "modular/ModularDieselEngineBlockEntity");

    private static final String SHUTDOWN = "compat.create.KineticShutdownSyncMixin";
    private static final String DRAIN = "compat.cdg.CdgClientFuelDrainGuardMixin";
    private static final String AUDIO = "compat.cdg.CdgEngineRpmAudioMixin";

    @Test
    void validateKineticsWritesSpeedExactlyOnce() throws IOException {
        assertEquals(1, count(KINETIC, "validateKinetics", insn -> insn instanceof FieldInsnNode field
                && field.getOpcode() == Opcodes.PUTFIELD && field.owner.equals(KINETIC)
                && field.name.equals("speed") && field.desc.equals("F")));
    }

    @Test
    void everyEngineHasOneDrainOneEnabledCheckAndOneSetPitch() throws IOException {
        for (String engine : ENGINE_CLASSES) {
            assertEquals(1, count(engine, "tick", insn -> insn instanceof MethodInsnNode call
                    && call.name.equals("drain") && call.desc.equals(
                            "(ILnet/neoforged/neoforge/fluids/capability/IFluidHandler$FluidAction;)"
                                    + "Lnet/neoforged/neoforge/fluids/FluidStack;")), engine + " drain");
            assertEquals(1, count(engine, "tickClient", insn -> insn instanceof MethodInsnNode call
                    && call.name.equals("enabled") && call.desc.equals("()Z")), engine + " enabled");
            assertEquals(1, count(engine, "tickClient", insn -> insn instanceof MethodInsnNode call
                    && call.owner.equals(ENGINES + "EngineSoundInstance")
                    && call.name.equals("setPitch") && call.desc.equals("(F)V")), engine + " setPitch");
            assertEquals(1, count(engine, "tickClient", insn -> insn instanceof MethodInsnNode call
                    && call.owner.equals(ENGINES + "EngineSoundInstance")
                    && call.name.equals("setVolume") && call.desc.equals("(F)V")), engine + " setVolume");
        }
    }

    @Test
    void audioMixinIsClientOnlyAndTheOtherTwoAreCommon() throws IOException {
        JsonObject config = JsonParser.parseString(MixinSourceContractSupport.readSource(
                "src/main/resources/dimblend_experience.mixins.json")).getAsJsonObject();
        JsonArray common = config.getAsJsonArray("mixins");
        JsonArray client = config.getAsJsonArray("client");
        assertTrue(client.contains(new JsonPrimitive(AUDIO)));
        assertFalse(common.contains(new JsonPrimitive(AUDIO)));
        for (String mixin : List.of(SHUTDOWN, DRAIN)) {
            assertTrue(common.contains(new JsonPrimitive(mixin)), mixin);
            assertFalse(client.contains(new JsonPrimitive(mixin)), mixin);
        }
    }

    @Test
    void injectorsArePinnedAndMembersPrivate() throws IOException {
        Pattern injector = Pattern.compile("@(WrapOperation|WrapMethod|ModifyArg|ModifyExpressionValue)\\(");
        Pattern openMember = Pattern.compile("(?m)^    (?:public|protected|static)\\b");
        for (String mixin : List.of(SHUTDOWN, DRAIN, AUDIO)) {
            String source = MixinSourceContractSupport.stripComments(MixinSourceContractSupport.readSource(
                    "src/main/java/dimblend/experience/mixin/" + mixin.replace('.', '/') + ".java"));
            long injectors = injector.matcher(source).results().count();
            assertTrue(injectors > 0, mixin);
            assertEquals(injectors, Pattern.compile("require = 1, allow = 1").matcher(source).results().count(), mixin);
            assertFalse(openMember.matcher(source).find(), mixin + " must only have private members");
        }
    }

    @Test
    void shutdownDetachesBeforeZeroingAndLeavesTheSimulatedRedirectAlone() throws IOException {
        String source = MixinSourceContractSupport.stripComments(MixinSourceContractSupport.readSource(
                "src/main/java/dimblend/experience/mixin/compat/create/KineticShutdownSyncMixin.java"));
        int detach = source.indexOf("instance.detachKinetics();");
        int zero = source.indexOf("original.call(instance, 0.0F);");
        assertTrue(detach > 0 && zero > detach, "detachKinetics is a no-op once speed is 0");
        assertFalse(source.contains("getBlockEntity"), "Simulated already redirects Level.getBlockEntity here");
    }

    private static long count(String owner, String method, Predicate<AbstractInsnNode> filter) throws IOException {
        try (var input = DieselDesyncMixinContractTest.class.getClassLoader()
                .getResourceAsStream(owner + ".class")) {
            assertNotNull(input, owner);
            ClassNode node = new ClassNode();
            new ClassReader(input).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            var target = node.methods.stream()
                    .filter(candidate -> candidate.name.equals(method) && candidate.desc.equals("()V"))
                    .findFirst().orElseThrow();
            long hits = 0;
            for (AbstractInsnNode insn : target.instructions) {
                if (filter.test(insn)) {
                    hits++;
                }
            }
            return hits;
        }
    }
}
