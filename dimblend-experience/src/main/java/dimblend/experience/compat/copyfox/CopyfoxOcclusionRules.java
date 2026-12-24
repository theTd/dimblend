package dimblend.experience.compat.copyfox;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * CopyFox 方块「不遮面」判定（需求 6：修复 CopyFox 全部 11 个方块摆放后导致相邻方块面被剔除 / 透视）。
 *
 * <p><b>根因</b>：CopyFox 的 11 个方块注册时漏了 {@code BlockBehaviour.Properties#noOcclusion()}，
 * 于是 {@code BlockBehaviour.BlockStateBase#canOcclude} 字段恒为 {@code true}、{@code canOcclude()}
 * 恒返回 {@code true}。整合包的 Sodium 在 {@code BlockOcclusionCache#shouldDrawSide} 里先读
 * {@code otherState.canOcclude()}，再比对 {@code getFaceOcclusionShape}；CopyFox 外接矩形薄片的
 * 贴边面是满 16×16，于是相邻完整方块朝向 CopyFox 的那一面被误剔除，看起来就是「透视」。
 * Copycats 自家方块全部注册了 {@code .noOcclusion()}（{@code canOcclude == false}），Sodium 直接
 * 走 {@code if (!otherState.canOcclude()) return true;} 放行，绝不剔除邻居面。</p>
 *
 * <p><b>方案</b>：不改 CopyFox 的注册（无法从外部追加 {@code .noOcclusion()}），而是在所有
 * {@link BlockState} 创建时由 {@code CopyfoxOcclusionMixin} 按本类判定把 CopyFox 方块的
 * {@code canOcclude} 置为 {@code false}——效果与注册时写了 {@code .noOcclusion()} 完全一致，
 * 随后的 {@code BlockStateBase#initCache()}、{@code solidRender} / {@code lightBlock} /
 * {@code propagatesSkylightDown} 以及 Sodium 的面剔除一次性全修好。</p>
 *
 * <p>判定只按运行时类名包前缀 {@code com.verr1.copyfoxies.}，零编译依赖（copyfoxies jar
 * 不在编译类路径上），且在方块刚实例化、尚未进注册表时即可用。结果按方块类缓存，
 * 每个 class 只查一次字符串。</p>
 */
public final class CopyfoxOcclusionRules {

    /** CopyFox 方块类所在的根包（modId = {@code copyfoxies}）。 */
    public static final String COPYFOX_PACKAGE_PREFIX = "com.verr1.copyfoxies.";

    private static final ConcurrentMap<Class<?>, Boolean> BLOCK_CLASS_CACHE = new ConcurrentHashMap<>();

    private CopyfoxOcclusionRules() {
    }

    /** 按运行时类名判断是否为 CopyFox 方块类；{@code null} / 空串 / 其它包一律 false。 */
    public static boolean isCopyfoxBlockClass(String className) {
        return className != null && className.startsWith(COPYFOX_PACKAGE_PREFIX);
    }

    /** 按方块运行时类判断是否为 CopyFox 方块（按类缓存，{@code <init>} 阶段即可调用）。 */
    public static boolean isCopyfoxBlock(Block block) {
        if (block == null) {
            return false;
        }
        Class<?> blockClass = block.getClass();
        Boolean cached = BLOCK_CLASS_CACHE.get(blockClass);
        if (cached != null) {
            return cached;
        }
        boolean result = isCopyfoxBlockClass(blockClass.getName());
        BLOCK_CLASS_CACHE.put(blockClass, result);
        return result;
    }
}