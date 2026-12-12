package dimblend.experience.item.creative;

import net.minecraft.world.item.Item;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * 创造模式白色夜视仪的条件注册入口。
 *
 * <p>这是 {@link dimblend.experience.item.ExperienceItems} 里「注册表条目无条件存在」那条规矩
 * 的<b>有意例外</b>：物品本体 {@code implements ICurioItem}，缺 Curios 时类都加载不了；
 * 而它的全部功能又来自 hardcore_nvg 的 tick / 快捷键 / 滤镜，缺 hardcore_nvg 就只是一块死贴图。
 * 因此两个前置缺一就不注册，{@link #CREATIVE_WHITE_NVG} 保持 {@code null}，
 * 所有消费者（创造栏注入、客户端渲染注册、别名 Mixin、Create 护目镜判定）都必须自己判空。</p>
 *
 * <p><b>类加载纪律（P0，实机 {@code NoClassDefFoundError} 已复现）</b>：本类会被
 * {@code DimBlend} 构造无条件加载（调用 {@link #register} 的是模组构造期代码，早于任何
 * {@code ModList} 守卫能帮上忙的时刻），而 JVM 在<b>链接期</b>就要验证类里的<b>每一条</b>方法，
 * 包括编译器为本类生成的合成 lambda 方法。旧写法
 * {@code items.register("creative_white_nvg", () -> new CreativeWhiteNvgItem())} 把
 * {@code new CreativeWhiteNvgItem()} 编进了本类的合成方法 {@code lambda$register$0()Lnet/minecraft/world/item/Item;}：
 * 验证那条 {@code areturn} 要判「{@code CreativeWhiteNvgItem} 是不是 {@code Item}」，
 * 于是加载 {@code CreativeWhiteNvgItem} → 解析它的超接口 {@code ICurioItem} →
 * 缺 Curios 时 {@code NoClassDefFoundError}，<b>整段代码根本没机会走到第 34 行的
 * {@code ModList} 守卫</b>。原崩栈：
 * {@code NoClassDefFoundError: top/theillusivec4/curios/api/type/capability/ICurioItem at DimBlend.<init>}。</p>
 *
 * <p>所以本类有三条硬约束，改这个文件前先读完：</p>
 * <ol>
 *   <li><b>不得出现任何指向 {@code CreativeWhiteNvgItem} / {@code ICurioItem} / Curios /
 *       hardcore_nvg 类型的引用</b>——字段、方法签名、<b>lambda 体</b>、{@code instanceof}、
 *       {@code catch} 全都算。{@code "curios"} / {@code "hardcore_nvg"} 这两个<b>字符串</b>是允许的
 *       （{@code ModList#isLoaded} 的参数），类型引用不允许。</li>
 *   <li>物品构造一律经 {@link CreativeWhiteNvgFactory#create()}（方法引用
 *       {@code CreativeWhiteNvgFactory::create}）。方法引用只把
 *       {@code MethodHandle} 塞进 {@code invokedynamic} 的引导参数，<b>首次执行那条 indy 才解析</b>；
 *       而本类被验证时只需要 {@code Supplier} 这个类型，不需要工厂类本身。工厂类因此只在
 *       守卫内部被加载，Curios 缺席时永远不会触碰。</li>
 *   <li>{@code CreativeNvgRulesTest} 会扫描本类编译产物的常量池，禁字面量见
 *       {@code CreativeNvgRulesTest#creativeNvgItemsBytecodeCarriesNoOptionalModReference}。
 *       往这里塞 lambda 会立刻让那条测试变红——这是故意的。</li>
 * </ol>
 *
 * <p>调用点在 {@code DimBlend} 构造里、{@code ExperienceItems.ITEMS.register(modEventBus)}
 * 之前：{@link #register} 可重复调用，第二次直接返回，避免与外部显式调用重复注册。</p>
 */
public final class CreativeNvgItems {

    /** 创造模式白色夜视仪；缺 Curios 或 hardcore_nvg 时为 {@code null}。 */
    public static DeferredItem<Item> CREATIVE_WHITE_NVG;

    /**
     * 按前置在场性注册；重复调用安全。
     *
     * <p>注意 {@link CreativeWhiteNvgFactory#create()} 的<b>方法引用</b>必须写在这里面
     * （守卫内部），不能提到字段初始化或其它静态块里——那会让 {@code invokedynamic}
     * 在类初始化阶段就被链接。</p>
     *
     * @param items 本模组唯一的物品 {@link DeferredRegister}
     */
    public static void register(DeferredRegister.Items items) {
        if (CREATIVE_WHITE_NVG != null) {
            return;
        }
        if (!ModList.get().isLoaded("curios") || !ModList.get().isLoaded("hardcore_nvg")) {
            return;
        }
        CREATIVE_WHITE_NVG = items.register("creative_white_nvg", CreativeWhiteNvgFactory::create);
    }

    private CreativeNvgItems() {
    }
}
