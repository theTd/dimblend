package dimblend.compat;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.TestSourceTree;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Static contract for the Sable attack push cap (core {@code dimblend} module):
 * every attack entry point has a mixin registered in the optional Sable config, the
 * TACZ-targeting mixin is gated by class presence in {@code SableMixinPlugin}, and the
 * old unpowered X-speed cap is completely gone from {@code DimBlend}.
 */
class SableAttackPushCapContractTest {
    private static final List<String> MIXINS = List.of(
            "PunchSubLevelAttackPushMixin",
            "RigidBodyAttackPushMixin",
            "AbstractArrowAttackPushMixin",
            "ExplosionAttackPushMixin",
            "TaczExplodeUtilAttackPushMixin"
    );

    private static String source(String relative) throws IOException {
        return Files.readString(TestSourceTree.mainFile(relative), StandardCharsets.UTF_8);
    }

    /** Joins Java adjacent string-literal concatenations so annotation descriptors can be pinned. */
    private static String joined(String javaSource) {
        return javaSource.replaceAll("\"\\s*\\+\\s*\"", "");
    }

    private static String registeredMixinSource(String name) throws IOException {
        String config = source("resources/dimblend.sable.mixins.json");
        assertTrue(config.contains("dimblend.mixin.sable.SableMixinPlugin"));
        assertTrue(config.contains("\"sable." + name + "\""), name);
        return joined(source("java/dimblend/mixin/sable/" + name + ".java"));
    }

    @Test
    void allAttackPushMixinsAreRegisteredInTheSableConfig() throws IOException {
        for (String mixin : MIXINS) {
            registeredMixinSource(mixin);
        }
    }

    @Test
    void punchCapsAllThreeDirectImpulseCallSites() throws IOException {
        String mixin = registeredMixinSource("PunchSubLevelAttackPushMixin");
        assertTrue(mixin.contains("@Mixin(ServerboundPunchSubLevelPacket.class)"));
        assertTrue(mixin.contains("@WrapOperation("));
        assertTrue(mixin.contains("method = \"handle\""));
        assertTrue(mixin.contains("Ldev/ryanhcode/sable/api/physics/PhysicsPipeline;"
                + "applyImpulse(Ldev/ryanhcode/sable/api/physics/PhysicsPipelineBody;"
                + "Lorg/joml/Vector3dc;Lorg/joml/Vector3dc;)V"), "must pin PhysicsPipeline.applyImpulse descriptor");
        assertTrue(mixin.contains("require = 3"), "pins all three handle() impulse call sites");
        assertTrue(mixin.contains("allow = 3"), "pins all three handle() impulse call sites");
        assertTrue(mixin.contains("SableAttackPushCap.snapshotVelocity(pipeline, body)"));
        assertTrue(mixin.contains("SableAttackPushCap.applyClampDelta(pipeline, body, pre, post)"));
        assertFalse(mixin.contains("@Redirect"), "must wrap, not drop the original impulse");
    }

    @Test
    void rigidBodyHandleCapsArrowExplosionAndVelocityKickBehindScopeGuard() throws IOException {
        String mixin = registeredMixinSource("RigidBodyAttackPushMixin");
        assertTrue(mixin.contains("@Mixin(RigidBodyHandle.class)"));
        assertTrue(mixin.contains("applyImpulseAtPoint(Lorg/joml/Vector3dc;Lorg/joml/Vector3dc;)V"));
        assertTrue(mixin.contains("applyImpulseAtPoint(Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;)V"));
        assertTrue(mixin.contains("addLinearAndAngularVelocity(Lorg/joml/Vector3dc;Lorg/joml/Vector3dc;)V"));
        assertTrue(mixin.contains("SableAttackPushCapRules.attackScopeActive()"));
        assertTrue(mixin.contains("SableAttackPushCap.applyClampDelta(pipeline, body, pre, post)"));
        assertTrue(mixin.contains("require = 1"));
        assertTrue(mixin.contains("allow = 1"));
    }

    @Test
    void arrowScopesOnHitBlockAndRestoresInFinally() throws IOException {
        String mixin = registeredMixinSource("AbstractArrowAttackPushMixin");
        assertTrue(mixin.contains("@Mixin(AbstractArrow.class)"));
        assertTrue(mixin.contains("@WrapMethod(method = \"onHitBlock\", require = 1, allow = 1)"));
        assertTrue(mixin.contains("SableAttackPushCapRules.runInAttackScope(() -> original.call(result))"));
    }

    @Test
    void explosionScopesOnExplodeAndRestoresInFinally() throws IOException {
        String mixin = registeredMixinSource("ExplosionAttackPushMixin");
        assertTrue(mixin.contains("@Mixin(Explosion.class)"));
        assertTrue(mixin.contains("@WrapMethod(method = \"explode\", require = 1, allow = 1)"));
        assertTrue(mixin.contains("SableAttackPushCapRules.runInAttackScope(() -> original.call())"));
    }

    @Test
    void taczExplodeUtilIsWrappedWithoutCompileDependencyOnTacz() throws IOException {
        String mixin = registeredMixinSource("TaczExplodeUtilAttackPushMixin");
        assertTrue(mixin.contains("@Mixin(targets = \"com.tacz.guns.util.ExplodeUtil\", remap = false)"));
        assertTrue(mixin.contains("method = \"createExplosion(Lnet/minecraft/world/entity/Entity;"
                + "Lnet/minecraft/world/entity/Entity;FFZZLnet/minecraft/world/phys/Vec3;)V\""));
        assertTrue(mixin.contains("private static void"));
        assertTrue(mixin.contains("@WrapMethod("));
        assertTrue(mixin.contains("SableAttackPushCapRules.runInAttackScope("));
        assertTrue(mixin.contains("() -> original.call("));
    }

    @Test
    void sableMixinPluginGatesTaczMixinByClassPresence() throws IOException {
        String plugin = source("java/dimblend/mixin/sable/SableMixinPlugin.java");
        assertTrue(plugin.contains("getModFileById(\"sable\")"));
        assertTrue(plugin.contains("TaczExplodeUtilAttackPushMixin"));
        assertTrue(plugin.contains("com/tacz/guns/util/ExplodeUtil.class"));
        assertTrue(plugin.contains("probe("));
        assertFalse(plugin.contains("Class.forName("), "mixin config phase must not define mod classes");
        assertTrue(plugin.contains("if (!SABLE_PRESENT)"));
    }

    @Test
    void oldUnpoweredXSpeedCapIsRemovedFromDimBlendAndSources() throws IOException {
        String dimBlend = source("java/dimblend/DimBlend.java");
        assertFalse(dimBlend.contains("UnpoweredTrainXSpeedCap"), "old cap must not be registered");
        assertFalse(dimBlend.contains("ModList.get().isLoaded(\"simurail\")"), "old Simurail gate must be gone");
        Path oldImpl = TestSourceTree.mainFile("java/dimblend/purge/UnpoweredTrainXSpeedCap.java");
        Path oldRules = TestSourceTree.mainFile("java/dimblend/purge/UnpoweredTrainXSpeedCapRules.java");
        assertFalse(Files.exists(oldImpl), "old UnpoweredTrainXSpeedCap must be deleted");
        assertFalse(Files.exists(oldRules), "old UnpoweredTrainXSpeedCapRules must be deleted");
        assertTrue(Files.exists(TestSourceTree.mainFile("java/dimblend/compat/SableAttackPushCap.java")));
        assertTrue(Files.exists(TestSourceTree.mainFile("java/dimblend/compat/SableAttackPushCapRules.java")));
    }
}
