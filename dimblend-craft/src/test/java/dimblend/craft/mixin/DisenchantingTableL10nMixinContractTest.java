package dimblend.craft.mixin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

import dimblend.craft.mixin.client.DisenchantingMenuScreenMixin;

/**
 * 魔咒拆解台界面中文化 mixin 的契约测试（2026-12-21，batch 1221）。
 *
 * <p>对应目标 {@code disenchanting_table-merged-1.21.1-5.0.2.jar} 的
 * {@code DisenchantingMenuScreen#renderBg(Lnet/minecraft/client/gui/GuiGraphics;FII)V}
 * 内偏移 164-169 的唯一一处 {@code Component.literal("Insufficient Experience!")}。
 * 目标 mod 不在本模块编译/单测类路径上，这里只验证：配置段、门控、注解目标与命中数钉死、
 * mixin 成员纪律；运行期加载由双端启动与实机路径保证。</p>
 */
class DisenchantingTableL10nMixinContractTest {

    private static final String TARGET_CLASS =
            "neoforge.com.cursee.disenchanting_table.client.gui.screens.DisenchantingMenuScreen";
    private static final String TARGET_RESOURCE =
            "neoforge/com/cursee/disenchanting_table/client/gui/screens/DisenchantingMenuScreen.class";
    private static final String MIXIN_CLASS = "dimblend.craft.mixin.client.DisenchantingMenuScreenMixin";
    private static final String RENDER_BG_DESC = "renderBg(Lnet/minecraft/client/gui/GuiGraphics;FII)V";
    private static final String COMPONENT_LITERAL_CALL =
            "Lnet/minecraft/network/chat/Component;literal(Ljava/lang/String;)Lnet/minecraft/network/chat/MutableComponent;";

    @Test
    void mixinJsonRegistersDisenchantingMixinInClientListOnly() throws Exception {
        byte[] bytes = DisenchantingTableL10nMixinContractTest.class
                .getResourceAsStream("/dimblend_craft.mixins.json") != null
                ? DisenchantingTableL10nMixinContractTest.class
                        .getResourceAsStream("/dimblend_craft.mixins.json").readAllBytes()
                : null;
        assertNotNull(bytes, "缺少 dimblend_craft.mixins.json");
        JsonObject config = JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject();

        assertEquals("dimblend.craft.mixin", config.get("package").getAsString());
        assertEquals("dimblend.craft.mixin.DimBlendCraftMixinPlugin", config.get("plugin").getAsString());

        Set<String> client = asSet(config.getAsJsonArray("client"));
        Set<String> common = asSet(config.getAsJsonArray("mixins"));
        assertTrue(client.contains("client.DisenchantingMenuScreenMixin"),
                "client 段必须登记 client.DisenchantingMenuScreenMixin");
        assertFalse(common.contains("client.DisenchantingMenuScreenMixin"),
                "客户端界面 mixin 不得登记在通用段");
        for (String entry : common) {
            assertFalse(entry.contains("Disenchanting"), "通用段出现了客户端 Disenchanting mixin: " + entry);
        }
        for (String entry : client) {
            assertFalse(entry.contains("Disenchanting") && !entry.equals("client.DisenchantingMenuScreenMixin"),
                    "client 段出现未预期的 Disenchanting mixin: " + entry);
        }
        // 配置里的全名与插件门控常量、契约类名一致
        assertEquals(MIXIN_CLASS, "dimblend.craft.mixin." + "client.DisenchantingMenuScreenMixin");
    }

    @Test
    void pluginGatesDisenchantingMixinByTargetClassResource() {
        ClassLoader loader = DisenchantingTableL10nMixinContractTest.class.getClassLoader();
        // 单测类路径没有 disenchanting_table，目标类资源必须查不到
        assertNull(loader.getResource(TARGET_RESOURCE),
                "单测类路径不应包含 disenchanting_table（若包含则本测试的门控断言失去意义）");
        assertFalse(DimBlendCraftMixinPlugin.classPresent(TARGET_RESOURCE));
        assertTrue(DimBlendCraftMixinPlugin.classPresent("dimblend/craft/mixin/DimBlendCraftMixinPlugin.class"),
                "classPresent 对真实存在的资源应返回 true");

        DimBlendCraftMixinPlugin plugin = new DimBlendCraftMixinPlugin();
        assertFalse(plugin.shouldApplyMixin(TARGET_CLASS, MIXIN_CLASS),
                "disenchanting_table 缺席时必须跳过该 mixin（否则目标类缺失会崩加载）");
        assertEquals("dimblend.craft.mixin.client.DisenchantingMenuScreenMixin",
                DimBlendCraftMixinPlugin.DISENCHANTING_MENU_MIXIN);
        assertEquals(TARGET_RESOURCE, DimBlendCraftMixinPlugin.DISENCHANTING_MENU_SCREEN_RESOURCE);
        // 原有语言覆盖 mixin 仍不受任何门控影响
        assertTrue(plugin.shouldApplyMixin("net.minecraft.client.resources.language.LanguageManager",
                "dimblend.craft.mixin.client.LanguageOverrideMixin"));
    }

    @Test
    void mixinTargetsExactClassWithPseudoAndNoRemap() throws Exception {
        // @Mixin / @Pseudo 是 CLASS retention，运行期反射拿不到，只能查编译产物常量池与源码注解
        ClassConstants constants = readClassConstants("/" + MIXIN_CLASS.replace('.', '/') + ".class");
        assertTrue(constants.utf8.contains("Lorg/spongepowered/asm/mixin/Mixin;"),
                "编译产物缺少 @Mixin 注解（CLASS retention，需查字节码）");
        assertTrue(constants.utf8.contains("Lorg/spongepowered/asm/mixin/Pseudo;"),
                "目标 mod 不在编译依赖里，必须标 @Pseudo");
        assertTrue(constants.utf8.contains(TARGET_CLASS),
                "@Mixin.targets 必须精确等于 " + TARGET_CLASS);
        assertFalse(constants.classNames.contains(TARGET_CLASS.replace('.', '/')),
                "不得用类字面量引用目标类（@Mixin.value 必须为空）");

        String pkg = DisenchantingMenuScreenMixin.class.getPackageName();
        assertEquals("dimblend.craft.mixin.client", pkg, "mixin 必须位于 mixins.json 的 package 内");
        assertEquals(MIXIN_CLASS, DisenchantingMenuScreenMixin.class.getName());
        assertEquals(TARGET_RESOURCE, TARGET_CLASS.replace('.', '/') + ".class");

        // remap = false 是 @Mixin 的非默认值（默认 true，目标类不打混淆映射），在源码注解里钉死
        String source = readMixinSource();
        assertTrue(source.contains("@Pseudo"), "源码缺少 @Pseudo");
        assertTrue(Pattern.compile("@Mixin\\(\\s*targets\\s*=\\s*\"" + Pattern.quote(TARGET_CLASS)
                        + "\"\\s*,\\s*remap\\s*=\\s*false\\s*\\)")
                .matcher(source).find(),
                "@Mixin 必须显式写 targets = 精确目标类名, remap = false");
    }

    /** 单测不启用 mixin 转换，这里按源码路径读一眼（Gradle test 工作目录为模块目录）。 */
    private static String readMixinSource() throws Exception {
        Path relative = Path.of("src", "main", "java", "dimblend", "craft", "mixin", "client",
                "DisenchantingMenuScreenMixin.java");
        Path path = Files.isRegularFile(relative) ? relative : Path.of("dimblend-craft", relative.toString());
        assertTrue(Files.isRegularFile(path), "找不到 mixin 源码: " + path.toAbsolutePath());
        return Files.readString(path, StandardCharsets.UTF_8);
    }

    /** 极简 class 文件常量池解析：只收集 CONSTANT_Utf8 与 CONSTANT_Class 名字。 */
    private static ClassConstants readClassConstants(String resource) throws Exception {
        byte[] bytes;
        try (InputStream in = DisenchantingTableL10nMixinContractTest.class.getResourceAsStream(resource)) {
            assertNotNull(in, "缺少编译产物: " + resource);
            bytes = in.readAllBytes();
        }
        DataInputStream data = new DataInputStream(new ByteArrayInputStream(bytes));
        assertEquals(0xCAFEBABE, data.readInt(), "不是合法 class 文件: " + resource);
        data.readUnsignedShort();
        data.readUnsignedShort();
        int poolCount = data.readUnsignedShort();
        Map<Integer, String> utf8ByIndex = new HashMap<>();
        List<Integer> classIndexes = new ArrayList<>();
        for (int i = 1; i < poolCount; i++) {
            int tag = data.readUnsignedByte();
            switch (tag) {
                case 1 -> utf8ByIndex.put(i, data.readUTF());
                case 3, 4, 9, 10, 11, 12, 17, 18 -> skipFully(data, 4);
                case 5, 6 -> {
                    skipFully(data, 8);
                    i++;
                }
                case 7 -> classIndexes.add(data.readUnsignedShort());
                case 8, 16, 19, 20 -> skipFully(data, 2);
                case 15 -> skipFully(data, 3);
                default -> throw new AssertionError("未知常量池 tag " + tag + " @" + i);
            }
        }
        Set<String> classNames = new LinkedHashSet<>();
        for (int index : classIndexes) {
            String name = utf8ByIndex.get(index);
            assertNotNull(name, "CONSTANT_Class 指向不存在的 Utf8 项: " + index);
            classNames.add(name);
        }
        return new ClassConstants(new LinkedHashSet<>(utf8ByIndex.values()), classNames);
    }

    private static void skipFully(DataInputStream data, int count) throws Exception {
        int remaining = count;
        while (remaining > 0) {
            remaining -= data.skipBytes(remaining);
        }
    }

    private record ClassConstants(Set<String> utf8, Set<String> classNames) {
    }

    @Test
    void modifyArgPinsSingleLiteralCallSiteAndRequiresOne() throws Exception {
        Method handler = null;
        ModifyArg modifyArg = null;
        for (Method method : DisenchantingMenuScreenMixin.class.getDeclaredMethods()) {
            ModifyArg annotation = method.getAnnotation(ModifyArg.class);
            if (annotation != null) {
                assertNull(handler, "只应有一个 @ModifyArg 处理器");
                handler = method;
                modifyArg = annotation;
            }
        }
        assertNotNull(handler, "缺少 @ModifyArg 处理器");
        assertNotNull(modifyArg);

        assertEquals("dimblend$localizeInsufficientExperience", handler.getName());
        assertTrue(Modifier.isPrivate(handler.getModifiers()), "mixin handler 必须 private");
        assertFalse(Modifier.isStatic(handler.getModifiers()), "renderBg 是实例方法，handler 必须为实例方法");
        assertEquals(String.class, handler.getReturnType());
        assertEquals(1, handler.getParameterCount());
        assertEquals(String.class, handler.getParameterTypes()[0]);

        assertEquals(1, modifyArg.method().length);
        assertEquals(RENDER_BG_DESC, modifyArg.method()[0], "必须带完整描述符定位 renderBg，避免同名重载误中");
        assertEquals(0, modifyArg.index(), "只改 Component.literal 的第 0 个参数（String）");
        assertFalse(modifyArg.remap(), "remap 必须为 false");
        assertEquals(1, modifyArg.require(), "require=1：上游删掉该调用时首次加载即失败，不静默失效");
        assertEquals(1, modifyArg.allow(), "allow=1：renderBg 内仅此一处 Component.literal(String)");

        At at = modifyArg.at();
        assertEquals("INVOKE", at.value());
        assertEquals(COMPONENT_LITERAL_CALL, at.target());

        // 另一条辅助方法也必须是 private 实例方法（不允许非 private static 成员被 merge 进目标类）
        for (Method method : DisenchantingMenuScreenMixin.class.getDeclaredMethods()) {
            if (method.isSynthetic() || method.isBridge()) {
                continue;
            }
            assertTrue(Modifier.isPrivate(method.getModifiers()),
                    "mixin 成员必须 private: " + method.getName());
            assertFalse(Modifier.isStatic(method.getModifiers()),
                    "mixin 成员必须是实例方法: " + method.getName());
        }
        for (Field field : DisenchantingMenuScreenMixin.class.getDeclaredFields()) {
            assertTrue(Modifier.isPrivate(field.getModifiers()),
                    "mixin 字段必须 private: " + field.getName());
        }
    }

    private static Set<String> asSet(com.google.gson.JsonArray array) {
        Set<String> values = new LinkedHashSet<>();
        for (JsonElement element : array) {
            values.add(element.getAsString());
        }
        return values;
    }
}