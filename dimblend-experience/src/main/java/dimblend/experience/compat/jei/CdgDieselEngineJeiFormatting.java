package dimblend.experience.compat.jei;

import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** 柴油引擎 JEI 页面的数值格式、燃料过滤与排序。不引用 JEI 与 CDG 类型，单测可直接加载。 */
final class CdgDieselEngineJeiFormatting {

    /** 三个页面共用的翻译键前缀。 */
    static final String LANG = "dimblend_experience.jei.cdg_diesel_engine";
    static final String STRESS_KEY = LANG + ".max_stress";
    static final String SPEED_KEY = LANG + ".max_speed";
    static final String BURN_RATE_KEY = LANG + ".burn_rate";
    static final String TURBO_KEY = LANG + ".turbocharger";
    static final String TURBO_MULTIPLIER_KEY = LANG + ".turbocharger_multiplier";
    static final String NO_TURBO_KEY = LANG + ".no_turbocharger";

    /** 燃烧速率的显示单位，换单位只改这一行。 */
    static final BurnRateUnit BURN_RATE_UNIT = BurnRateUnit.PER_SECOND;

    private static final int TICKS_PER_SECOND = 20;

    enum BurnRateUnit { PER_SECOND, PER_TICK, BOTH }

    private CdgDieselEngineJeiFormatting() {
    }

    static String stress(float su) {
        return number(su, "#,##0.#") + " SU";
    }

    static String speed(float rpm) {
        return number(rpm, "#,##0.#") + " RPM";
    }

    static String burnRate(float burnPerTick) {
        return burnRate(burnPerTick, BURN_RATE_UNIT);
    }

    static String burnRate(float burnPerTick, BurnRateUnit unit) {
        String perSecond = number(burnPerTick * TICKS_PER_SECOND, "#,##0.###") + " mB/s";
        String perTick = number(burnPerTick, "#,##0.####") + " mB/t";
        return switch (unit) {
            case PER_SECOND -> perSecond;
            case PER_TICK -> perTick;
            case BOTH -> perSecond + " (" + perTick + ")";
        };
    }

    static String multiplier(double value) {
        return number(value, "#,##0.##");
    }

    /** 去掉该引擎烧不动或没有对应流体的燃料，应力高的在前，同应力按 id 排。 */
    static List<DieselEngineFuelEntry> usableFuels(List<DieselEngineFuelEntry> fuels) {
        return fuels.stream()
                .filter(fuel -> fuel.speed() > 0 && fuel.strength() > 0 && !fuel.fluids().isEmpty())
                .sorted(Comparator.comparingDouble(DieselEngineFuelEntry::strength).reversed()
                        .thenComparing(DieselEngineFuelEntry::id))
                .toList();
    }

    private static String number(double value, String pattern) {
        var format = new DecimalFormat(pattern, DecimalFormatSymbols.getInstance(Locale.ROOT));
        format.setRoundingMode(RoundingMode.HALF_UP);
        return format.format(value);
    }
}
