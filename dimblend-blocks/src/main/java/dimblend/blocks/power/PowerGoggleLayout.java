package dimblend.blocks.power;

import java.util.Locale;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;

/**
 * 光伏发电板 / 同位素发电机的 Create 护目镜弹窗排版（纯函数，不引用 Create 类型）。
 *
 * <p>排版口径与模块内 {@code TrainTubeGoggleLayout} 一致：首行 4 空格基线 + 灰字标题，
 * 数据行再缩进 2 空格 + 灰字（4 空格是给 Create {@code GoggleOverlayRenderer} 画在左上角的
 * 16×16 图标让位）。数值格式固定为 {@code Locale.ROOT}：FE/s 保留 1 位小数，FE 整数带千分位。</p>
 */
public final class PowerGoggleLayout {
    /** 护目镜行首基线（4 空格 = 16px，给左上角图标让位）。 */
    public static final String GUTTER = "    ";
    /** 数据行相对基线的额外缩进（2 空格）。 */
    public static final String INDENT = "  ";

    public static final String SOLAR_HEADER = "tooltip.dimblend_blocks.solar_panel.goggles.header";
    public static final String SOLAR_SELF_RATE = "tooltip.dimblend_blocks.solar_panel.goggles.self_rate";
    public static final String SOLAR_GROUP_RATE = "tooltip.dimblend_blocks.solar_panel.goggles.group_rate";
    public static final String SOLAR_STORED = "tooltip.dimblend_blocks.solar_panel.goggles.stored";

    public static final String ISOTOPE_HEADER = "tooltip.dimblend_blocks.isotope_generator.goggles.header";
    public static final String ISOTOPE_STATUS_ACTIVE = "tooltip.dimblend_blocks.isotope_generator.goggles.status.active";
    public static final String ISOTOPE_STATUS_FROZEN = "tooltip.dimblend_blocks.isotope_generator.goggles.status.frozen";
    public static final String ISOTOPE_OUTPUT = "tooltip.dimblend_blocks.isotope_generator.goggles.output";
    public static final String ISOTOPE_STORED = "tooltip.dimblend_blocks.isotope_generator.goggles.stored";

    private PowerGoggleLayout() {
    }

    public static Component solarHeader() {
        return header(SOLAR_HEADER);
    }

    /** 本块发电一行：{@code 本块发电: X.X FE/s}。 */
    public static Component solarSelfRate(double fePerSec) {
        return value(SOLAR_SELF_RATE, formatRate(fePerSec));
    }

    /** 联排总发电一行：{@code 联排总发电 (N 块): Y.Y FE/s}。 */
    public static Component solarGroupRate(int panels, double groupFePerSec) {
        return value(SOLAR_GROUP_RATE, Math.max(1, panels), formatRate(groupFePerSec));
    }

    /** 联排储能一行：{@code 储能: stored / max FE}。 */
    public static Component solarStored(int stored, int max) {
        return value(SOLAR_STORED, formatCount(stored), formatCount(max));
    }

    public static Component isotopeHeader() {
        return header(ISOTOPE_HEADER);
    }

    /** 状态一行：运行中 / 休眠结冰。 */
    public static Component isotopeStatus(boolean active) {
        return value(active ? ISOTOPE_STATUS_ACTIVE : ISOTOPE_STATUS_FROZEN);
    }

    public static Component isotopeOutput(double fePerSec) {
        return value(ISOTOPE_OUTPUT, formatRate(fePerSec));
    }

    public static Component isotopeStored(int stored, int max) {
        return value(ISOTOPE_STORED, formatCount(stored), formatCount(max));
    }

    public static String formatRate(double fePerSec) {
        double safe = Double.isFinite(fePerSec) ? Math.max(0.0D, fePerSec) : 0.0D;
        return String.format(Locale.ROOT, "%.1f", safe);
    }

    public static String formatCount(int amount) {
        return String.format(Locale.ROOT, "%,d", Math.max(0, amount));
    }

    private static Component header(String key) {
        return Component.literal(GUTTER).append(Component.translatable(key)).withStyle(ChatFormatting.GRAY);
    }

    private static Component value(String key, Object... args) {
        return Component.literal(GUTTER + INDENT).append(Component.translatable(key, args)).withStyle(ChatFormatting.GRAY);
    }
}