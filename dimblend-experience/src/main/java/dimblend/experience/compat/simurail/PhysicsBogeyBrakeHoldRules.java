package dimblend.experience.compat.simurail;

import dimblend.worldgen.OakTrackCorridor;
import org.joml.Quaterniond;
import org.joml.Quaterniondc;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/**
 * 转向架"刹车保持"的两条口径（批次 1205 · 条目 15/16，2026-12-05 锁定）。
 *
 * <p><b>条目 15 · 刹车断驱动</b>（{@link #shouldCutDrive}）：制动强度大于 0 且该载具未被豁免时，
 * 无论速度多高都切断 Simurail 车轴施力的<b>驱动</b>项，只留刹车项。旧口径要求速度
 * &lt; 1 m/s 才断，但刹车力 {@code clamp(speed,-1,1)} 在 &gt; 1 m/s 已饱和为常数，
 * 而驱动项是 {@code 4×(T-v)}：普通车把信号压到 1/15 后均衡速度可能一直停在 &gt; 1 m/s，
 * 那个低速窗口永远等不到，车会被外部输入动力顶着走（R5 §3.2）。断驱动只把
 * {@code calculateStressApplied()} 的<b>实参</b>乘 0，网络应力账本与需求完全不动。</p>
 *
 * <p><b>条目 16 · 停稳只清世界 X</b>（{@link #shouldZeroHold}）：用户口径（answers.md §9）
 * 是"仅对位于 z=0 的 x 轴向轨道上的物理转向架生效，其余完全不管"。判定链全部在这里，
 * 不依赖 Minecraft/Simurail 类型，便于单测钉死：</p>
 * <ol>
 * <li>转向架 {@code options.enabled}；</li>
 * <li>前后两轴各是一段<b>新鲜有效</b>的 {@code StraightTrackSegment}，且 SimuRail 自己的
 * {@code segment.inSegmentRange(...)} 为真；</li>
 * <li>用该轴接触时的 {@code trackSubLevelPose} 把直段 start/end 变换到世界（主世界静轨是
 * {@code SimuRailMath.POSE_I} 单位位姿），两个端点与 {@code globalTrackFrame.position}
 * 的世界 Z 都落在主线中心线 {@code OakTrackCorridor.CORRIDOR_Z + 0.5}（±1e−4 格）上；</li>
 * <li>归一化世界切向（end−start）满足 |y| ≤ 1e−6、|z| ≤ 1e−6、|x| ≥ 1−1e−6，±X 都收。</li>
 * </ol>
 *
 * <p>为什么是 Z＝0.5 而不是 0：Create 的 {@code TrackBlock} 连接端点取
 * {@code VecHelper.getCenterOf(pos)} 再加轴向 0.5，所以 z=0 那一行的 XO 实轨中心线在
 * 世界 z＝0.5。坐标口径是轨道中心线，不是车体中心，也不是 BlockPos 的 floor。</p>
 *
 * <p>满足以上全部之后，物理步尾部只清世界 X 线速度（{@link #zeroHoldLinearDelta}），
 * 角速度与 vy/vz 全部放行，交给 {@code ChassisRailLock} 与转向架关节回正。</p>
 */
public final class PhysicsBogeyBrakeHoldRules {

    /** 低于此速度（m/s，开区间）才进入刹车保持（条目 16 的低速窗，条目 15 不再使用）。 */
    public static final double HOLD_BELOW_SPEED = 1.0D;

    /** 主线 XO 实轨中心线的世界 Z（{@code OakTrackCorridor.CORRIDOR_Z} 那一行的轨道中心）。 */
    public static final double CORRIDOR_ROW_Z = OakTrackCorridor.CORRIDOR_Z + 0.5D;

    /** 世界 Z 落在主线中心线上的容差（格）。 */
    public static final double CORRIDOR_ROW_TOLERANCE = 1.0E-4D;

    /** 归一化世界切向的水平/横向容差，以及 |x| 的下界余量。 */
    public static final double AXIS_TOLERANCE = 1.0E-6D;

    /** 端点长度下界；短于此视为退化段，不参与几何判定。 */
    public static final double MIN_SEGMENT_LENGTH = 1.0E-6D;

    /**
     * 刹车模式是否切断外部驱动（与速度无关，条目 15）。
     *
     * @param brakeStrength 该转向架此刻的制动强度（{@code 0..1}）
     * @param exempt        该载具是否被玩家豁免"刹车保持"（调度/停放）
     */
    public static boolean shouldCutDrive(double brakeStrength, boolean exempt) {
        return brakeStrength > 0.0D && !exempt;
    }

    /**
     * SimuRail subtracts the signed axle brake force along the contact direction. Limit its
     * world-X impulse to the momentum above the floor. Read vx anew for each axle: the preceding
     * axle may already have spent some or all of that momentum in the same physics substep.
     */
    public static double limitBrakeForce(double force, double directionX, double inverseMass,
                                         double timeStep, double vx, double floor) {
        double speedLoss = force * directionX * timeStep * inverseMass;
        double available = Math.max(0.0, vx - floor);
        if (floor > 0.0 && speedLoss > available) {
            return force * (available / speedLoss);
        }
        return force;
    }

    /** 该转向架这一步是否应当把载具钉住（低速窗 + 用户口径的轨道范围）。 */
    public static boolean shouldHold(double brakeStrength, boolean exempt, double speed) {
        return brakeStrength > 0.0D && !exempt
                && Double.isFinite(speed) && Math.abs(speed) < HOLD_BELOW_SPEED;
    }

    /**
     * 条目 16 的总闸：转向架启用、且前后两轴都落在 z=0 主线的水平 ±X 直轨上。
     *
     * @param enabled {@code self.getOptions().enabled}
     * @param front   前轴（{@code getAxle(true)}）的取样，缺字段时为 {@code null}
     * @param rear    后轴（{@code getAxle(false)}）的取样，缺字段时为 {@code null}
     */
    public static boolean shouldZeroHold(boolean enabled, AxleSample front, AxleSample rear) {
        return enabled && isOnCorridorRow(front) && isOnCorridorRow(rear);
    }

    /**
     * 单轴是否满足"z=0 主线水平 ±X 直轨"的判据。
     *
     * <p>{@code straightSegment}/{@code inSegmentRange} 由调用方按 SimuRail 的实际字段给出；
     * 本方法只做世界空间的几何判定，全部输入都是借用向量，绝不原地修改。</p>
     */
    public static boolean isOnCorridorRow(AxleSample axle) {
        if (axle == null) {
            return false;
        }
        if (!axle.straightSegment() || !axle.inSegmentRange() || axle.pose() == null) {
            return false;
        }
        Vector3dc localStart = axle.localStart();
        Vector3dc localEnd = axle.localEnd();
        Vector3dc globalFramePosition = axle.globalFramePosition();
        if (!isFinite(localStart) || !isFinite(localEnd) || !isFinite(globalFramePosition)) {
            return false;
        }
        if (localStart.distanceSquared(localEnd) <= MIN_SEGMENT_LENGTH * MIN_SEGMENT_LENGTH) {
            return false;
        }
        Vector3d worldStart = axle.pose().transform(localStart);
        Vector3d worldEnd = axle.pose().transform(localEnd);
        if (!isFinite(worldStart) || !isFinite(worldEnd)) {
            return false;
        }
        if (!isCorridorRowZ(worldStart.z()) || !isCorridorRowZ(worldEnd.z())
                || !isCorridorRowZ(globalFramePosition.z())) {
            return false;
        }
        return isHorizontalXAxis(worldEnd.sub(worldStart, new Vector3d()));
    }

    /** 世界 Z 是否落在主线中心线 {@link #CORRIDOR_ROW_Z}（±{@link #CORRIDOR_ROW_TOLERANCE}）。 */
    public static boolean isCorridorRowZ(double worldZ) {
        return Double.isFinite(worldZ)
                && Math.abs(worldZ - CORRIDOR_ROW_Z) <= CORRIDOR_ROW_TOLERANCE;
    }

    /** 切向（任意长度）归一化后是否平行于世界 X 轴且水平。 */
    public static boolean isHorizontalXAxis(Vector3dc tangent) {
        if (!isFinite(tangent)) {
            return false;
        }
        double length = tangent.length();
        if (!(length > MIN_SEGMENT_LENGTH) || !Double.isFinite(length)) {
            return false;
        }
        double x = tangent.x() / length;
        double y = tangent.y() / length;
        double z = tangent.z() / length;
        return Math.abs(y) <= AXIS_TOLERANCE
                && Math.abs(z) <= AXIS_TOLERANCE
                && Math.abs(x) >= 1.0D - AXIS_TOLERANCE;
    }

    /**
     * 停稳时只抵消世界 X 线速度：{@code (-vx, 0, 0)}。
     *
     * <p>vy/vz 与角速度一律不碰（旧的"六个自由度全部取反"会把偏航、横向回中、
     * ±2.5° 微侧倾窗口一起冻结，停车后车身歪斜）。返回值总是新向量，不改入参。</p>
     */
    public static Vector3d zeroHoldLinearDelta(Vector3dc linear) {
        double vx = linear == null || !Double.isFinite(linear.x()) ? 0.0D : linear.x();
        return new Vector3d(-vx, 0.0D, 0.0D);
    }

    private static boolean isFinite(Vector3dc vector) {
        return vector != null
                && Double.isFinite(vector.x())
                && Double.isFinite(vector.y())
                && Double.isFinite(vector.z());
    }

    private PhysicsBogeyBrakeHoldRules() {
    }

    /**
     * 位姿的可测副本，语义与 {@code dev.ryanhcode.sable.companion.math.Pose3dc#transformPosition}
     * 完全一致：{@code orientation * (scale * (local - rotationPoint)) + position}。
     *
     * <p>用纯 JOML 复制这一步，单测才能覆盖"轨道子层级旋转/平移"而不必起游戏。</p>
     */
    public record PoseSample(Vector3dc position, Quaterniondc orientation,
                             Vector3dc rotationPoint, Vector3dc scale) {

        public PoseSample {
            position = position == null ? new Vector3d() : position;
            orientation = orientation == null ? new Quaterniond() : orientation;
            rotationPoint = rotationPoint == null ? new Vector3d() : rotationPoint;
            scale = scale == null ? new Vector3d(1.0D, 1.0D, 1.0D) : scale;
        }

        public static PoseSample identity() {
            return new PoseSample(new Vector3d(), new Quaterniond(), new Vector3d(),
                    new Vector3d(1.0D, 1.0D, 1.0D));
        }

        public Vector3d transform(Vector3dc local) {
            return new Vector3d(local)
                    .sub(rotationPoint)
                    .mul(scale)
                    .rotate(orientation)
                    .add(position);
        }
    }

    /**
     * 单轴取样：直段类型、SimuRail 的段内判据、段两端（轨道子层级局部坐标）、
     * 该轴接触时的轨道子层级位姿、以及已变换到世界的 {@code globalTrackFrame.position}。
     */
    public record AxleSample(boolean straightSegment, boolean inSegmentRange,
                             Vector3dc localStart, Vector3dc localEnd,
                             PoseSample pose, Vector3dc globalFramePosition) {
    }
}
