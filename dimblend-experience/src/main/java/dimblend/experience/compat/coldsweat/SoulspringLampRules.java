package dimblend.experience.compat.coldsweat;

/**
 * 灵魂之泉灯的容量规则：<b>与 ColdSweat 原版一致，上限 64.0</b>。
 *
 * <p>本类只保留「读/写都夹到 64」所需的纯数学：{@code compat.coldsweat} 里的 256 容量
 * 实验（容量翻倍 + 三段火焰重排 + 提示条重算 + 3D 模型/物品属性覆盖）已于 2026-12-04
 * 整体回退——用户要的是原版手感，不再扩容量。</p>
 *
 * <p>强度下限 0.80 仍保留：它属于另一条并行规则（{@code SoulLampTempModifierMixin}），
 * 与本类无关，不要因为有"回退"两个字就一起删。</p>
 *
 * <p>全类零 Minecraft 依赖（不用 {@code Mth}，等价数学自己写），单测不需要 bootstrap。</p>
 */
public final class SoulspringLampRules {

    /** 容量上限，等于 ColdSweat 原版 {@code SoulspringLampData} 的默认 64。 */
    public static final double CAPACITY = 64.0D;

    /** 强度下限（原版默认 0.6 → 0.80，20% 泄漏，约 369°F 天花板）。 */
    public static final double MIN_STRENGTH = 0.80D;

    /** Cold Sweat 的出厂强度（item.toml 的默认值），只用于说明与单测对照。 */
    public static final double VANILLA_STRENGTH = 0.6D;

    /**
     * 燃料夹紧到 {@code [0, CAPACITY]}；NaN / ±Inf 一律归 0。
     *
     * <p>NaN 必须先判：{@code Math.min(64, Math.max(0, NaN))} 的结果还是 NaN，
     * 会让燃料条/发光强度一路 NaN 下去。</p>
     */
    public static double clampFuel(double fuel) {
        if (!Double.isFinite(fuel)) {
            return 0.0D;
        }
        return Math.min(CAPACITY, Math.max(0.0D, fuel));
    }

    /** 强度下限：配置值不低于 {@link #MIN_STRENGTH}。 */
    public static double effectiveStrength(double configured) {
        return Math.max(configured, MIN_STRENGTH);
    }

    private SoulspringLampRules() {
    }
}
