package dimblend.blocks.power.solar;

import java.util.ArrayDeque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.function.Predicate;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

/**
 * 光伏发电板的纯函数规则集：时刻表、维度/分带分区、发电倍率、小数累计与联排连通域。
 *
 * <p>本类不引用任何客户端/世界对象（只用 {@link BlockPos} 与 {@link Direction} 做 BFS 步进），
 * 因此所有口径都能在单测里逐条钉死，世界侧只负责采集「当前时间 / 所在分区 / 是否遮挡 / 是否下雨」
 * 并调用这里。</p>
 *
 * <h2>发电口径</h2>
 * <ul>
 *   <li>额定发电 = {@code 4.0 FE/s} = {@code 0.2 FE/t}（100% 倍率下）；</li>
 *   <li>小数部分用 {@code double} 缓冲累计，每 tick 只把整数部分入库，1 FE 在 100% 下每 5 tick、
 *       50% 下每 10 tick、25% 下每 20 tick、150% 下每 10 tick 累计出 3 FE，无整数截断损失；</li>
 *   <li>每块容量 {@link #CAPACITY_PER_PANEL} FE，联排容量 = 块数 × 每块容量。</li>
 * </ul>
 */
public final class SolarPanelRules {
    /** 100% 倍率下的额定发电（FE/s）。 */
    public static final double FE_PER_SECOND_AT_100 = 4.0D;
    /** 100% 倍率下每 tick 的发电量（FE/t，带小数）。 */
    public static final double FE_PER_TICK_AT_100 = FE_PER_SECOND_AT_100 / 20.0D;
    /** 单块面板的储能量（FE）。 */
    public static final int CAPACITY_PER_PANEL = 100;
    /** 联排连通域上限（防止恶意/意外超大连片拖垮 BFS）。 */
    public static final int MAX_GROUP_PANELS = 512;
    /** 底部自动向下推送的每 tick 上限（FE/t）。 */
    public static final int PUSH_PER_TICK = 100;
    /** 一天的 tick 数。 */
    public static final long TICKS_PER_DAY = 24000L;

    /**
     * 天光遮挡判定口径。
     *
     * <ul>
     *   <li>{@link #CLOCK_24H_GLASS_OK}：按时钟表发电，只有不透光（{@code getLightBlock > 0}）
     *       的方块才算遮挡，玻璃顶棚不挡；</li>
     *   <li>{@link #STRICT_ANY_BLOCK_BLOCKS}：同一套时钟表，但上方有任何非空气方块即遮挡
     *       （连玻璃也算遮挡）；</li>
     *   <li>{@link #FULL_DAYLIGHT_06_18}：6:00–18:00 全天可发电，上午/午后 50%、正午 100%。</li>
     * </ul>
     */
    public enum ScheduleMode {
        CLOCK_24H_GLASS_OK,
        STRICT_ANY_BLOCK_BLOCKS,
        FULL_DAYLIGHT_06_18
    }

    /** 原始默认口径（玻璃不挡）：仅保留为历史枚举默认值。 */
    public static final ScheduleMode DEFAULT_SCHEDULE = ScheduleMode.CLOCK_24H_GLASS_OK;

    /**
     * 决策 Q6 锁定的生效口径：{@code STRICT_ANY_BLOCK_BLOCKS} —— 同一套地表时钟表，
     * 但严格露天：面板正上方（含 Sable 子层级 plot 列与其投影后的世界列）出现任意非空气方块
     * （连玻璃也算）即遮挡，发电降为 0%。
     */
    public static final ScheduleMode ACTIVE_SCHEDULE_MODE = ScheduleMode.STRICT_ANY_BLOCK_BLOCKS;

    /** 世界/分带分区：只有地表、天域、暮色/星光三类区域能发电，其余一律 0%。 */
    public enum SolarRegion {
        OTHER,
        SURFACE,
        AETHER,
        TWILIGHT_STARLIGHT
    }

    /** 局部群系降水类型（对齐原版 {@code Biome.Precipitation}，雨和雪均触发 ×50% 衰减，干旱群系不衰减）。 */
    public enum PrecipitationKind {
        NONE,
        RAIN,
        SNOW
    }

    /**
     * 区域整体天气衰减判定：不看本地群系降水（沙漠/恶地阴天同样降功率），只看所在区域的整体天气。
     *
     * <p>旋转维度 {@code dimblend:rotating} 中，原版雨/雷状态归属地表分带（{@code surface}）；
     * 非地表分带（{@code aether}/{@code twilight}/{@code starlight}）在远程强加载时不受地表带雨天连坐。
     * 各原生维度（主世界/天域/暮色/星光）直接以该维度整体雨/雷为准。</p>
     */
    public static boolean isRegionWeatherDampening(String dimensionId, String lane, boolean dimensionWeatherActive) {
        if (!dimensionWeatherActive) {
            return false;
        }
        if ("dimblend:rotating".equals(dimensionId)) {
            return "surface".equals(lane);
        }
        return true;
    }

    /** 全局存在降水天气且本地群系实际降下雨水或雪花时返回 {@code true}（历史兼容辅助）。 */
    public static boolean isWeatherDampening(boolean weatherActive, PrecipitationKind precipitation) {
        return weatherActive && (precipitation == PrecipitationKind.RAIN || precipitation == PrecipitationKind.SNOW);
    }

    /** 一次小数累计的结果：{@code generatedFe} 为本次新产出的整数 FE，{@code buffer} 为剩余小数。 */
    public record BufferTick(double buffer, int generatedFe) {
    }

    private SolarPanelRules() {
    }

    /**
     * 地表分区在 {@code dayTime}（自动对 24000 取模，支持负数/跨日）下的发电倍率。
     *
     * <p>{@code CLOCK_24H_GLASS_OK} 与 {@code STRICT_ANY_BLOCK_BLOCKS} 共同时刻表（2026-12-29 调整）：
     * 上午 {@code 600..2600 → 50%}、中午 {@code 2601..10000 → 100%}、
     * 下午 {@code 10001..12000 → 50%}，其余 0%。
     * {@code FULL_DAYLIGHT_06_18}：{@code 0..4000 → 50%}、{@code 4001..8000 → 100%}、
     * {@code 8001..12000 → 50%}，其余 0%。</p>
     */
    public static double surfaceFactor(long dayTime, ScheduleMode mode) {
        long t = Math.floorMod(dayTime, TICKS_PER_DAY);
        if (mode == ScheduleMode.FULL_DAYLIGHT_06_18) {
            if (t <= 4000L) {
                return 0.5D;
            }
            if (t <= 8000L) {
                return 1.0D;
            }
            if (t <= 12000L) {
                return 0.5D;
            }
            return 0.0D;
        }
        if (t >= 600L && t <= 2600L) {
            return 0.5D;
        }
        if (t >= 2601L && t <= 10000L) {
            return 1.0D;
        }
        if (t >= 10001L && t <= 12000L) {
            return 0.5D;
        }
        return 0.0D;
    }

    /**
     * 分辨率维度 + 分带 lane 到发电分区。
     *
     * <p>旋转维度 {@code dimblend:rotating} 按 lane：{@code surface → SURFACE}、{@code aether → AETHER}、
     * {@code twilight}/{@code starlight → TWILIGHT_STARLIGHT}，其余（含 {@code unknown}/空串）→ OTHER。
     * 原生维度：{@code minecraft:overworld → SURFACE}、{@code aether:the_aether → AETHER}、
     * {@code twilightforest:twilight_forest} / {@code eternal_starlight:starlight → TWILIGHT_STARLIGHT}，
     * 其余（下界/末地/虚空/地下等）→ OTHER。</p>
     */
    public static SolarRegion regionKind(String dimensionId, String lane) {
        if (dimensionId == null) {
            return SolarRegion.OTHER;
        }
        if ("dimblend:rotating".equals(dimensionId)) {
            if (lane == null) {
                return SolarRegion.OTHER;
            }
            return switch (lane) {
                case "surface" -> SolarRegion.SURFACE;
                case "aether" -> SolarRegion.AETHER;
                case "twilight", "starlight" -> SolarRegion.TWILIGHT_STARLIGHT;
                default -> SolarRegion.OTHER;
            };
        }
        return switch (dimensionId) {
            case "minecraft:overworld" -> SolarRegion.SURFACE;
            case "aether:the_aether" -> SolarRegion.AETHER;
            case "twilightforest:twilight_forest", "eternal_starlight:starlight" -> SolarRegion.TWILIGHT_STARLIGHT;
            default -> SolarRegion.OTHER;
        };
    }

    /** 分区倍率：地表走时刻表，天域 150%，暮色/星光 25%，其余 0%。 */
    public static double regionFactor(SolarRegion region, long dayTime, ScheduleMode mode) {
        if (region == null) {
            return 0.0D;
        }
        return switch (region) {
            case SURFACE -> surfaceFactor(dayTime, mode);
            case AETHER -> 1.5D;
            case TWILIGHT_STARLIGHT -> 0.25D;
            case OTHER -> 0.0D;
        };
    }

    /** 合成最终倍率：遮挡直接 0；下雨/雷暴在分区倍率上再 ×50%。 */
    public static double combine(boolean unobstructed, double regionFactor, boolean raining) {
        if (!unobstructed || !(regionFactor > 0.0D)) {
            return 0.0D;
        }
        return regionFactor * (raining ? 0.5D : 1.0D);
    }

    /** 一次算全：分区 + 时刻表 + 遮挡 + 天气 → 最终倍率。 */
    public static double effectiveFactor(SolarRegion region, long dayTime, ScheduleMode mode,
            boolean unobstructed, boolean raining) {
        return combine(unobstructed, regionFactor(region, dayTime, mode), raining);
    }

    /** 倍率对应的每秒发电量（用于护目镜显示）。 */
    public static double perSecondRate(double factor) {
        if (!Double.isFinite(factor) || factor <= 0.0D) {
            return 0.0D;
        }
        return FE_PER_SECOND_AT_100 * factor;
    }

    /**
     * 小数缓冲累计一 tick：把 {@code buffer + 0.2 × factor} 的整数部分作为本次产出的 FE，
     * 余下小数留在 {@code buffer} 里。加 {@code 1e-9} 容差吸收二进制浮点误差
     * （例如 5 次 0.2 相加得到 0.9999999999999999 时仍稳定产出 1 FE）。
     */
    public static BufferTick advance(double buffer, double factor) {
        double safeBuffer = Double.isFinite(buffer) ? Math.max(0.0D, buffer) : 0.0D;
        double safeFactor = Double.isFinite(factor) ? Math.max(0.0D, factor) : 0.0D;
        if (safeFactor <= 0.0D) {
            return new BufferTick(safeBuffer, 0);
        }
        double total = safeBuffer + FE_PER_TICK_AT_100 * safeFactor;
        int generated = (int) Math.floor(total + 1.0E-9D);
        double rest = total - generated;
        if (rest < 0.0D) {
            rest = 0.0D;
        }
        return new BufferTick(rest, generated);
    }

    /**
     * 从 {@code origin} 出发、同 Y 四邻（N/E/S/W）连通的连通域（含 origin）。
     *
     * <p>BFS 顺序由 {@link Direction.Plane#HORIZONTAL} 与队列决定，结果去重且稳定；
     * 最多返回 {@code maxPanels} 个格。{@code origin} 本身不是面板或 {@code maxPanels <= 0} 时返回空表。</p>
     */
    public static List<BlockPos> collectConnected(BlockPos origin, int maxPanels, Predicate<BlockPos> isPanel) {
        if (origin == null || isPanel == null || maxPanels <= 0 || !isPanel.test(origin)) {
            return List.of();
        }
        LinkedHashSet<BlockPos> seen = new LinkedHashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        BlockPos start = origin.immutable();
        seen.add(start);
        queue.add(start);
        while (!queue.isEmpty() && seen.size() < maxPanels) {
            BlockPos current = queue.poll();
            for (Direction direction : Direction.Plane.HORIZONTAL) {
                BlockPos next = current.relative(direction);
                if (seen.contains(next)) {
                    continue;
                }
                if (!isPanel.test(next)) {
                    continue;
                }
                seen.add(next);
                if (seen.size() >= maxPanels) {
                    break;
                }
                queue.add(next);
            }
        }
        return List.copyOf(seen);
    }
}