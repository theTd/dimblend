package dimblend.blocks.compat.create.smokestack;

import org.jetbrains.annotations.Nullable;

import net.minecraft.core.Direction;

/**
 * 铜机壳烟囱（{@code dimblend_blocks:copper_encased_smokestack}）的纯规则逻辑。
 *
 * <p>对齐 Cold Sweat 2.4.2 {@code SmokestackBlock#calculateFacing} / {@code #calculateConnections}
 * 的逐行语义（取证自 {@code ColdSweat-2.4.2.jar}）：</p>
 * <ul>
 *   <li>仅「裸露烟囱」（{@code facing != bend && !encased}）可套铜机壳；</li>
 *   <li>套壳后若周围连接关系导致原有 {@code (facing, end, base)} 任意一项变化（含变为弯头 {@code bend}），
 *       则铜机壳脱落并还原为裸烟囱；</li>
 *   <li>{@code end == false} 视为出风口，铜机壳高度为 7/8 格（14 px），顶端露出 2 px 烟囱口。</li>
 * </ul>
 */
public final class CopperEncasedSmokestackRules {

    /**
     * 决策页 Q2 开关：默认采用机械动力标准套壳口径（消耗 1 个铜机壳、潜行扳手退回、状态变化掉落、破坏双掉）。
     * 若玩家在决策页选择「免费装饰套壳」，仅需将此处改为 {@code false}。
     */
    public static volatile boolean CONSUME_AND_DROP_CASING = true;

    private CopperEncasedSmokestackRules() {
    }

    /** 邻居对烟囱的连接视图（纯数据，便于单测）。 */
    public record NeighborInfo(
            boolean connectsSmokestack,
            boolean isThermalSource,
            boolean isSmokestack,
            @Nullable Direction smokestackFacing,
            boolean smokestackBend) {

        public static final NeighborInfo NONE = new NeighborInfo(false, false, false, null, false);
    }

    /** 裸烟囱计算出的目标形态（{@code bend == true} 时 {@code facing} 为 {@code null}，{@code end/base} 均 false）。 */
    public record ComputedState(@Nullable Direction facing, boolean bend, boolean end, boolean base) {
        public static ComputedState bendState() {
            return new ComputedState(null, true, false, false);
        }
    }

    /**
     * 给定原版烟囱的 {@code facing} 序列化名与 {@code encased} 标志，判断是否属于可套铜机壳的「裸露烟囱」。
     */
    public static boolean isBareSmokestack(@Nullable String facingName, boolean cobblestoneEncased) {
        if (cobblestoneEncased || facingName == null || "bend".equals(facingName)) {
            return false;
        }
        return Direction.byName(facingName) != null;
    }

    /** 出风口判定：{@code end == false} 时 {@code facing} 侧敞开，对应 7/8 高度铜机壳。 */
    public static boolean isOutlet(boolean end) {
        return !end;
    }

    /**
     * 按 Cold Sweat 2.4.2 {@code SmokestackBlock#calculateFacing} + {@code #calculateConnections}
     * 复算当前 6 邻方块下的烟囱状态。
     *
     * @param currentFacing 当前铜机壳烟囱朝向（6 方向之一）
     * @param neighbors     下标为 {@link Direction#ordinal()} 的 6 邻信息
     */
    public static ComputedState recompute(Direction currentFacing, NeighborInfo[] neighbors) {
        Direction newDir = null;
        for (Direction dir : Direction.values()) {
            NeighborInfo info = neighbors[dir.ordinal()];
            if (!info.connectsSmokestack() && (dir != Direction.DOWN || !info.isThermalSource())) {
                continue;
            }
            if (newDir != null && newDir.getAxis() != dir.getAxis()) {
                return ComputedState.bendState();
            }
            newDir = dir;
        }

        Direction resolvedFacing = currentFacing;
        if (newDir != null && newDir.getAxis() != currentFacing.getAxis()) {
            NeighborInfo chosen = neighbors[newDir.ordinal()];
            if (chosen.isSmokestack()) {
                if (chosen.smokestackBend()) {
                    resolvedFacing = currentFacing.getAxis() != newDir.getAxis()
                            ? newDir.getOpposite()
                            : currentFacing;
                } else if (chosen.smokestackFacing() != null) {
                    resolvedFacing = chosen.smokestackFacing().getAxis() != newDir.getAxis()
                            ? newDir.getOpposite()
                            : chosen.smokestackFacing();
                } else {
                    resolvedFacing = newDir.getOpposite();
                }
            } else {
                resolvedFacing = newDir.getOpposite();
            }
        }

        boolean connectedEnd = neighbors[resolvedFacing.ordinal()].connectsSmokestack();
        boolean connectedBase = neighbors[resolvedFacing.getOpposite().ordinal()].connectsSmokestack();
        return new ComputedState(resolvedFacing, false, connectedEnd, connectedBase);
    }

    /** 烟囱状态是否相对套壳瞬间发生了变化（任一项变化即需脱落铜机壳）。 */
    public static boolean hasStateChanged(Direction currentFacing, boolean currentEnd, boolean currentBase,
            ComputedState recomputed) {
        if (recomputed.bend() || recomputed.facing() == null) {
            return true;
        }
        return recomputed.facing() != currentFacing
                || recomputed.end() != currentEnd
                || recomputed.base() != currentBase;
    }
}
