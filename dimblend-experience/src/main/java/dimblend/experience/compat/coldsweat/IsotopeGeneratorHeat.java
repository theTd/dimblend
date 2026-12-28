package dimblend.experience.compat.coldsweat;

import dimblend.experience.compat.coldsweat.ColdSweatHeatSources.HeatProfile;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.Property;

/**
 * 新方块 {@code dimblend_blocks:isotope_generator} / {@code isotope_generator_structural} 的
 * Cold Sweat 冷源数据（2026-12-28，Item 9）。
 *
 * <p>玩家拍板锁定默认 {@link IsotopeColdCapMode#HIGH_200F_LOG}（-200°F 反相岩浆级对数封顶）：
 * 每格 -25°F（→ -25/45 MC）、range 7.0、fade true、logarithmic true、minEffect -200°F（-200/45 MC）、
 * maxEffect +200°F（+200/45 MC）、minTemp -∞、maxTemp (400-32)/45。
 * 27 格冷量由 Cold Sweat 对该对数条目逐格叠加形成。</p>
 *
 * <p>门控：方块状态 {@code active} 为 false 时才供冷；属性按<b>名字</b>查，避免对
 * {@code dimblend-blocks} 产生任何硬类依赖（缺席时本类仍能安全初始化）。</p>
 */
public final class IsotopeGeneratorHeat {

    /** 冷量档位（玩家拍板锁定 HIGH_200F_LOG）。 */
    public enum IsotopeColdCapMode {
        /** 与灵魂营火 1:1 的原生 -25°F / ±50°F 线性冷源。 */
        NATIVE_50F,
        /** 默认（锁定）：-25°F，effect ±200°F、maxTemp (400-32)/45、logarithmic（反相岩浆级对数曲线）。 */
        HIGH_200F_LOG,
        /** -25°F × 27 且 effect 上下限 ×27（不封顶的 27 倍叠加变体，线性）。 */
        UNCAPPED_27X
    }

    public static volatile IsotopeColdCapMode mode = IsotopeColdCapMode.HIGH_200F_LOG;

    public static final String ISOTOPE_GENERATOR_ID = "dimblend_blocks:isotope_generator";
    public static final String ISOTOPE_GENERATOR_STRUCTURAL_ID = "dimblend_blocks:isotope_generator_structural";

    /** 灵魂营火 1:1 原生冷源（默认档位，逐项数值见类注释）。 */
    public static final HeatProfile NATIVE_50F = new HeatProfile(
            ColdSweatHeatSources.fahrenheitToMc(-25.0, false),
            7.0,
            -ColdSweatHeatSources.fahrenheitToMc(50.0, false),
            ColdSweatHeatSources.fahrenheitToMc(50.0, false),
            Double.NEGATIVE_INFINITY,
            ColdSweatHeatSources.fahrenheitToMc(400.0, true),
            true,
            false);

    /** ±200°F、maxTemp (400-32)/45、logarithmic 的强冷变体（玩家锁定默认）。 */
    public static final HeatProfile HIGH_200F_LOG = new HeatProfile(
            ColdSweatHeatSources.fahrenheitToMc(-25.0, false),
            7.0,
            -ColdSweatHeatSources.fahrenheitToMc(200.0, false),
            ColdSweatHeatSources.fahrenheitToMc(200.0, false),
            Double.NEGATIVE_INFINITY,
            ColdSweatHeatSources.fahrenheitToMc(400.0, true),
            true,
            true);

    /** 27 倍叠加变体：每格温度与 effect 上下限都按 27× 放大，线性。 */
    public static final HeatProfile UNCAPPED_27X = new HeatProfile(
            ColdSweatHeatSources.fahrenheitToMc(-25.0, false) * 27.0,
            7.0,
            -ColdSweatHeatSources.fahrenheitToMc(50.0, false) * 27.0,
            ColdSweatHeatSources.fahrenheitToMc(50.0, false) * 27.0,
            Double.NEGATIVE_INFINITY,
            ColdSweatHeatSources.fahrenheitToMc(400.0, true),
            true,
            false);

    public static HeatProfile profile() {
        return profileFor(mode);
    }

    public static HeatProfile profileFor(IsotopeColdCapMode selected) {
        return switch (selected) {
            case NATIVE_50F -> NATIVE_50F;
            case HIGH_200F_LOG -> HIGH_200F_LOG;
            case UNCAPPED_27X -> UNCAPPED_27X;
        };
    }

    /**
     * 方块非工作态（{@code active == false}）才供冷。找不到 {@code active} 属性视为不供冷
     * （避免对不认识的方块误发冷量）。
     */
    public static boolean isCooling(BlockState state) {
        if (state == null) {
            return false;
        }
        Property<?> property = state.getBlock().getStateDefinition().getProperty("active");
        return property instanceof BooleanProperty active && !state.getValue(active);
    }

    private IsotopeGeneratorHeat() {
    }
}