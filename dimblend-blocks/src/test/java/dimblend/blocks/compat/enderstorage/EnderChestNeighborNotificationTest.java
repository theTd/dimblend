package dimblend.blocks.compat.enderstorage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * 工厂仪表 20 tick 0 库存闪烁回归：列车末影箱与上游 EnderStorage 末影箱的 20 tick 通知
 * 必须是 {@code Level#updateNeighbourForOutputSignal}，不能再调
 * {@code Level#updateNeighborsAt}（后者触发 Create 包装机 {@code neighborChanged}，
 * 清空能力缓存让仪表每秒闪一次 0 库存）。反过来，换频作废了旧接口时必须立即
 * {@code updateNeighborsAt}，否则包装机最多 63 tick 还在用旧频道。
 *
 * <p>直接读编译产物字节码（ASM），不是对源码做正则：只有真正编译进 class 的调用才算数。</p>
 */
class EnderChestNeighborNotificationTest {

    private static final String TRAIN_CHEST_BE =
            "dimblend/blocks/compat/enderstorage/TrainEnderChestBlockEntity";
    private static final String MIXIN_CLASS = "dimblend/blocks/mixin/TileEnderChestNeighborMixin";
    private static final String OWNER_MIXIN_CLASS = "dimblend/blocks/mixin/TileFrequencyOwnerNeighborMixin";
    private static final String UPSTREAM_TARGET = "codechicken.enderstorage.tile.TileEnderChest";
    private static final String UPSTREAM_OWNER = "codechicken/enderstorage/tile/TileFrequencyOwner";
    private static final String SET_FREQ_DESC = "(Lcodechicken/enderstorage/api/Frequency;)V";
    private static final String OPERATION = "com/llamalad7/mixinextras/injector/wrapoperation/Operation";
    /** 列车箱里唯一允许调 updateNeighborsAt 的方法。 */
    private static final String NOTIFIER = "notifyHandlerReplaced";

    private static final String LEVEL_OWNER = "net/minecraft/world/level/Level";
    private static final String NOTIFY_DESC =
            "(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/Block;)V";
    private static final String UPDATE_NEIGHBORS_AT =
            "Lnet/minecraft/world/level/Level;updateNeighborsAt" + NOTIFY_DESC;
    private static final String UPDATE_OUTPUT_SIGNAL =
            "Lnet/minecraft/world/level/Level;updateNeighbourForOutputSignal" + NOTIFY_DESC;

    @Test
    void trainChestTickNotifiesOutputSignalAndNeverUpdateNeighborsAt() throws IOException {
        ClassNode node = readBytecode(TRAIN_CHEST_BE);

        MethodNode tick = node.methods.stream()
                .filter(method -> method.name.equals("tick") && method.desc.equals("()V"))
                .findFirst()
                .orElseThrow(() -> new AssertionError("TrainEnderChestBlockEntity#tick()V 缺失"));

        int outputSignalCalls = 0;
        for (AbstractInsnNode insn : tick.instructions) {
            if (insn instanceof MethodInsnNode call && call.owner.equals(LEVEL_OWNER)) {
                if (call.name.equals("updateNeighbourForOutputSignal") && call.desc.equals(NOTIFY_DESC)) {
                    outputSignalCalls++;
                }
                assertFalse(call.name.equals("updateNeighborsAt"),
                        "tick() 不能再调 updateNeighborsAt：会触发 Create 包装机 neighborChanged，清空能力缓存");
            }
        }
        assertEquals(1, outputSignalCalls,
                "tick() 必须且只能调一次 Level#updateNeighbourForOutputSignal(BlockPos, Block)");

        // 周期刷新、频道锁状态同步与区块加载路径，连同它们在本类里间接调到的方法，都不许走 updateNeighborsAt。
        for (String entry : List.of("tick", "syncStatus", "status", "track", "setLevel", "onLoad", "setRemoved",
                "onFrequencySet", "getItemHandler", "comparatorOutput")) {
            assertFalse(reachable(node, entry).contains(NOTIFIER), entry + " 不得触发 neighborChanged");
        }
    }

    /** 换频会作废已交出去的接口，必须立即 neighborChanged，否则包装机最多 63 tick 把旧接口看成空箱。 */
    @Test
    void trainChestNotifiesNeighborsOnlyWhenItsHandlerIsReplaced() throws IOException {
        ClassNode node = readBytecode(TRAIN_CHEST_BE);

        assertEquals(List.of(NOTIFIER), node.methods.stream()
                .filter(method -> calls(method, LEVEL_OWNER, "updateNeighborsAt") > 0).map(m -> m.name).toList());
        assertEquals(List.of("loadAdditional", "setFreq"), node.methods.stream()
                .filter(method -> calls(method, TRAIN_CHEST_BE, NOTIFIER) > 0).map(m -> m.name).sorted().toList());

        MethodNode notifier = method(node, NOTIFIER, "()V");
        assertTrue(indexOfField(notifier, "isClientSide") >= 0
                        && indexOfField(notifier, "isClientSide") < indexOfCall(notifier, "updateNeighborsAt"),
                "只在服务端通知");
        // 先换完频率（旧接口已作废）再通知，否则邻居重取到的还是旧接口。
        MethodNode setFreq = method(node, "setFreq", SET_FREQ_DESC);
        int superCall = indexOfCall(setFreq, "setFreq");
        assertTrue(superCall >= 0 && superCall < indexOfCall(setFreq, NOTIFIER));
        MethodNode load = method(node, "loadAdditional", null);
        assertTrue(indexOfCall(load, "revoke") >= 0 && indexOfCall(load, "revoke") < indexOfCall(load, NOTIFIER));
    }

    /** 上游事实：为什么挂 setFreq 而不是 onFrequencySet。EnderStorage 升级改了结构时这里先红。 */
    @Test
    void upstreamSetFreqIsTheOnlyRuntimeChannelChangeEntry() throws IOException {
        ClassNode owner = readBytecode(UPSTREAM_OWNER);
        MethodNode setFreq = method(owner, "setFreq", SET_FREQ_DESC);
        assertEquals(1, calls(setFreq, UPSTREAM_OWNER, "onFrequencySet"));
        assertTrue(calls(method(owner, "setLevel", null), UPSTREAM_OWNER, "onFrequencySet") > 0,
                "setLevel（区块加载）也会调 onFrequencySet，所以不能挂在那里");
        assertTrue(readBytecode(UPSTREAM_TARGET.replace('.', '/')).methods.stream()
                .noneMatch(method -> method.name.equals("setFreq")), "TileEnderChest 若自己覆写 setFreq，需要重新选注入点");
    }

    @Test
    void upstreamChannelChangeMixinNotifiesNeighborsAfterTheChange() throws IOException {
        ClassNode node = readBytecode(OWNER_MIXIN_CLASS);
        assertNotNull(annotation(node, "Lorg/spongepowered/asm/mixin/Pseudo;"), "EnderStorage 是软依赖");
        AnnotationNode mixin = annotation(node, "Lorg/spongepowered/asm/mixin/Mixin;");
        assertEquals(List.of(UPSTREAM_OWNER.replace('/', '.')), element(mixin, "targets"));
        assertEquals(Boolean.FALSE, element(mixin, "remap"));

        String wrapMethod = "Lcom/llamalad7/mixinextras/injector/wrapmethod/WrapMethod;";
        MethodNode handler = node.methods.stream().filter(method -> annotation(method, wrapMethod) != null)
                .findFirst().orElseThrow(() -> new AssertionError("缺少 @WrapMethod 处理函数"));
        assertTrue((handler.access & Opcodes.ACC_PRIVATE) != 0 && (handler.access & Opcodes.ACC_STATIC) == 0);
        AnnotationNode wrap = annotation(handler, wrapMethod);
        assertEquals(List.of("setFreq" + SET_FREQ_DESC), element(wrap, "method"));
        assertEquals(1, element(wrap, "require"));
        assertEquals(1, element(wrap, "allow"));

        assertEquals(1, calls(handler, OPERATION, "call"), "原方法必须且只能执行一次");
        assertEquals(1, calls(handler, LEVEL_OWNER, "updateNeighborsAt"));
        int original = indexOfCall(handler, "call");
        int changed = indexOfCall(handler, "equals");
        int serverOnly = indexOfField(handler, "isClientSide");
        int notify = indexOfCall(handler, "updateNeighborsAt");
        assertTrue(original < changed && changed < serverOnly && serverOnly < notify,
                "顺序：换频 → 确认真的变了 → 仅服务端 → 通知邻居");
    }

    @Test
    void upstreamTileEnderChestMixinWrapsTickNeighborUpdateAsOutputSignalOnly() throws IOException {
        ClassNode node = readBytecode(MIXIN_CLASS);

        assertNotNull(annotation(node, "Lorg/spongepowered/asm/mixin/Pseudo;"),
                "TileEnderChestNeighborMixin 必须带 @Pseudo（EnderStorage 是软依赖）");
        AnnotationNode mixin = annotation(node, "Lorg/spongepowered/asm/mixin/Mixin;");
        assertNotNull(mixin, "TileEnderChestNeighborMixin 必须带 @Mixin");
        assertEquals(List.of(UPSTREAM_TARGET), element(mixin, "targets"),
                "@Mixin 目标必须是上游 codechicken.enderstorage.tile.TileEnderChest");
        assertEquals(Boolean.FALSE, element(mixin, "remap"), "第三方目标类必须 remap = false");

        MethodNode handler = node.methods.stream()
                .filter(method -> annotation(method, "Lcom/llamalad7/mixinextras/injector/wrapoperation/WrapOperation;") != null)
                .findFirst()
                .orElseThrow(() -> new AssertionError("TileEnderChestNeighborMixin 缺少 @WrapOperation 处理函数"));

        assertTrue((handler.access & Opcodes.ACC_PRIVATE) != 0, "mixin 处理函数必须 private");
        assertTrue((handler.access & Opcodes.ACC_STATIC) == 0, "mixin 处理函数必须是实例方法");

        AnnotationNode wrap = annotation(handler,
                "Lcom/llamalad7/mixinextras/injector/wrapoperation/WrapOperation;");
        assertEquals(List.of("tick"), element(wrap, "method"), "必须包 TileEnderChest#tick()");
        assertEquals(Integer.valueOf(1), element(wrap, "require"), "require = 1 钉死匹配数");
        assertEquals(Integer.valueOf(1), element(wrap, "allow"), "allow = 1 钉死匹配数");

        // @WrapOperation#at() 是 At[]，ASM 里存成 List<AnnotationNode>（单元素也如此）。
        Object atValue = element(wrap, "at");
        assertNotNull(atValue, "@WrapOperation 必须带 @At");
        AnnotationNode at;
        if (atValue instanceof List<?> ats) {
            assertEquals(1, ats.size(), "@WrapOperation 只允许一个 @At");
            at = (AnnotationNode) ats.get(0);
        } else {
            at = (AnnotationNode) atValue;
        }
        assertNotNull(at, "@WrapOperation 必须带 @At");
        assertEquals("INVOKE", element(at, "value"), "注入点必须是方法调用");
        assertEquals(UPDATE_NEIGHBORS_AT, element(at, "target"),
                "@At 必须精确指向 Level#updateNeighborsAt(BlockPos, Block)V");

        int outputSignalCalls = 0;
        for (AbstractInsnNode insn : handler.instructions) {
            if (insn instanceof MethodInsnNode call) {
                assertFalse(call.owner.equals("com/llamalad7/mixinextras/injector/wrapoperation/Operation")
                                && call.name.equals("call"),
                        "处理函数不得调用 original.call(...)（那会仍触发 updateNeighborsAt）");
                if (call.owner.equals(LEVEL_OWNER) && call.name.equals("updateNeighbourForOutputSignal")
                        && call.desc.equals(NOTIFY_DESC)) {
                    outputSignalCalls++;
                }
            }
        }
        assertEquals(1, outputSignalCalls,
                "处理函数必须把调用重定向到 Level#updateNeighbourForOutputSignal(BlockPos, Block)");
    }

    @Test
    void mixinIsRegisteredInCommonConfigAndGatedOnEnderstorage() throws IOException {
        try (InputStream in = EnderChestNeighborNotificationTest.class
                .getResourceAsStream("/dimblend_blocks.mixins.json")) {
            assertNotNull(in, "缺少 dimblend_blocks.mixins.json");
            JsonObject config = JsonParser.parseString(
                    new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
            JsonArray common = config.getAsJsonArray("mixins");
            for (String name : List.of("TileEnderChestNeighborMixin", "TileFrequencyOwnerNeighborMixin")) {
                assertTrue(common.contains(new JsonPrimitive(name)),
                        name + " 必须注册进 dimblend_blocks.mixins.json 的 mixins 数组");
            }
            JsonArray client = config.getAsJsonArray("client");
            for (JsonElement element : client) {
                assertFalse("TileEnderChestNeighborMixin".equals(element.getAsString()),
                        "tick 双端都跑，不能只注册在 client 数组");
            }
        }

        Path plugin = Path.of("src/main/java/dimblend/blocks/mixin/DimBlendBlocksMixinPlugin.java");
        assertTrue(Files.exists(plugin), "missing source file " + plugin.toAbsolutePath());
        String pluginSource = Files.readString(plugin, StandardCharsets.UTF_8);
        assertTrue(pluginSource.contains("mixinClassName.endsWith(\".TileEnderChestNeighborMixin\")"),
                "MixinPlugin 必须门控 TileEnderChestNeighborMixin");
        int gate = pluginSource.indexOf("mixinClassName.endsWith(\".TileEnderChestNeighborMixin\")");
        int gateEnd = pluginSource.indexOf('}', gate);
        assertTrue(gate >= 0 && gateEnd > gate, "找不到 TileEnderChestNeighborMixin 门控分支");
        String branch = pluginSource.substring(gate, gateEnd);
        assertTrue(branch.contains("mixinClassName.endsWith(\".TileFrequencyOwnerNeighborMixin\")"),
                "两个末影箱 mixin 同一门控");
        assertTrue(branch.contains("isLoaded(\"enderstorage\")"),
                "门控必须要求 enderstorage 模组在场");
        assertTrue(branch.contains("hasClassResource(targetClassName.replace('.', '/') + \".class\")"),
                "门控必须探测目标类资源存在（EnderStorage 类被裁剪/改包时不注入）");
    }

    // —— 字节码读取 ——

    private static MethodNode method(ClassNode node, String name, String desc) {
        List<MethodNode> found = node.methods.stream()
                .filter(method -> method.name.equals(name) && (desc == null || method.desc.equals(desc))).toList();
        assertEquals(1, found.size(), node.name + "#" + name);
        return found.get(0);
    }

    private static int calls(MethodNode method, String owner, String name) {
        int count = 0;
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call && call.owner.equals(owner) && call.name.equals(name)) {
                count++;
            }
        }
        return count;
    }

    private static int indexOfCall(MethodNode method, String name) {
        for (int index = 0; index < method.instructions.size(); index++) {
            if (method.instructions.get(index) instanceof MethodInsnNode call && call.name.equals(name)) {
                return index;
            }
        }
        return -1;
    }

    private static int indexOfField(MethodNode method, String name) {
        for (int index = 0; index < method.instructions.size(); index++) {
            if (method.instructions.get(index) instanceof FieldInsnNode field && field.name.equals(name)) {
                return index;
            }
        }
        return -1;
    }

    /** 从 {@code entry} 出发、沿本类内部的直接调用能到达的方法名（含自身）。 */
    private static Set<String> reachable(ClassNode node, String entry) {
        assertTrue(node.methods.stream().anyMatch(method -> method.name.equals(entry)), "缺少方法 " + entry);
        Set<String> seen = new HashSet<>(Set.of(entry));
        Deque<String> pending = new ArrayDeque<>(seen);
        while (!pending.isEmpty()) {
            String current = pending.pop();
            for (MethodNode method : node.methods) {
                if (!method.name.equals(current)) {
                    continue;
                }
                for (AbstractInsnNode insn : method.instructions) {
                    if (insn instanceof MethodInsnNode call && call.owner.equals(node.name) && seen.add(call.name)) {
                        pending.push(call.name);
                    }
                }
            }
        }
        return seen;
    }

    private static ClassNode readBytecode(String owner) throws IOException {
        try (InputStream input = EnderChestNeighborNotificationTest.class.getClassLoader()
                .getResourceAsStream(owner + ".class")) {
            assertNotNull(input, "字节码缺失: " + owner);
            ClassNode node = new ClassNode();
            new ClassReader(input).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            return node;
        }
    }

    private static AnnotationNode annotation(ClassNode node, String desc) {
        AnnotationNode found = find(node.visibleAnnotations, desc);
        return found != null ? found : find(node.invisibleAnnotations, desc);
    }

    private static AnnotationNode annotation(MethodNode node, String desc) {
        AnnotationNode found = find(node.visibleAnnotations, desc);
        return found != null ? found : find(node.invisibleAnnotations, desc);
    }

    private static AnnotationNode find(List<AnnotationNode> annotations, String desc) {
        if (annotations == null) {
            return null;
        }
        for (AnnotationNode annotation : annotations) {
            if (desc.equals(annotation.desc)) {
                return annotation;
            }
        }
        return null;
    }

    /** 注解元素按 [name, value, name, value, ...] 平铺存放。 */
    private static Object element(AnnotationNode annotation, String name) {
        if (annotation.values == null) {
            return null;
        }
        for (int index = 0; index + 1 < annotation.values.size(); index += 2) {
            if (name.equals(annotation.values.get(index))) {
                return annotation.values.get(index + 1);
            }
        }
        return null;
    }
}