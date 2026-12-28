package dimblend.experience.compat.jei;

import dimblend.experience.compat.propulsion.FuelCellRules;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** 燃料电池 JEI 页的纯格式化/排序规则（2026-12-28，Item 7）。 */
public final class FuelCellJeiFormatting {

    public static final String TITLE_KEY = "dimblend_experience.jei.fuel_cell.title";
    public static final String FE_PER_SECOND_KEY = "dimblend_experience.jei.fuel_cell.fe_per_second";
    public static final String FE_PER_MB_KEY = "dimblend_experience.jei.fuel_cell.fe_per_mb";
    public static final String CONSUMPTION_KEY = "dimblend_experience.jei.fuel_cell.consumption";
    public static final String HINT_KEY = "dimblend_experience.jei.fuel_cell.hint";

    private static final DecimalFormat FORMAT =
            new DecimalFormat("#,##0.#", DecimalFormatSymbols.getInstance(Locale.ROOT));

    /** FE/mB = FE/s ÷ 10 mB/s。 */
    public static double fePerMb(double fePerSec) {
        return fePerSec / FuelCellRules.CONSUMPTION_MB_PER_SECOND;
    }

    public static String fe(double value) {
        return FORMAT.format(value);
    }

    public static String consumption() {
        return FORMAT.format(FuelCellRules.CONSUMPTION_MB_PER_SECOND);
    }

    /** 过滤非法/零产出条目，按 FE/s 降序、同速按 id 字典序稳定排序。 */
    public static List<FuelCellFuelEntry> usableFuels(List<FuelCellFuelEntry> entries) {
        return entries.stream()
                .filter(entry -> entry != null && entry.fePerSec() > 0.0D && Double.isFinite(entry.fePerSec()))
                .filter(entry -> entry.fluids() != null && !entry.fluids().isEmpty())
                .sorted(Comparator.comparingDouble(FuelCellFuelEntry::fePerSec).reversed()
                        .thenComparing(entry -> entry.id().toString()))
                .toList();
    }

    private FuelCellJeiFormatting() {
    }
}