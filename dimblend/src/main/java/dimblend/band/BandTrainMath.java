package dimblend.band;

import java.util.Collection;
import java.util.Optional;

/**
 * 区域进度条白线的纯逻辑：候选筛选（force-load 票据 + |z| ≤ 7 + 与玩家水平距离 ≤ 320）、
 * “最前一辆”的选择（|x| 最大）以及整列挂接链的车头/车尾极值、收不到新位置时保留最后一次，
 * 以及按创造位区分的推送去重 key。不引用任何 Minecraft / Sable 类型，单测直接覆盖
 * （{@code BandTrainMathTest}）。
 */
public final class BandTrainMath {
    /** 列车世界包围盒中心允许的 z 半宽（需求 #7）。与只控制 HUD 文字显隐的 16 无关。 */
    public static final int TRAIN_HALF_WIDTH = 7;

    /**
     * 白线候选与玩家的水平距离上限（格）。320 与 sable {@code SubLevelTrackingSystem} 的
     * 默认网络跟踪范围 {@code sub_level_tracking_range = 320} 对齐，不是随便取的：超出后
     * 客户端本来就丢掉整个 sublevel，所以候选窗口与今天的可见范围一致，远处站场车厢不会
     * 顶替玩家身边那辆车的白线。
     */
    public static final int TRAIN_TRACKING_RANGE = 320;

    /**
     * 一个候选：sable 世界包围盒质心的 x/z、它是否有 force-load 票据，以及整列挂接链（多个
     * 子层级，同一条列车编组）的世界包围盒 X 极值。
     *
     * <p>{@code headX} 是离出生点更远那一端（{@code |x|} 更大），{@code tailX} 是更近那一端。
     * 需求把“车头”定义成列车朝前进方向（离出生点更远）的那一节，而不是按 {@code FACING} 或
     * 车速方向猜——列车会倒车，挂接链的几何极值不会。
     */
    public record Candidate(double centerX, double centerZ, boolean forceLoaded, double headX, double tailX) {
        public Candidate(double centerX, double centerZ, boolean forceLoaded) {
            this(centerX, centerZ, forceLoaded, centerX, centerX);
        }

        /** 由整列挂接链的世界包围盒 X 极值造候选；两个端点没有“更远”区别时取 {@code maxX} 为车头。 */
        public static Candidate fromExtent(
                double centerX, double centerZ, boolean forceLoaded, double minX, double maxX) {
            double head = Math.abs(minX) > Math.abs(maxX) ? minX : maxX;
            double tail = head == minX ? maxX : minX;
            if (!Double.isFinite(minX) || !Double.isFinite(maxX)) {
                return new Candidate(centerX, centerZ, forceLoaded, centerX, centerX);
            }
            return new Candidate(centerX, centerZ, forceLoaded, head, tail);
        }
    }

    /** 选中那列车的两端：{@code headX}（更远）与 {@code tailX}（更近）。 */
    public record Selection(double headX, double tailX) {
        public static Selection at(double x) {
            return new Selection(x, x);
        }
    }

    private BandTrainMath() {
    }

    /** 候选是否合格（不含与玩家的距离）：必须有 force-load 票据，且质心 z 落在 [-7, 7]。 */
    public static boolean isEligible(Candidate candidate) {
        return candidate != null && candidate.forceLoaded() && isWithinTrainCorridor(candidate.centerZ());
    }

    /** 质心 z 是否落在列车走廊内（含端点）；NaN 一律不算。 */
    public static boolean isWithinTrainCorridor(double centerZ) {
        return Math.abs(centerZ) <= TRAIN_HALF_WIDTH;
    }

    /** 候选与玩家的水平（XZ 平面）距离是否在 {@link #TRAIN_TRACKING_RANGE} 内（含端点）。 */
    public static boolean isWithinTrackingWindow(Candidate candidate, double playerX, double playerZ) {
        if (candidate == null) {
            return false;
        }
        double dx = candidate.centerX() - playerX;
        double dz = candidate.centerZ() - playerZ;
        return dx * dx + dz * dz <= (double) TRAIN_TRACKING_RANGE * TRAIN_TRACKING_RANGE;
    }

    /**
     * 玩家窗口内合格候选中 |x| 最大者（“最前一辆”，离出生点最远）与它的两端；一个都没有 →
     * empty。玩家走远到窗口内没有车时返回 empty，由 {@link #keepLast} 沿用上一次的值（需求 #6）。
     */
    public static Optional<Selection> selectFrontmost(Collection<Candidate> candidates, double playerX,
            double playerZ) {
        if (candidates == null || candidates.isEmpty()) {
            return Optional.empty();
        }
        Candidate best = null;
        double bestAbs = -1.0;
        for (Candidate candidate : candidates) {
            if (!isEligible(candidate) || !isWithinTrackingWindow(candidate, playerX, playerZ)) {
                continue;
            }
            double abs = Math.abs(candidate.centerX());
            if (abs > bestAbs) {
                bestAbs = abs;
                best = candidate;
            }
        }
        return best == null
                ? Optional.empty()
                : Optional.of(new Selection(best.headX(), best.tailX()));
    }

    /** 本次没有结果时沿用上一次收到的两端（需求 #6）；从未收到过 → empty。 */
    public static Optional<Selection> keepLast(Optional<Selection> fresh, double previousHead,
            double previousTail) {
        if (fresh != null && fresh.isPresent()) {
            return fresh;
        }
        if (!Double.isFinite(previousHead) || !Double.isFinite(previousTail)) {
            return Optional.empty();
        }
        return Optional.of(new Selection(previousHead, previousTail));
    }

    /**
     * 进度条上一列世界 X 对应的显示列（1px 白线的位置）。
     *
     * <p>与玩家同一区段时按区段内进度映射到 {@code [left+1, left+width-2]}；列车在别的区段时
     * 钉在指向它的那一侧边缘，提示往回走的方向。
     */
    public static int markerColumn(int blockX, int trainRegion, int playerRegion, int bandSize, int left,
            int barWidth) {
        if (bandSize <= 0 || barWidth <= 2) {
            return left;
        }
        if (trainRegion == playerRegion) {
            float progress = Math.floorMod(blockX, bandSize) / (float) bandSize;
            return left + 1 + Math.round(progress * (barWidth - 2));
        }
        return trainRegion < playerRegion ? left + 1 : left + barWidth - 1;
    }

    /** {@code BandLaneSync} 的去重 key：区域号 + 创造位，原地切模式必须重发。 */
    public static int lanePushKey(int region, boolean creative) {
        return region * 2 + (creative ? 1 : 0);
    }
}
