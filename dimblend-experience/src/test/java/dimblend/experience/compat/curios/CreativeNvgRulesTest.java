package dimblend.experience.compat.curios;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import dimblend.experience.item.creative.CreativeNvgItems;

/**
 * 创造模式白色夜视仪的纯逻辑、类加载隔离与静态资源契约。
 *
 * <p>跑在无 Minecraft bootstrap、<b>也没有 curios / hardcore_nvg</b> 的 JVM 里：{@link CreativeNvgIds}
 * 只比注册名（不碰注册表，不引 hardcore_nvg），{@link CreativeNvgBattery#needsRefresh} 只做浮点比较；
 * 三方引用全部收在 {@code CreativeNvgBattery} 的私有内部类里，故这两个类可以安全加载。</p>
 *
 * <p>本类守四组东西：</p>
 * <ol>
 *   <li><b>P0 类加载隔离</b>：{@link CreativeNvgItems} 必须能在缺 Curios 的 JVM 里加载，
 *       且它的字节码里不许出现任何 Curios / hardcore_nvg 类型（旧写法把
 *       {@code new CreativeWhiteNvgItem()} 编成合成 lambda、链接期验证即
 *       {@code NoClassDefFoundError: ICurioItem}，实机崩在 {@code DimBlend.<init>}）。</li>
 *   <li><b>P1 标签条目可选</b>：{@code curios:head} 的那一条必须是 {@code required:false} 的对象形式，
 *       否则缺 hardcore_nvg 时物品不注册，1.21.1 的 {@code TagLoader} 会把整条合并后的
 *       {@code curios:head} 标签丢掉。</li>
 *   <li><b>P2 混入门控</b>：{@code NvgEquippedTickCreativePrecedenceMixin} 的目标类名与
 *       {@code execute} 的 JVM 描述符必须逐字固定（它注入的是第三方字节码，写错就是静默不生效）。</li>
 *   <li><b>资源</b>：物品模型必须<b>引用</b> hardcore_nvg 的模型/贴图（对方 All Rights Reserved，
 *       一个字节都不许复制）、三个语言文件都得有物品名。</li>
 * </ol>
 */
class CreativeNvgRulesTest {

    private static final String ITEM_ID = "dimblend_experience:creative_white_nvg";
    private static final String LANG_KEY = "item.dimblend_experience.creative_white_nvg";

    /** 条件注册入口的编译产物；按 classpath 资源读，避免把可选模组类型拖进测试 JVM。 */
    private static final String ENTRY_POINT_CLASS =
            "dimblend/experience/item/creative/CreativeNvgItems.class";

    /** P2 的混入类；<b>只读字节码、绝不加载</b>（它引用 Curios API，测试 classpath 没有）。 */
    private static final String TICK_MIXIN_CLASS =
            "dimblend/experience/mixin/compat/curios/NvgEquippedTickCreativePrecedenceMixin.class";

    /** {@code javap -p} 复核过的 hardcore_nvg 1.1.2 签名：{@code public static void execute(...)}。 */
    private static final String EXECUTE_DESCRIPTOR =
            "execute(Lnet/minecraft/world/level/LevelAccessor;Lnet/minecraft/world/entity/Entity;"
                    + "Lnet/minecraft/world/item/ItemStack;)V";

    // ---- CreativeNvgIds ----

    @Test
    void idConstantsMatchTheTwoModsRegistryNames() {
        assertEquals("hardcore_nvg:white_nvg", CreativeNvgIds.WHITE_NVG_ID.toString());
        assertEquals(ITEM_ID, CreativeNvgIds.CREATIVE_WHITE_NVG_ID.toString());
    }

    @Test
    void idPredicatesOnlyAcceptTheirOwnRegistryName() {
        assertTrue(CreativeNvgIds.isWhiteNvgId(CreativeNvgIds.WHITE_NVG_ID));
        assertTrue(CreativeNvgIds.isCreativeWhiteNvgId(CreativeNvgIds.CREATIVE_WHITE_NVG_ID));

        // 交叉与同命名空间的其它颜色都必须为假：别名只认白色那一件。
        assertFalse(CreativeNvgIds.isWhiteNvgId(CreativeNvgIds.CREATIVE_WHITE_NVG_ID));
        assertFalse(CreativeNvgIds.isCreativeWhiteNvgId(CreativeNvgIds.WHITE_NVG_ID));
        assertFalse(CreativeNvgIds.isWhiteNvgId(
                net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("hardcore_nvg", "blue_nvg")));
        assertFalse(CreativeNvgIds.isCreativeWhiteNvgId(
                net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("dimblend_experience", "mechanics_multimeter")));
        assertFalse(CreativeNvgIds.isWhiteNvg(null));
    }

    // ---- P0：类加载隔离 ----

    /**
     * 本 JVM 的测试 classpath 没有 curios（{@code compileOnly} 不进 testRuntime），
     * 所以这条用例本身就是实机崩栈 {@code NoClassDefFoundError: ICurioItem @ DimBlend.<init>}
     * 的等价复现：只要 {@link CreativeNvgItems} 的链接期验证需要解析 Curios 类型，这里就先炸。
     */
    @Test
    void creativeNvgItemsLoadsWithoutCuriosAndStartsUnregistered() {
        assertNull(CreativeNvgItems.CREATIVE_WHITE_NVG,
                "无前置时必须是 null；所有消费者都按这个 null 判空");

        assertOptionalFree(CreativeNvgItems.class);
        for (Field field : CreativeNvgItems.class.getDeclaredFields()) {
            assertNoOptionalType("字段 " + field.getName(), field.getType());
        }
        for (Method method : CreativeNvgItems.class.getDeclaredMethods()) {
            assertNoOptionalType("方法 " + method.getName() + " 的返回值", method.getReturnType());
            for (Class<?> parameter : method.getParameterTypes()) {
                assertNoOptionalType("方法 " + method.getName() + " 的形参", parameter);
            }
        }
    }

    /**
     * 字节码级硬保证：入口类的常量池里不许出现可选模组的类型名。
     *
     * <p>这一条抓的正是旧写法——{@code () -> new CreativeWhiteNvgItem()} 的 lambda 体被编进
     * {@code CreativeNvgItems} 自己的合成方法，{@code ModList} 守卫还没来得及执行，
     * 类验证阶段就先解析了 {@code CreativeWhiteNvgItem} 的超接口。改回 lambda、或把
     * {@code instanceof} / 强转写进这个类，都会在这里变红。</p>
     */
    @Test
    void creativeNvgItemsBytecodeCarriesNoOptionalModReference() throws IOException {
        byte[] bytecode = classResource(ENTRY_POINT_CLASS);
        for (String forbidden : List.of(
                "top/theillusivec4",          // Curios 全包
                "net/mcreator",               // hardcore_nvg（MCreator 包名）
                "ICurioItem",
                "CreativeWhiteNvgItem")) {
            assertFalse(containsAscii(bytecode, forbidden),
                    "CreativeNvgItems 的字节码里出现了 " + forbidden
                            + "：无条件加载的类不许有任何 Curios/hardcore_nvg 类型引用（P0）");
        }
        assertTrue(containsAscii(bytecode, "CreativeWhiteNvgFactory"),
                "物品构造必须经 CreativeWhiteNvgFactory 的方法引用，才能把 type 引用关进惰性类");
        // 字符串量的 isLoaded 参数是允许的（只有类型引用会触发类加载）。
        assertTrue(containsAscii(bytecode, "hardcore_nvg"), "ModList 守卫仍需按 modid 判定");
    }

    // ---- CreativeNvgBattery ----

    @Test
    void freshAttachmentValuesNeedARefresh() {
        // PlayerVariables 的构造默认值是 0 / 0 / 0，而 Percent<=0 会让 NvgBatteryFadeLayer 整屏全黑。
        assertTrue(CreativeNvgBattery.needsRefresh(0.0, 0.0, 0.0));
    }

    @Test
    void partiallyDrainedValuesNeedARefresh() {
        assertTrue(CreativeNvgBattery.needsRefresh(35999.0, 0.9999722222222222, 99.99722222222222));
        assertTrue(CreativeNvgBattery.needsRefresh(36000.0, 1.0, 99.0));
        assertTrue(CreativeNvgBattery.needsRefresh(0.0, 1.0, 100.0));
    }

    @Test
    void fullValuesAreLeftAloneSoNoPacketIsSentEveryTick() {
        assertFalse(CreativeNvgBattery.needsRefresh(
                CreativeNvgBattery.FULL_DAMAGE,
                CreativeNvgBattery.FULL_FRACTION,
                CreativeNvgBattery.FULL_PERCENT));
        assertEquals(36000.0, CreativeNvgBattery.FULL_DAMAGE);
        assertEquals(1.0, CreativeNvgBattery.FULL_FRACTION);
        assertEquals(100.0, CreativeNvgBattery.FULL_PERCENT);
    }

    // ---- P2：混入接线 ----

    /**
     * 注入第三方字节码时，目标类名和描述符写错不会编译失败、也不会在启动时报错——
     * {@code require = 1} 只对<b>已应用</b>的 mixin 生效，而没登记进 mixins.json 的类根本不会被应用。
     * 所以把这两串字面量钉在这里，至少保证改签名时会有人看见。
     */
    @Test
    void hardcoreNvgTickMixinPinsTheExactTargetAndDescriptor() throws IOException {
        byte[] bytecode = classResource(TICK_MIXIN_CLASS);
        assertTrue(containsAscii(bytecode, "net.mcreator.hardcorenvg.procedures.NvgEquippedTickProcedure"),
                "@Mixin targets 必须是 hardcore_nvg 1.1.2 的 NvgEquippedTickProcedure（注解里是点分二进制名）");
        assertTrue(containsAscii(bytecode, EXECUTE_DESCRIPTOR),
                "@Inject method 必须带完整 JVM 描述符（javap -p -c 复核过的三参 void execute）");
        assertTrue(containsAscii(bytecode, "dimblend$skipForeignBatteryTickWhenCreativeEquipped"),
                "回调方法名固定，便于 debug.log 里定位");
    }

    // ---- 资源契约 ----

    @Test
    void itemModelReferencesHardcoreNvgAssetsWithoutCopyingThem() throws IOException {
        JsonObject model = json("assets/dimblend_experience/models/item/creative_white_nvg.json");
        assertEquals("hardcore_nvg:custom/whitenvginv", model.get("parent").getAsString());
        JsonObject textures = model.getAsJsonObject("textures");
        assertEquals("hardcore_nvg:block/white_texture", textures.get("0").getAsString());
        assertEquals("hardcore_nvg:item/white_texture", textures.get("particle").getAsString());
        assertFalse(model.has("overrides"), "创造版无耐久，永远不会切 *_nvgoff 报废模型");
    }

    /**
     * {@code curios:head} 的那一条必须可选。
     *
     * <p>原版 1.21.1 口径（{@code net/minecraft/tags/TagEntry.java:17-19}、
     * {@code TagLoader.java:69-79, 102-105}）：字符串形式默认 {@code required=true}；
     * {@code TagLoader#build} 把 {@code build()} 返回 false 的条目记进 missing 列表，
     * 列表非空就整条标签 {@code Either.left}，最终只打印
     * “Couldn't load tag … as it is missing following references” 并<b>丢弃整个合并后的标签</b>。
     * 于是「装了 curios 却没装 hardcore_nvg」的玩家会连 curios 自带的 head 槽一起失去。</p>
     */
    @Test
    void curiosHeadTagEntryIsOptionalSoAMissingItemCannotDropTheWholeTag() throws IOException {
        JsonObject tag = json("data/curios/tags/item/head.json");
        assertFalse(tag.get("replace").getAsBoolean(), "must merge with hardcore_nvg's own head tag");

        JsonArray values = tag.getAsJsonArray("values");
        assertEquals(1, values.size(), "只加我们这一条");
        JsonElement entry = values.get(0);
        assertTrue(entry.isJsonObject(),
                "必须是 {id, required} 对象形式；裸字符串等于 required=true，会拖垮整条 curios:head");
        JsonObject object = entry.getAsJsonObject();
        assertEquals(ITEM_ID, object.get("id").getAsString());
        assertTrue(object.has("required"), "required 必须显式写出来，靠默认值就等于 true");
        assertFalse(object.get("required").getAsBoolean(), "缺前置时物品不注册，这一条必须是可选条目");
    }

    @Test
    void allThreeLanguagesNameTheItem() throws IOException {
        assertEquals("创造模式白色夜视仪", langValue("zh_cn.json"));
        assertEquals("創造模式白色夜視儀", langValue("zh_tw.json"));
        assertEquals("Creative White Night Vision Goggles", langValue("en_us.json"));
    }

    // ---- 读取辅助（与 MultimeterDataTest 同一套：模块目录 / 仓库根都能跑） ----

    private static String langValue(String file) throws IOException {
        JsonObject lang = JsonParser.parseString(Files.readString(
                resource("assets/dimblend_experience/lang/" + file), StandardCharsets.UTF_8)).getAsJsonObject();
        assertTrue(lang.has(LANG_KEY), file + " 缺少 " + LANG_KEY);
        return lang.get(LANG_KEY).getAsString();
    }

    private static JsonObject json(String relative) throws IOException {
        Path path = resource(relative);
        return JsonParser.parseString(Files.readString(path, StandardCharsets.UTF_8)).getAsJsonObject();
    }

    private static Path resource(String relative) {
        Path module = Path.of("").toAbsolutePath();
        Path direct = module.resolve("src/main/resources").resolve(relative);
        if (Files.exists(direct)) {
            return direct;
        }
        Path nested = module.resolve("dimblend-experience/src/main/resources").resolve(relative);
        assertTrue(Files.exists(nested), "missing resource " + relative + " (looked in " + direct + ")");
        return nested;
    }

    /** 按 classpath 资源读编译产物：不加载类，因此不会因可选模组缺席而炸。 */
    private static byte[] classResource(String resource) throws IOException {
        try (InputStream stream = CreativeNvgRulesTest.class.getClassLoader().getResourceAsStream(resource)) {
            assertNotNull(stream, "缺少编译产物 " + resource + "（先编译 main 源集）");
            return stream.readAllBytes();
        }
    }

    /** 类常量池里找 ASCII 子串；类文件只存常量的名字，源码注释不会进来，所以不会误命中。 */
    private static boolean containsAscii(byte[] haystack, String needle) {
        byte[] pattern = needle.getBytes(StandardCharsets.US_ASCII);
        outer:
        for (int i = 0; i + pattern.length <= haystack.length; i++) {
            for (int j = 0; j < pattern.length; j++) {
                if (haystack[i + j] != pattern[j]) {
                    continue outer;
                }
            }
            return true;
        }
        return false;
    }

    private static void assertOptionalFree(Class<?> type) {
        assertNoOptionalType("被测试的类", type);
    }

    private static void assertNoOptionalType(String what, Class<?> type) {
        String name = type.getName();
        assertFalse(name.startsWith("top.theillusivec4"),
                what + " 暴露了 Curios 类型 " + name + "（会让无条件加载的类链接期崩）");
        assertFalse(name.startsWith("net.mcreator"),
                what + " 暴露了 hardcore_nvg 类型 " + name);
        assertFalse(name.contains("CreativeWhiteNvgItem"),
                what + " 暴露了物品本体类型（它 implements ICurioItem，必须在守卫之后才允许加载）");
    }
}
