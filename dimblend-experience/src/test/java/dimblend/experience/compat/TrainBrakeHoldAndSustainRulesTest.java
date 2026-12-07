package dimblend.experience.compat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.experience.compat.simurail.PhysicsBogeyBrakeHoldRules;
import dimblend.experience.compat.simurail.PhysicsBogeyBrakeHoldRules.AxleSample;
import dimblend.experience.compat.simurail.PhysicsBogeyBrakeHoldRules.PoseSample;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

/**
 * 制动保持的两条口径：条目 15 的全速域断驱动，条目 16 的"只在 z=0 主线水平 ±X 直轨上清世界 X"。
 *
 * <p>规则本体全是纯函数（{@link PhysicsBogeyBrakeHoldRules}），这里把几何判据的每个分支都钉住：
 * 双向 ±X、z 行内外、epsilon 内外、Z 岔线、斜线、弯道局部 X 切向、单轴在轨/离轨、
 * NaN/退化段、轨道子层级旋转/平移、速度阈值精确 1.0。</p>
 */
class TrainBrakeHoldAndSustainRulesTest {

    /** 主线 XO 实轨中心线世界 Z（{@code OakTrackCorridor.CORRIDOR_Z + 0.5}）。 */
    private static final double ROW_Z = PhysicsBogeyBrakeHoldRules.CORRIDOR_ROW_Z;
    private static final double ROW_Y = 64.0D;

    // ---------------------------------------------------------------- 条目 15/16 共用的低速窗

    @Test
    void brakeHoldsStrictlyBelowOneMetrePerSecond() {
        assertTrue(PhysicsBogeyBrakeHoldRules.shouldHold(1.0D, false, 0.0D));
        assertTrue(PhysicsBogeyBrakeHoldRules.shouldHold(1.0D, false, 0.999D));
        assertTrue(PhysicsBogeyBrakeHoldRules.shouldHold(1.0D, false, -0.999D), "方向无关，只看绝对值");
        assertFalse(PhysicsBogeyBrakeHoldRules.shouldHold(1.0D, false, 1.0D));
        assertFalse(PhysicsBogeyBrakeHoldRules.shouldHold(1.0D, false, 3.5D));
    }

    @Test
    void speedThresholdIsExactlyOneMetrePerSecond() {
        assertTrue(PhysicsBogeyBrakeHoldRules.shouldHold(1.0D, false, Math.nextDown(1.0D)));
        assertFalse(PhysicsBogeyBrakeHoldRules.shouldHold(1.0D, false, 1.0D), "1.0 本身不入保持");
        assertTrue(PhysicsBogeyBrakeHoldRules.shouldHold(1.0D, false, -Math.nextDown(1.0D)));
        assertFalse(PhysicsBogeyBrakeHoldRules.shouldHold(1.0D, false, -1.0D));
    }

    @Test
    void noBrakeNoHold() {
        assertFalse(PhysicsBogeyBrakeHoldRules.shouldHold(0.0D, false, 0.0D));
    }

    @Test
    void exemptVehiclesNeverHold() {
        assertFalse(PhysicsBogeyBrakeHoldRules.shouldHold(1.0D, true, 0.2D));
        assertFalse(PhysicsBogeyBrakeHoldRules.shouldHold(1.0D, true, 0.0D));
    }

    @Test
    void nonFiniteSpeedsNeverHold() {
        assertFalse(PhysicsBogeyBrakeHoldRules.shouldHold(1.0D, false, Double.NaN));
        assertFalse(PhysicsBogeyBrakeHoldRules.shouldHold(1.0D, false, Double.POSITIVE_INFINITY));
        assertFalse(PhysicsBogeyBrakeHoldRules.shouldHold(1.0D, false, Double.NEGATIVE_INFINITY));
    }

    // ---------------------------------------------------------------- 条目 15：全速域断驱动

    @Test
    void driveIsCutAtEverySpeedOnceBrakeIsApplied() {
        assertTrue(PhysicsBogeyBrakeHoldRules.shouldCutDrive(1.0D / 15.0D, false),
                "普通车被压到 1/15 的制动强度也要断驱动");
        assertTrue(PhysicsBogeyBrakeHoldRules.shouldCutDrive(1.0D, false), "满刹");
        assertTrue(PhysicsBogeyBrakeHoldRules.shouldCutDrive(0.0001D, false), "任何正制动强度");
    }

    @Test
    void driveIsNotCutWithoutBrakeOrWhenExempt() {
        assertFalse(PhysicsBogeyBrakeHoldRules.shouldCutDrive(0.0D, false), "松闸必须恢复驱动");
        assertFalse(PhysicsBogeyBrakeHoldRules.shouldCutDrive(-0.1D, false), "负值不是制动");
        assertFalse(PhysicsBogeyBrakeHoldRules.shouldCutDrive(1.0D, true), "豁免载具（调度/停放）仍可移动");
    }

    @Test
    void driveCutCarriesNoSpeedArgumentAtAll() {
        // 旧实现读 linear.length() 才断；纯规则不再接受速度，故高速与低速结论必然相同。
        assertTrue(PhysicsBogeyBrakeHoldRules.shouldCutDrive(1.0D / 15.0D, false));
        assertTrue(PhysicsBogeyBrakeHoldRules.shouldCutDrive(1.0D / 15.0D, false));
    }

    // ---------------------------------------------------------------- 条目 16：几何判据

    @Test
    void bothAxlesOnCorridorRowAlongWorldXHold() {
        assertTrue(PhysicsBogeyBrakeHoldRules.shouldZeroHold(
                true, xAxle(-5.0D, 5.0D), xAxle(-5.0D, 5.0D)));
        assertTrue(PhysicsBogeyBrakeHoldRules.shouldZeroHold(
                true, xAxle(5.0D, -5.0D), xAxle(5.0D, -5.0D)), "±X 都可，方向无关");
    }

    @Test
    void disabledBogieNeverHoldsEvenOnTheCorridor() {
        assertFalse(PhysicsBogeyBrakeHoldRules.shouldZeroHold(
                false, xAxle(-5.0D, 5.0D), xAxle(-5.0D, 5.0D)));
    }

    @Test
    void oneAxleOutsideTheCorridorRowRejectsTheWholeBogie() {
        assertFalse(PhysicsBogeyBrakeHoldRules.shouldZeroHold(
                true, xAxle(-5.0D, 5.0D), xAxleAtZ(-5.0D, 5.0D, ROW_Z + 1.0D)),
                "后轴在 z=1 那一行：隔壁平行线，完全不管");
        assertFalse(PhysicsBogeyBrakeHoldRules.shouldZeroHold(
                true, xAxleAtZ(-5.0D, 5.0D, ROW_Z - 1.0D), xAxle(-5.0D, 5.0D)));
        assertFalse(PhysicsBogeyBrakeHoldRules.shouldZeroHold(
                true, xAxle(-5.0D, 5.0D), xAxleAtZ(-5.0D, 5.0D, 0.0D)),
                "世界 z=0.0 不是轨道中心线（中心在 0.5）");
    }

    @Test
    void missingAxleSampleNeverHolds() {
        assertFalse(PhysicsBogeyBrakeHoldRules.shouldZeroHold(true, xAxle(-5.0D, 5.0D), null));
        assertFalse(PhysicsBogeyBrakeHoldRules.shouldZeroHold(true, null, xAxle(-5.0D, 5.0D)));
    }

    @Test
    void corridorRowToleranceIsOneTenThousandthOfABlock() {
        assertTrue(PhysicsBogeyBrakeHoldRules.isCorridorRowZ(ROW_Z + 9.9E-5D));
        assertTrue(PhysicsBogeyBrakeHoldRules.isCorridorRowZ(ROW_Z - 9.9E-5D));
        assertFalse(PhysicsBogeyBrakeHoldRules.isCorridorRowZ(ROW_Z + 1.01E-4D));
        assertFalse(PhysicsBogeyBrakeHoldRules.isCorridorRowZ(ROW_Z - 1.01E-4D));
        assertFalse(PhysicsBogeyBrakeHoldRules.isCorridorRowZ(Double.NaN));
    }

    @Test
    void oneEndpointOffRowRejectsTheAxle() {
        AxleSample skewed = new AxleSample(true, true,
                new Vector3d(-5.0D, ROW_Y, ROW_Z),
                new Vector3d(5.0D, ROW_Y, ROW_Z + 0.01D),
                PoseSample.identity(),
                new Vector3d(0.0D, ROW_Y, ROW_Z));
        assertFalse(PhysicsBogeyBrakeHoldRules.isOnCorridorRow(skewed));
    }

    @Test
    void globalTrackFrameMustAlsoSitOnTheRow() {
        AxleSample frameOffRow = new AxleSample(true, true,
                new Vector3d(-5.0D, ROW_Y, ROW_Z),
                new Vector3d(5.0D, ROW_Y, ROW_Z),
                PoseSample.identity(),
                new Vector3d(0.0D, ROW_Y, ROW_Z + 0.5D));
        assertFalse(PhysicsBogeyBrakeHoldRules.isOnCorridorRow(frameOffRow));
    }

    @Test
    void zBranchIsRejected() {
        AxleSample zBranch = new AxleSample(true, true,
                new Vector3d(3.0D, ROW_Y, -4.5D),
                new Vector3d(3.0D, ROW_Y, 4.5D),
                PoseSample.identity(),
                new Vector3d(3.0D, ROW_Y, 0.0D));
        assertFalse(PhysicsBogeyBrakeHoldRules.isOnCorridorRow(zBranch));
    }

    @Test
    void slopedSegmentIsRejected() {
        AxleSample slope = new AxleSample(true, true,
                new Vector3d(-5.0D, ROW_Y, ROW_Z),
                new Vector3d(5.0D, ROW_Y + 1.0D, ROW_Z),
                PoseSample.identity(),
                new Vector3d(0.0D, ROW_Y, ROW_Z));
        assertFalse(PhysicsBogeyBrakeHoldRules.isOnCorridorRow(slope));
    }

    @Test
    void curvedSegmentWithLocalXTanentIsStillRejected() {
        AxleSample curveAtApex = new AxleSample(false, true,
                new Vector3d(-1.0D, ROW_Y, ROW_Z),
                new Vector3d(1.0D, ROW_Y, ROW_Z),
                PoseSample.identity(),
                new Vector3d(0.0D, ROW_Y, ROW_Z));
        assertFalse(PhysicsBogeyBrakeHoldRules.isOnCorridorRow(curveAtApex),
                "只认 StraightTrackSegment：弯道局部切线恰好平行 X 也不能过");
    }

    @Test
    void axleOutsideItsSegmentIsRejected() {
        AxleSample offSegment = new AxleSample(true, false,
                new Vector3d(-5.0D, ROW_Y, ROW_Z),
                new Vector3d(5.0D, ROW_Y, ROW_Z),
                PoseSample.identity(),
                new Vector3d(0.0D, ROW_Y, ROW_Z));
        assertFalse(PhysicsBogeyBrakeHoldRules.isOnCorridorRow(offSegment));
    }

    @Test
    void nanAndDegenerateSegmentsAreRejected() {
        AxleSample nanStart = new AxleSample(true, true,
                new Vector3d(Double.NaN, ROW_Y, ROW_Z),
                new Vector3d(5.0D, ROW_Y, ROW_Z),
                PoseSample.identity(),
                new Vector3d(0.0D, ROW_Y, ROW_Z));
        assertFalse(PhysicsBogeyBrakeHoldRules.isOnCorridorRow(nanStart));

        AxleSample zeroLength = new AxleSample(true, true,
                new Vector3d(3.0D, ROW_Y, ROW_Z),
                new Vector3d(3.0D, ROW_Y, ROW_Z),
                PoseSample.identity(),
                new Vector3d(3.0D, ROW_Y, ROW_Z));
        assertFalse(PhysicsBogeyBrakeHoldRules.isOnCorridorRow(zeroLength));

        assertFalse(PhysicsBogeyBrakeHoldRules.isOnCorridorRow(null));
    }

    @Test
    void subLevelRotationOnlyPassesWhenTheWorldTrackIsStillAlongXOnTheRow() {
        AxleSample rotatedNinety = withPose(xAxle(-5.0D, 5.0D),
                new PoseSample(new Vector3d(), new Quaterniond().rotateY(Math.PI / 2.0D),
                        new Vector3d(), new Vector3d(1.0D, 1.0D, 1.0D)));
        assertFalse(PhysicsBogeyBrakeHoldRules.isOnCorridorRow(rotatedNinety),
                "绕 Y 转 90°：局部 X 变成世界 Z，判据必须拒绝");

        AxleSample rotatedHalfTurn = withPose(xAxle(-5.0D, 5.0D),
                new PoseSample(new Vector3d(), new Quaterniond().rotateY(Math.PI),
                        new Vector3d(), new Vector3d(1.0D, 1.0D, 1.0D)));
        assertFalse(PhysicsBogeyBrakeHoldRules.isOnCorridorRow(rotatedHalfTurn),
                "转 180° 后 z 变成 −0.5，已不在主线中心线上");
    }

    @Test
    void subLevelTranslationMustKeepTheTrackOnTheCorridorRow() {
        AxleSample shiftedOffRow = withPose(xAxle(-5.0D, 5.0D),
                translated(new Vector3d(0.0D, 0.0D, 3.0D)));
        assertFalse(PhysicsBogeyBrakeHoldRules.isOnCorridorRow(shiftedOffRow),
                "子层级整体 Z 平移 3 格：轨道已经不在主线中心线上");

        AxleSample shiftedAlongTrack = withPose(xAxle(-5.0D, 5.0D),
                translated(new Vector3d(42.0D, 0.0D, 0.0D)));
        assertTrue(PhysicsBogeyBrakeHoldRules.isOnCorridorRow(shiftedAlongTrack),
                "沿轨平移不影响判据");

        AxleSample shiftedVertically = withPose(xAxle(-5.0D, 5.0D),
                translated(new Vector3d(0.0D, 5.0D, 0.0D)));
        assertTrue(PhysicsBogeyBrakeHoldRules.isOnCorridorRow(shiftedVertically),
                "垂直平移不改变 Z 行");
    }

    @Test
    void horizontalXAxisPredicateIsExact() {
        assertTrue(PhysicsBogeyBrakeHoldRules.isHorizontalXAxis(new Vector3d(5.0D, 0.0D, 0.0D)),
                "任意长度都先归一化");
        assertTrue(PhysicsBogeyBrakeHoldRules.isHorizontalXAxis(new Vector3d(-5.0D, 0.0D, 0.0D)));
        assertFalse(PhysicsBogeyBrakeHoldRules.isHorizontalXAxis(new Vector3d(0.0D, 0.0D, 5.0D)));
        assertTrue(PhysicsBogeyBrakeHoldRules.isHorizontalXAxis(
                new Vector3d(1.0D, 5.0E-7D, 5.0E-7D)));
        assertFalse(PhysicsBogeyBrakeHoldRules.isHorizontalXAxis(
                new Vector3d(1.0D, 2.0E-6D, 0.0D)), "|y| 超出 1e−6");
        assertFalse(PhysicsBogeyBrakeHoldRules.isHorizontalXAxis(
                new Vector3d(1.0D, 0.0D, 2.0E-6D)), "|z| 超出 1e−6");
        assertFalse(PhysicsBogeyBrakeHoldRules.isHorizontalXAxis(new Vector3d(0.0D, 0.0D, 0.0D)));
        assertFalse(PhysicsBogeyBrakeHoldRules.isHorizontalXAxis(
                new Vector3d(Double.NaN, 0.0D, 0.0D)));
    }

    @Test
    void zeroHoldDeltaOnlyCancelsWorldX() {
        Vector3d delta = PhysicsBogeyBrakeHoldRules.zeroHoldLinearDelta(
                new Vector3d(3.5D, 2.0D, -1.25D));
        assertEquals(-3.5D, delta.x, 0.0D);
        assertEquals(0.0D, delta.y, 0.0D, "vy 必须放行");
        assertEquals(0.0D, delta.z, 0.0D, "vz 必须放行");
        assertNotNull(delta);
        assertEquals(0.0D, PhysicsBogeyBrakeHoldRules.zeroHoldLinearDelta(new Vector3d(0.0D, 4.0D, 4.0D)).x,
                0.0D, "vx=0 时不做任何事");
    }

    // ---------------------------------------------------------------- 取样构造

    /** 两轴都在 z=0.5 主线中心线上、沿世界 ±X 的直轨。 */
    private static AxleSample xAxle(double startX, double endX) {
        return xAxleAtZ(startX, endX, ROW_Z);
    }

    private static AxleSample xAxleAtZ(double startX, double endX, double z) {
        return new AxleSample(true, true,
                new Vector3d(startX, ROW_Y, z),
                new Vector3d(endX, ROW_Y, z),
                PoseSample.identity(),
                new Vector3d((startX + endX) / 2.0D, ROW_Y, z));
    }

    /** 同一条局部直段换一个轨道子层级位姿（借用量全部新建，测试里不共享可变状态）。 */
    private static AxleSample withPose(AxleSample base, PoseSample pose) {
        return new AxleSample(base.straightSegment(), base.inSegmentRange(),
                new Vector3d(base.localStart()), new Vector3d(base.localEnd()),
                pose, new Vector3d(base.globalFramePosition()));
    }

    /** 只有平移、无旋转、无缩放的位姿。 */
    private static PoseSample translated(Vector3d offset) {
        return new PoseSample(offset, new Quaterniond(), new Vector3d(), new Vector3d(1.0D, 1.0D, 1.0D));
    }
}
