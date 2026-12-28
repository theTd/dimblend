package dimblend.experience.compat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * 独立发布审计 B1–B9 回归契约测试：全程用 ASM 纯静态读取编译后字节码（不触发任何客户端类
 * 或注册表 {@code <clinit>}），钉死各修复点的注解/字节码/资源契约，防回归。
 */
class TrainPowerAuditContractTest {

    @Test
    void fuelCellMixinDefersDiskValidationAndLocksConstantCount() throws Exception {
        // B1：读档延迟校验字段与 @ModifyConstant(require=2, allow=2)
        ClassNode cn = readClass("dimblend/experience/mixin/compat/propulsion/CoralGeneratorFuelCellMixin.class", true);
        FieldNode pending = cn.fields.stream()
                .filter(f -> "dimblend$pendingFuelValidation".equals(f.name))
                .findFirst()
                .orElse(null);
        assertNotNull(pending);
        assertEquals("Z", pending.desc);

        MethodNode cap = findMethod(cn, "dimblend$fuelCellTankCapacity");
        AnnotationNode mc = findAnnotation(cap, "Lorg/spongepowered/asm/mixin/injection/ModifyConstant;");
        assertNotNull(mc);
        assertEquals(2, attr(mc, "require"));
        assertEquals(2, attr(mc, "allow"));
    }

    @Test
    void clutchGoggleTooltipHooksAllThreeReturnsAsCancellable() throws Exception {
        // B4：Create 6.0.10 KineticBlockEntity#addToGoggleTooltip 有 3 处 ireturn
        ClassNode cn = readClass("dimblend/experience/mixin/compat/create/KineticBlockEntityClutchStateMixin.class", true);
        MethodNode m = findMethod(cn, "dimblend$addMismatchTooltip");
        AnnotationNode inject = findAnnotation(m, "Lorg/spongepowered/asm/mixin/injection/Inject;");
        assertNotNull(inject);
        assertEquals(Boolean.TRUE, attr(inject, "cancellable"));
        assertEquals(3, attr(inject, "require"));
        assertEquals(3, attr(inject, "allow"));
        @SuppressWarnings("unchecked")
        List<AnnotationNode> atList = (List<AnnotationNode>) attr(inject, "at");
        assertNotNull(atList);
        assertEquals("RETURN", attr(atList.get(0), "value"));
    }

    @Test
    void rotationPropagatorInvokerExposesAxisAndSpeedModifiers() throws Exception {
        // B5 & B6：复用 Create 自身端面修正与传播连接判定
        ClassNode cn = readClass("dimblend/experience/mixin/compat/create/RotationPropagatorInvoker.class", true);
        assertNotNull(findMethod(cn, "dimblend$getAxisModifier"));
        assertNotNull(findMethod(cn, "dimblend$getRotationSpeedModifier"));
    }

    @Test
    void portableEngineBlockInteractionMixinRegisteredAndCancellable() throws Exception {
        // B7：机械手 FakePlayer 拦截 mixin 注解与 mixins.json 登记
        ClassNode cn = readClass(
                "dimblend/experience/mixin/compat/simulated/PortableEngineBlockInteractionMixin.class", true);
        MethodNode m = findMethod(cn, "dimblend$blockAutomatedFuelUse");
        AnnotationNode inject = findAnnotation(m, "Lorg/spongepowered/asm/mixin/injection/Inject;");
        assertNotNull(inject);
        assertEquals(Boolean.TRUE, attr(inject, "cancellable"));
        assertEquals(1, attr(inject, "require"));
        assertEquals(1, attr(inject, "allow"));

        String mixinsJson = Files.readString(
                Path.of("src/main/resources/dimblend_experience.mixins.json"), StandardCharsets.UTF_8);
        assertTrue(mixinsJson.contains("compat.simulated.PortableEngineBlockInteractionMixin"));
    }

    @Test
    void alternatorRegenRunsBeforeIdleDrainWithStrictCounts() throws Exception {
        // B8：priority 900 < 默认 1000 确保同 tick 先采样再执行低速衰减
        ClassNode regenCn = readClass("dimblend/experience/mixin/compat/cca/AlternatorRegenMixin.class", true);
        AnnotationNode regenMixin = findAnnotation(regenCn, "Lorg/spongepowered/asm/mixin/Mixin;");
        assertNotNull(regenMixin);
        Object regenPriorityObj = attr(regenMixin, "priority");
        int regenPriority = regenPriorityObj instanceof Integer i ? i : 1000;

        ClassNode drainCn = readClass("dimblend/experience/mixin/compat/cca/AlternatorIdleDrainMixin.class", true);
        AnnotationNode drainMixin = findAnnotation(drainCn, "Lorg/spongepowered/asm/mixin/Mixin;");
        assertNotNull(drainMixin);
        Object drainPriorityObj = attr(drainMixin, "priority");
        int drainPriority = drainPriorityObj instanceof Integer i ? i : 1000;

        assertTrue(regenPriority < drainPriority,
                "AlternatorRegenMixin priority(" + regenPriority + ") 必须早于 AlternatorIdleDrainMixin("
                        + drainPriority + ")");

        MethodNode drain = findMethod(drainCn, "dimblend$drainWhenIdle");
        AnnotationNode inject = findAnnotation(drain, "Lorg/spongepowered/asm/mixin/injection/Inject;");
        assertNotNull(inject);
        assertEquals(1, attr(inject, "require"));
        assertEquals(1, attr(inject, "allow"));
    }

    @Test
    void alternatorCollarUsesFullTexturePathAndDeclaresVisualizerWrapper() throws Exception {
        // B9：RenderType.entityCutoutNoCull 需要 textures/...png 全路径 + Flywheel 视觉包装
        ClassNode cn = readClass("dimblend/experience/client/compat/cca/AlternatorCollarRenderer.class", false);
        assertNotNull(findMethod(cn, "registerVisualizer"));
        MethodNode clinit = findMethod(cn, "<clinit>");
        boolean hasFullTexturePath = false;
        for (AbstractInsnNode insn : clinit.instructions) {
            if (insn instanceof LdcInsnNode ldc && "textures/block/brass_block.png".equals(ldc.cst)) {
                hasFullTexturePath = true;
                break;
            }
        }
        assertTrue(hasFullTexturePath, "BRASS_TEXTURE 必须使用完整资源路径 textures/block/brass_block.png");
    }

    private static ClassNode readClass(String resourcePath, boolean skipCode) throws Exception {
        try (InputStream in = TrainPowerAuditContractTest.class.getClassLoader().getResourceAsStream(resourcePath)) {
            assertNotNull(in, "Missing bytecode for " + resourcePath);
            ClassNode cn = new ClassNode();
            int flags = skipCode ? (ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG) : ClassReader.SKIP_DEBUG;
            new ClassReader(in).accept(cn, flags);
            return cn;
        }
    }

    private static MethodNode findMethod(ClassNode cn, String name) {
        return cn.methods.stream()
                .filter(m -> m.name.equals(name))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing method " + name + " in " + cn.name));
    }

    private static AnnotationNode findAnnotation(ClassNode cn, String desc) {
        AnnotationNode found = findIn(cn.visibleAnnotations, desc);
        return found != null ? found : findIn(cn.invisibleAnnotations, desc);
    }

    private static AnnotationNode findAnnotation(MethodNode mn, String desc) {
        AnnotationNode found = findIn(mn.visibleAnnotations, desc);
        return found != null ? found : findIn(mn.invisibleAnnotations, desc);
    }

    private static AnnotationNode findIn(List<AnnotationNode> list, String desc) {
        if (list == null) {
            return null;
        }
        return list.stream().filter(a -> desc.equals(a.desc)).findFirst().orElse(null);
    }

    private static Object attr(AnnotationNode ann, String key) {
        if (ann.values == null) {
            return null;
        }
        for (int i = 0; i + 1 < ann.values.size(); i += 2) {
            if (key.equals(ann.values.get(i))) {
                return ann.values.get(i + 1);
            }
        }
        return null;
    }
}
