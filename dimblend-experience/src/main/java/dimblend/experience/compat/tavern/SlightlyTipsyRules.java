package dimblend.experience.compat.tavern;

import java.util.Optional;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.item.Item;

/**
 * 「微醺」统一口径的纯常量与谓词：区域特调饮品 与 可入雪克杯的酒 一律归一到
 * 固定 {@code 微醺 lvl 0 / 600 tick}，并给出 Sable 晕船（速度严格 &gt; 4.0 m/s）的阈值判定。
 *
 * <p>本类刻意只依赖 vanilla 类型（{@link TagKey} / {@link Holder} / {@link BuiltInRegistries}），
 * 不 import 任何森罗酒馆的类，因此单测 JVM 可以直接加载并逐条钉边界值（4.0 恰好、
 * NaN、正负无穷、三维斜向），不必启动 Minecraft。</p>
 *
 * <p>判定口径的两条证据：</p>
 * <ul>
 *   <li><b>区域特调</b>：直接复用 {@link RegionalCocktailRules#isEligibleCocktail} 的
 *       {@code CocktailBlockItem} + {@code mystery_cocktail}/{@code molotov} 排除口径
 *       （{@code RegionalCocktailEvents} 原样复用，不另写一份）。</li>
 *   <li><b>雪克杯收料</b>：{@code ShakerBlock#useItemOn} 只做
 *       {@code stack.is(TagMod.COCKTAIL_INGREDIENT)} 这一道判定
 *       （{@code kaleidoscopetavern-1.2.0} 字节码偏移 126–134）；而
 *       {@code data/kaleidoscope_tavern/tags/item/cocktail_ingredient_white.json} 里确实列了
 *       {@code minecraft:potion}，所以必须再叠本模组自己的
 *       {@link ShakerPotionRules#isBlockedPotion} —— 那只药水在雪克杯里也是被
 *       {@code ShakerBlockEntityDurabilityMixin} 在 {@code addIngredient} HEAD 挡掉的。</li>
 * </ul>
 */
public final class SlightlyTipsyRules {
    /** {@code ModEffects.EFFECTS} 里以 {@code slightly_tipsy} 注册的微醺效果（lvl 0 = amplifier 0）。 */
    public static final ResourceLocation TIPSY_EFFECT_ID =
            ResourceLocation.fromNamespaceAndPath("kaleidoscope_tavern", "slightly_tipsy");

    /** 「固定 30 秒」= 600 tick（20 t/s），与泡制等级/瓶内怪物效果无关。 */
    public static final int TIPSY_DURATION_TICKS = 600;
    public static final int TIPSY_AMPLIFIER = 0;

    /** Sable 晕船的反胃 30 秒：vanilla {@code minecraft:nausea}。 */
    public static final int NAUSEA_DURATION_TICKS = 600;
    public static final int NAUSEA_AMPLIFIER = 0;

    /** 「速度大于 4 的 sable」：严格大于 4.0 m/s，4.0 整不算。 */
    public static final double SABLE_SPEED_THRESHOLD_METERS_PER_SECOND = 4.0D;

    /**
     * 雪克杯收料标签：与 {@link WineComponentDefaults#COCKTAIL_INGREDIENT} 必须同值
     * （同一个 {@code #kaleidoscope_tavern:cocktail_ingredient}，两处各自建 TagKey 只是为了避免
     * 两条规则类互相依赖；改一处必须同步另一处）。
     */
    public static final TagKey<Item> COCKTAIL_INGREDIENT = TagKey.create(Registries.ITEM,
            ResourceLocation.fromNamespaceAndPath("kaleidoscope_tavern", "cocktail_ingredient"));

    private static volatile Holder<MobEffect> tipsy;

    /**
     * 一份饮品是否该拿到固定微醺：区域特调饮品 <b>或</b> 雪克杯收料里非药水的那部分。
     *
     * <p>拆成三个 boolean 而不是直接吃 {@code ItemStack}，是为了让规则留在纯函数里单测；
     * 三个入参由 {@code SlightlyTipsyEvents} 从真实栈上算出来
     * （区域特调口径 / 标签命中 / {@link ShakerPotionRules#isBlockedPotion}）。</p>
     */
    public static boolean qualifies(boolean regionalSpecialDrink, boolean shakerIngredient,
            boolean blockedPotion) {
        return regionalSpecialDrink || (shakerIngredient && !blockedPotion);
    }

    /**
     * 载具刚体线速度模是否严格大于 4.0 m/s。
     *
     * <p>NaN / 正负无穷 / 负值全部不算（{@link Double#isFinite} 先挡非有限值，再比大小），
     * 与 {@code SableSpeedAdvancement#exceedsThreshold(double)} 同一套写法。</p>
     */
    public static boolean exceedsThreshold(double speedMetersPerSecond) {
        return Double.isFinite(speedMetersPerSecond)
                && speedMetersPerSecond > SABLE_SPEED_THRESHOLD_METERS_PER_SECOND;
    }

    /** 三分量速度模判定：斜向行驶按合成模长算（分量平方和溢出为非有限值时不算达标）。 */
    public static boolean exceedsThreshold(double vx, double vy, double vz) {
        return exceedsThreshold(Math.sqrt(vx * vx + vy * vy + vz * vz));
    }

    /**
     * {@code kaleidoscope_tavern:slightly_tipsy} 的注册句柄，首次调用后缓存（注册表内容不随数据包重载变化）。
     *
     * @return 森罗酒馆未安装（或该效果被移除）时为 {@code null}，调用方必须原样短路
     */
    public static Holder<MobEffect> tipsyEffect() {
        Holder<MobEffect> cached = tipsy;
        if (cached != null) {
            return cached;
        }
        Optional<Holder.Reference<MobEffect>> holder = BuiltInRegistries.MOB_EFFECT.getHolder(TIPSY_EFFECT_ID);
        if (holder.isEmpty()) {
            return null;
        }
        tipsy = holder.get();
        return holder.get();
    }

    private SlightlyTipsyRules() {
    }
}
