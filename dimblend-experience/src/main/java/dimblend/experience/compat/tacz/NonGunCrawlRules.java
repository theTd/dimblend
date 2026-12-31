package dimblend.experience.compat.tacz;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.function.Supplier;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * TaCZ 趴下姿态扩展至「不举枪也可使用同一按键趴下」的共享纯规则与反射桥（Batch 1231）。
 *
 * <p>严格不直接 import 任何 {@code com.tacz.*} 类，缺席 TaCZ 时零类加载风险。</p>
 */
public final class NonGunCrawlRules {

    /**
     * 决策页 Q2（Batch 1231）：原本配置为「禁止趴下」的重型枪械是否也放开趴下。
     * {@code false}（默认）= 保留重型枪械自身禁趴限制（空手与所有非枪物品均可自由趴下）；
     * {@code true} = 全部物品一律允许趴下。
     */
    public static volatile boolean ALLOW_HEAVY_GUN_CRAWL = false;

    private NonGunCrawlRules() {
    }

    /**
     * 决定本次按键/逻辑是否应由「非持枪趴下」路径接管：
     * <ul>
     *   <li>未持枪（空手/工具/方块/剑/食物等）：接管并允许趴下；</li>
     *   <li>手持枪械：若 {@link #ALLOW_HEAVY_GUN_CRAWL} 为 {@code true} 且枪械自身 {@code !isCanCrawl}，
     *       同样接管放行；否则交还 TaCZ 原生逻辑（尊重重枪禁趴与枪包索引）。</li>
     * </ul>
     */
    public static boolean shouldOverrideCrawlGate(boolean holdingGun, boolean gunCanCrawl) {
        if (!holdingGun) {
            return true;
        }
        return ALLOW_HEAVY_GUN_CRAWL && !gunCanCrawl;
    }

    /**
     * 判断当前姿态下是否必须强制退出趴下（与 TaCZ 原生判据对齐，并叠加水下眼位禁趴）。
     */
    public static boolean mustExitCrawl(
            boolean spectator, boolean passenger, boolean jumping, boolean swimming, boolean onGround,
            boolean eyesInFluid) {
        return spectator || passenger || jumping || swimming || !onGround || eyesInFluid;
    }

    /**
     * 是否允许响应新的进入/退出趴下请求：
     * <ul>
     *   <li>进入趴下（{@code targetCrawl == true}）：需不在冷却内、非旁观、非乘骑、站在地面且眼睛未入水；</li>
     *   <li>退出趴下（{@code targetCrawl == false}）：绝不受进入冷却拦截（修复 {@code HOLD_TO_CRAWL=true}
     *       按下后 10 tick 内松键导致粘连趴下的问题），只要非旁观/非乘骑一律立即放行。</li>
     * </ul>
     */
    public static boolean canAcceptCrawlRequest(
            boolean targetCrawl, int cooldownTicks, boolean spectator, boolean passenger, boolean onGround,
            boolean eyesInFluid) {
        if (spectator || passenger) {
            return false;
        }
        if (targetCrawl) {
            return cooldownTicks <= 0 && onGround && !eyesInFluid;
        }
        return true;
    }

    /** 运行时检查玩家主手是否应走非持枪/重枪覆盖趴下通道。 */
    public static boolean shouldHandlePlayer(Player player) {
        if (player == null) {
            return false;
        }
        ItemStack mainHand = player.getMainHandItem();
        boolean holdingGun = UnderwaterGunHands.isGunItem(mainHand);
        if (!holdingGun) {
            return true;
        }
        if (!ALLOW_HEAVY_GUN_CRAWL) {
            return false;
        }
        return !isGunCanCrawl(mainHand);
    }

    /** 读取 {@code IGun#isCanCrawl(ItemStack)}；非枪或反射不可用时返回 {@code true}。 */
    public static boolean isGunCanCrawl(ItemStack stack) {
        if (!UnderwaterGunHands.isGunItem(stack)) {
            return true;
        }
        Method m = GunCrawlApi.IS_CAN_CRAWL;
        if (m == null) {
            return true;
        }
        try {
            return Boolean.TRUE.equals(m.invoke(stack.getItem(), stack));
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return true;
        }
    }

    /** 从服务端 {@code LivingEntityCrawl} 读取并可选清零 {@code ShooterDataHolder#isCrawling}。 */
    public static boolean shouldHandleLivingCrawl(LivingEntity shooter, Object livingEntityCrawl) {
        if (!(shooter instanceof Player player)) {
            return false;
        }
        Object data = readCrawlDataHolder(livingEntityCrawl);
        ItemStack current = readCurrentGunStack(data);
        if (current == null) {
            current = player.getMainHandItem();
        }
        boolean holdingGun = UnderwaterGunHands.isGunItem(current);
        if (!holdingGun) {
            return true;
        }
        if (!ALLOW_HEAVY_GUN_CRAWL) {
            return false;
        }
        return !isGunCanCrawl(current);
    }

    public static void clearServerCrawlingFlag(Object livingEntityCrawl) {
        Object data = readCrawlDataHolder(livingEntityCrawl);
        if (data == null || LivingCrawlApi.DATA_IS_CRAWLING == null) {
            return;
        }
        try {
            LivingCrawlApi.DATA_IS_CRAWLING.setBoolean(data, false);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
        }
    }

    @Nullable
    private static Object readCrawlDataHolder(Object livingEntityCrawl) {
        if (livingEntityCrawl == null || LivingCrawlApi.CRAWL_DATA == null) {
            return null;
        }
        try {
            return LivingCrawlApi.CRAWL_DATA.get(livingEntityCrawl);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return null;
        }
    }

    @Nullable
    private static ItemStack readCurrentGunStack(@Nullable Object dataHolder) {
        if (dataHolder == null || LivingCrawlApi.DATA_CURRENT_GUN == null) {
            return null;
        }
        try {
            Object raw = LivingCrawlApi.DATA_CURRENT_GUN.get(dataHolder);
            if (raw instanceof Supplier<?> supplier) {
                Object val = supplier.get();
                if (val instanceof ItemStack stack) {
                    return stack;
                }
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
        }
        return null;
    }

    private static final class GunCrawlApi {
        static final Method IS_CAN_CRAWL = resolveIsCanCrawl();

        @Nullable
        private static Method resolveIsCanCrawl() {
            try {
                Class<?> igun = Class.forName("com.tacz.guns.api.item.IGun", false,
                        NonGunCrawlRules.class.getClassLoader());
                return igun.getMethod("isCanCrawl", ItemStack.class);
            } catch (ReflectiveOperationException | LinkageError ignored) {
                return null;
            }
        }
    }

    private static final class LivingCrawlApi {
        static final Field CRAWL_DATA = findField("com.tacz.guns.entity.shooter.LivingEntityCrawl", "data");
        static final Field DATA_IS_CRAWLING = findField("com.tacz.guns.entity.shooter.ShooterDataHolder", "isCrawling");
        static final Field DATA_CURRENT_GUN = findField("com.tacz.guns.entity.shooter.ShooterDataHolder", "currentGunItem");

        @Nullable
        private static Field findField(String className, String fieldName) {
            try {
                Class<?> c = Class.forName(className, false, NonGunCrawlRules.class.getClassLoader());
                Field f = c.getDeclaredField(fieldName);
                f.setAccessible(true);
                return f;
            } catch (ReflectiveOperationException | LinkageError ignored) {
                return null;
            }
        }
    }
}
