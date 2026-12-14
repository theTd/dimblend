package dimblend.experience.compat.createsabers;

import java.lang.reflect.Method;

import dimblend.experience.DimBlend;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

/**
 * 「这把物品是不是<b>点亮</b>的 Create Sabers 光剑」的<b>纯反射</b>查询。
 *
 * <p>不 {@code compileOnly} 依赖 {@code create_sabers}：本类只用字符串引用
 * {@code leroidesafk.createsabers.item.SaberBlocking#isLitSaber(ItemStack)}，
 * 所以 {@code create_sabers} 缺席时本模块照常编译、照常启动，查询恒为 {@code false}。
 * 那个方法的原始实现（{@code create_sabers-1.21.1+2.0.1}，反编译核对）是：</p>
 *
 * <pre>{@code
 * public static boolean isLitSaber(ItemStack stack) {
 *     if (!(stack.getItem() instanceof AnimatedSaberItem)
 *             && !(stack.getItem() instanceof AnimatedDoubleSaberItem)) return false;
 *     SaberActivation activation = stack.getOrDefault(
 *             CreateSabersModDataComponents.SABER_ACTIVATION.get(), SaberActivation.DEFAULT);
 *     return activation.on();
 * }
 * }</pre>
 *
 * <p>解析失败只记一次 DEBUG，不抛、不刷屏：{@code Method} 缓存在静态持有器里，
 * 单次失败即永久降级为 {@code false}（例如 mod 版本把类改名/挪包）。</p>
 */
public final class SaberItemLookup {

    /** {@code SaberBlocking} 的全限定类名（字符串引用，避免编译期依赖）。 */
    private static final String SABER_BLOCKING_CLASS = "leroidesafk.createsabers.item.SaberBlocking";
    /** 目标方法名。 */
    private static final String IS_LIT_SABER = "isLitSaber";

    /** {@code null} = 尚未解析；{@link #RESOLUTION_FAILED} = 已确认不可用，不再重试。 */
    private static volatile Method isLitSaber;
    private static volatile boolean resolutionFailed;

    /**
     * 该栈是否点亮的光剑。{@code null} / 空栈 / {@code create_sabers} 缺席一律 {@code false}。
     */
    public static boolean isLitSaber(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        Method method = lookup();
        if (method == null) {
            return false;
        }
        try {
            Object result = method.invoke(null, stack);
            return result instanceof Boolean lit && lit;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failed) {
            // 目标签名在运行期变了（版本漂移）：降级为 false，避免每 tick 抛异常刷屏。
            resolutionFailed = true;
            isLitSaber = null;
            DimBlend.LOGGER.debug("[saber] {}.{} refused to run, disabling saber hum lookups",
                    SABER_BLOCKING_CLASS, IS_LIT_SABER, failed);
            return false;
        }
    }

    /**
     * 主手 + 副手里点亮的光剑数量（{@code 0} / {@code 1} / {@code 2}）。
     *
     * <p>{@code create_sabers} 的格挡判定 {@code SaberBlocking#hasLitSaberEquipped}
     * 也是同样的「主手或副手」，所以嗡鸣的「双持」口径与格挡口径一致。</p>
     */
    public static int countLitSaberHands(LivingEntity entity) {
        if (entity == null) {
            return 0;
        }
        int hands = 0;
        if (isLitSaber(entity.getMainHandItem())) {
            hands++;
        }
        if (isLitSaber(entity.getOffhandItem())) {
            hands++;
        }
        return hands;
    }

    private static Method lookup() {
        Method cached = isLitSaber;
        if (cached != null) {
            return cached;
        }
        if (resolutionFailed) {
            return null;
        }
        synchronized (SaberItemLookup.class) {
            if (isLitSaber != null) {
                return isLitSaber;
            }
            if (resolutionFailed) {
                return null;
            }
            try {
                Class<?> target = Class.forName(SABER_BLOCKING_CLASS, true, SaberItemLookup.class.getClassLoader());
                Method resolved = target.getMethod(IS_LIT_SABER, ItemStack.class);
                if (!java.lang.reflect.Modifier.isStatic(resolved.getModifiers())
                        || resolved.getReturnType() != boolean.class) {
                    throw new NoSuchMethodException(IS_LIT_SABER + " is not a static boolean(ItemStack)");
                }
                resolved.setAccessible(true);
                isLitSaber = resolved;
                return resolved;
            } catch (ClassNotFoundException | NoSuchMethodException | RuntimeException | LinkageError missing) {
                resolutionFailed = true;
                DimBlend.LOGGER.debug("[saber] {}#{} unavailable, saber hum stays off ({})",
                        SABER_BLOCKING_CLASS, IS_LIT_SABER, missing.toString());
                return null;
            }
        }
    }

    /** 测试用：清掉缓存，让下一次查询重新解析（生产代码不会调用）。 */
    static void invalidateForTests() {
        synchronized (SaberItemLookup.class) {
            isLitSaber = null;
            resolutionFailed = false;
        }
    }

    private SaberItemLookup() {
    }
}
