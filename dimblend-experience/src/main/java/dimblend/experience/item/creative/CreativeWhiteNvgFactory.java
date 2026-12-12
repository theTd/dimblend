package dimblend.experience.item.creative;

import net.minecraft.world.item.Item;

/**
 * 创造模式白色夜视仪的<b>唯一</b>构造入口，存在的唯一理由是「把 Curios 类型引用关进一个只在前置
 * 在场时才会被加载的类」（P0：{@code CreativeNvgItems} 无条件加载，见那边的类注释）。
 *
 * <p><b>为什么签名返回 {@link Item} 而不是 {@code CreativeWhiteNvgItem}</b>：
 * {@link CreativeNvgItems#register} 里写的是方法引用 {@code CreativeWhiteNvgFactory::create}，
 * 它的描述符只提到 {@code ()Lnet/minecraft/world/item/Item;}。{@code CreativeNvgItems} 被验证时
 * 因此既不需要解析本类、也不需要解析 {@code CreativeWhiteNvgItem}；真正解析发生在
 * {@code invokedynamic} 首次执行，而那条指令老老实实待在「curios 与 hardcore_nvg 都在场」的
 * 守卫后面。写成 {@code CreativeWhiteNvgItem create()} 就会把 Curios 类型塞进公开签名，
 * 下一个消费者只要引用本方法就会被拖着一起加载。</p>
 *
 * <p><b>本类含 Curios 常量池引用，任何路径都不得在 curios 缺席时触碰它</b>：
 * 链接期验证 {@code create()} 的 {@code areturn} 要判「{@code CreativeWhiteNvgItem} 是不是
 * {@code Item}」，于是必然加载 {@code CreativeWhiteNvgItem}，其超接口 {@code ICurioItem} 缺类
 * 就是 {@code NoClassDefFoundError}。所以不要在这里加静态常量、不要在别处
 * {@code Class.forName} / 反射 {@code getDeclaredMethods} / 打日志 {@code toString} 本类，
 * 也不要从测试里加载它（测试 classpath 没有 curios，那是设计而不是缺陷）。</p>
 */
public final class CreativeWhiteNvgFactory {

    /** 造一件创造模式白色夜视仪；只在 Curios + hardcore_nvg 都在场时被调用。 */
    public static Item create() {
        return new CreativeWhiteNvgItem();
    }

    private CreativeWhiteNvgFactory() {
    }
}
