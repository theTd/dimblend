package dimblend.experience.compat.create;

import net.minecraft.core.Direction;
import net.minecraft.core.Direction.Axis;
import net.minecraft.core.Direction.AxisDirection;
import org.jetbrains.annotations.Nullable;

/**
 * Create 应力表 / 转速表单端半轴规则（2026-12-30 追加需求，纯函数可单测）。
 *
 * <p>核心语义：不改动原版 {@code stressometer}/{@code speedometer} 方块状态定义（保留全部 12 种
 * blockstate 变体与蓝图兼容），在方块实体上同步一个 {@code shaftNegative} 布尔位：
 * {@code false} 表示转轴位于当前旋转轴的 {@link AxisDirection#POSITIVE} 端，
 * {@code true} 表示位于 {@link AxisDirection#NEGATIVE} 端。</p>
 */
public final class GaugeHalfShaftRules {

    private GaugeHalfShaftRules() {
    }

    /** 根据方块旋转轴与正负端标志，返回唯一带转轴的那一面方向。 */
    public static Direction shaftDirection(Axis rotationAxis, boolean shaftNegative) {
        return Direction.fromAxisAndDirection(
                rotationAxis, shaftNegative ? AxisDirection.NEGATIVE : AxisDirection.POSITIVE);
    }

    /** 与原版 {@code DirectionalAxisKineticBlock#getRotationAxis} 保持逐行一致。 */
    public static Axis rotationAxisOf(Direction facing, boolean axisAlongFirst) {
        return switch (facing.getAxis()) {
            case X -> axisAlongFirst ? Axis.Y : Axis.Z;
            case Y -> axisAlongFirst ? Axis.X : Axis.Z;
            case Z -> axisAlongFirst ? Axis.X : Axis.Y;
        };
    }

    /** 反推给定 {@code facing} 与目标 {@code shaftAxis}（必与 facing 垂直）对应的 {@code axis_along_first}。 */
    public static boolean axisAlongFirstFor(Direction facing, Axis shaftAxis) {
        return switch (facing.getAxis()) {
            case X -> shaftAxis == Axis.Y;
            case Y -> shaftAxis == Axis.X;
            case Z -> shaftAxis == Axis.X;
        };
    }

    /**
     * 放置/初始化时决定转轴落在正端还是负端：
     * <ol>
     *   <li>仅单侧有可连接转轴 → 朝向那一侧；</li>
     *   <li>两侧都有可连接转轴 → 若玩家贴靠的面正好沿该轴，优先接玩家贴靠的那一侧；
     *       否则若只有一侧正在转动则优先接转动侧；再否则选正端；</li>
     *   <li>两侧均无连接 → 若贴靠面沿轴则朝贴靠面，否则默认正端。</li>
     * </ol>
     */
    public static boolean resolveShaftNegative(
            Axis axis,
            boolean positiveHasShaft,
            boolean negativeHasShaft,
            boolean positiveRotating,
            boolean negativeRotating,
            @Nullable Direction preferredShaftSide) {
        if (positiveHasShaft && !negativeHasShaft) {
            return false;
        }
        if (negativeHasShaft && !positiveHasShaft) {
            return true;
        }
        if (positiveHasShaft && negativeHasShaft) {
            if (preferredShaftSide != null && preferredShaftSide.getAxis() == axis) {
                return preferredShaftSide.getAxisDirection() == AxisDirection.NEGATIVE;
            }
            if (positiveRotating != negativeRotating) {
                return negativeRotating;
            }
            return false;
        }
        if (preferredShaftSide != null && preferredShaftSide.getAxis() == axis) {
            return preferredShaftSide.getAxisDirection() == AxisDirection.NEGATIVE;
        }
        return false;
    }

    public record RotationResult(Direction facing, boolean axisAlongFirst, boolean shaftNegative) {
    }

    /**
     * 扳手旋转应力表 / 转速表：
     * <ul>
     *   <li>点击沿当前转轴轴线的两端面（有轴端或无轴端）→ 翻转半轴到另一端；</li>
     *   <li>点击垂直于表盘底/顶面（沿 {@code facing.getAxis()}）→ 将单端半轴绕点击轴顺时针旋转 90°（4 态循环）；</li>
     *   <li>点击表盘所在侧面（同时垂直于 {@code facing} 与 {@code shaftAxis}）→ 绕点击轴旋转 {@code facing}
     *       与半轴 90°，保证整机随点击面平滑转动。</li>
     * </ul>
     */
    public static RotationResult computeWrenchRotation(
            Direction facing, boolean axisAlongFirst, boolean shaftNegative, Direction clickedFace) {
        Axis curAxis = rotationAxisOf(facing, axisAlongFirst);
        Direction curShaftDir = shaftDirection(curAxis, shaftNegative);

        if (clickedFace.getAxis() == curAxis) {
            return new RotationResult(facing, axisAlongFirst, !shaftNegative);
        }
        if (clickedFace.getAxis() == facing.getAxis()) {
            Direction nextShaftDir = curShaftDir.getClockWise(clickedFace.getAxis());
            boolean nextAlongFirst = axisAlongFirstFor(facing, nextShaftDir.getAxis());
            boolean nextNeg = nextShaftDir.getAxisDirection() == AxisDirection.NEGATIVE;
            return new RotationResult(facing, nextAlongFirst, nextNeg);
        }
        // 点击面同时垂直于 facing 与 curAxis：绕 clickedFace.getAxis() 顺时针旋转 facing 与 curShaftDir
        Direction nextFacing = facing.getClockWise(clickedFace.getAxis());
        Direction nextShaftDir = curShaftDir.getClockWise(clickedFace.getAxis());
        boolean nextAlongFirst = axisAlongFirstFor(nextFacing, nextShaftDir.getAxis());
        boolean nextNeg = nextShaftDir.getAxisDirection() == AxisDirection.NEGATIVE;
        return new RotationResult(nextFacing, nextAlongFirst, nextNeg);
    }
}
