package dimblend.compat;

import static dimblend.compat.SableAttackPushCapRules.MAX_PUSH_SPEED;
import static dimblend.compat.SableAttackPushCapRules.attackScopeActive;
import static dimblend.compat.SableAttackPushCapRules.computeAdjustment;
import static dimblend.compat.SableAttackPushCapRules.computeDelta;
import static dimblend.compat.SableAttackPushCapRules.computeTarget;
import static dimblend.compat.SableAttackPushCapRules.enterAttackScope;
import static dimblend.compat.SableAttackPushCapRules.exitAttackScope;
import static dimblend.compat.SableAttackPushCapRules.runInAttackScope;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.compat.SableAttackPushCapRules.Adjustment;
import dimblend.compat.SableAttackPushCapRules.Delta;
import dimblend.compat.SableAttackPushCapRules.Velocity;
import org.junit.jupiter.api.Test;

class SableAttackPushCapRulesTest {
    private static final double EPS = 1.0E-9;

    private static double[] apply(Delta delta, double postX, double postY, double postZ) {
        return new double[] {
                postX + delta.x(),
                postY + delta.y(),
                postZ + delta.z()
        };
    }

    private static double length(double x, double y, double z) {
        return Math.sqrt(x * x + y * y + z * z);
    }

    /** Mirrors SableAttackPushCap.applyClampDelta: one additive step or reset-then-add. */
    private static double[] apply(Adjustment adjustment, double postX, double postY, double postZ) {
        if (adjustment.isNoOp()) {
            return new double[] {postX, postY, postZ};
        }
        double x = postX;
        double y = postY;
        double z = postZ;
        if (adjustment.resetPostFirst()) {
            x += -postX;
            y += -postY;
            z += -postZ;
            x += adjustment.x();
            y += adjustment.y();
            z += adjustment.z();
        } else {
            x += adjustment.x();
            y += adjustment.y();
            z += adjustment.z();
        }
        return new double[] {x, y, z};
    }

    private static void assertSingleStep(
            double preX, double preY, double preZ,
            double postX, double postY, double postZ,
            double expectedX, double expectedY, double expectedZ) {
        Velocity target = computeTarget(preX, preY, preZ, postX, postY, postZ);
        assertNotNull(target, "expected a clamped target");
        assertEquals(expectedX, target.x(), EPS);
        assertEquals(expectedY, target.y(), EPS);
        assertEquals(expectedZ, target.z(), EPS);

        Adjustment adjustment = computeAdjustment(preX, preY, preZ, postX, postY, postZ);
        assertFalse(adjustment.resetPostFirst(), "normal velocities must stay on the single-step path");
        double[] applied = apply(adjustment, postX, postY, postZ);
        assertEquals(expectedX, applied[0], EPS);
        assertEquals(expectedY, applied[1], EPS);
        assertEquals(expectedZ, applied[2], EPS);
    }

    @Test
    void stationaryVehicleClampedToOneMetrePerSecond() {
        Delta delta = computeDelta(0, 0, 0, 5, 0, 0);
        assertEquals(-4.0, delta.x(), EPS);
        assertEquals(0.0, delta.y(), EPS);
        assertEquals(0.0, delta.z(), EPS);
        double[] clamped = apply(delta, 5, 0, 0);
        assertEquals(1.0, length(clamped[0], clamped[1], clamped[2]), EPS);
        assertTrue(delta.x() < 0, "the correction must brake the push");
    }

    @Test
    void slowVehicleClampedToOneNotBrakeToPreSpeed() {
        Delta delta = computeDelta(0.5, 0, 0, 3, 0, 0);
        assertEquals(-2.0, delta.x(), EPS);
        assertEquals(1.0, 3.0 + delta.x(), EPS);
    }

    @Test
    void slowVehicleBelowOneIsUntouched() {
        Delta delta = computeDelta(0.5, 0, 0, 0.8, 0, 0);
        assertTrue(delta.isZero());
    }

    @Test
    void drivingVehicleIsNotAcceleratedPastItsOwnSpeed() {
        Delta delta = computeDelta(10, 0, 0, 14, 0, 0);
        assertEquals(-4.0, delta.x(), EPS);
        double[] clamped = apply(delta, 14, 0, 0);
        assertEquals(10.0, length(clamped[0], clamped[1], clamped[2]), EPS);
    }

    @Test
    void drivingVehicleThatSlowedIsUntouched() {
        Delta delta = computeDelta(10, 0, 0, 9, 0, 0);
        assertTrue(delta.isZero());
    }

    @Test
    void exactBoundaryIsUntouched() {
        assertTrue(computeDelta(0, 0, 0, 1, 0, 0).isZero());
        assertTrue(computeDelta(10, 0, 0, 10, 0, 0).isZero());
        assertTrue(computeDelta(10, 0, 0, 10, 0, 0).equals(Delta.ZERO));
    }

    @Test
    void threeDimensionalDiagonalKeepsPostDirection() {
        double postX = 3.0;
        double postY = 4.0;
        double postZ = 12.0;
        Delta delta = computeDelta(0, 0, 0, postX, postY, postZ);
        double[] clamped = apply(delta, postX, postY, postZ);
        assertEquals(MAX_PUSH_SPEED, length(clamped[0], clamped[1], clamped[2]), 1.0E-6);
        double postLength = length(postX, postY, postZ);
        assertEquals(postX / postLength, clamped[0], 1.0E-6);
        assertEquals(postY / postLength, clamped[1], 1.0E-6);
        assertEquals(postZ / postLength, clamped[2], 1.0E-6);
        // The delta is opposite to the post vector (pure braking along the push direction).
        assertEquals(-(postLength - MAX_PUSH_SPEED) * postX / postLength, delta.x(), 1.0E-6);
        assertEquals(-(postLength - MAX_PUSH_SPEED) * postY / postLength, delta.y(), 1.0E-6);
        assertEquals(-(postLength - MAX_PUSH_SPEED) * postZ / postLength, delta.z(), 1.0E-6);
    }

    @Test
    void threeDimensionalDiagonalDrivingKeepsDirection() {
        double preX = 6.0;
        double preY = 8.0;
        double preZ = 0.0;
        double postX = 9.0;
        double postY = 12.0;
        double postZ = 0.0;
        Delta delta = computeDelta(preX, preY, preZ, postX, postY, postZ);
        double[] clamped = apply(delta, postX, postY, postZ);
        assertEquals(10.0, length(clamped[0], clamped[1], clamped[2]), 1.0E-6);
        assertEquals(Math.atan2(preY, preX), Math.atan2(clamped[1], clamped[0]), 1.0E-9);
    }

    @Test
    void drivingVehicleLateralHitPreservesForwardSpeed() {
        Delta delta = computeDelta(10, 0, 0, 10, 0, 10);
        double[] target = apply(delta, 10, 0, 10);
        assertEquals(10.0, target[0], EPS, "forward driving speed must be preserved 100%");
        assertEquals(0.0, target[1], EPS);
        assertEquals(1.0, target[2], EPS, "lateral attack push must be capped to 1 m/s");
    }

    @Test
    void drivingVehicleDiagonalHitPreservesForwardSpeedAndDropsForwardBoost() {
        Delta delta = computeDelta(10, 0, 0, 15, 0, 5);
        double[] target = apply(delta, 15, 0, 5);
        assertEquals(10.0, target[0], EPS, "forward driving speed must be preserved 100%");
        assertEquals(0.0, target[1], EPS);
        assertEquals(1.0, target[2], EPS, "lateral attack push must be capped to 1 m/s");
    }

    @Test
    void drivingVehicleTailwindHitNeverBoostsForwardSpeed() {
        Delta delta = computeDelta(10, 0, 0, 15, 0, 0);
        double[] target = apply(delta, 15, 0, 0);
        assertEquals(10.0, target[0], EPS, "tailwind attack must not boost a driving vehicle");
        assertEquals(0.0, target[1], EPS);
        assertEquals(0.0, target[2], EPS);
    }

    @Test
    void drivingVehicleHeadOnMassiveHitDoesNotReverseIt() {
        Delta delta = computeDelta(10, 0, 0, -10, 0, 0);
        double[] target = apply(delta, -10, 0, 0);
        assertEquals(9.0, target[0], EPS, "head-on hit may brake at most 1 m/s, never flip to -10");
        assertEquals(0.0, target[1], EPS);
        assertEquals(0.0, target[2], EPS);
    }

    @Test
    void drivingVehicleSmallImpulseIsUntouched() {
        assertTrue(computeDelta(10, 0, 0, 9.6, 0, 0).isZero());
    }

    @Test
    void slowVehicleLateralHitKeepsExistingMotionOnUnitSphere() {
        Delta delta = computeDelta(0.5, 0, 0, 0.5, 0, 5);
        double[] target = apply(delta, 0.5, 0, 5);
        assertEquals(0.5, target[0], EPS, "existing slow X motion must be preserved 100%");
        assertEquals(0.0, target[1], EPS);
        assertEquals(Math.sqrt(0.75), target[2], 1.0E-6);
        assertEquals(1.0, length(target[0], target[1], target[2]), 1.0E-6);
    }

    @Test
    void slowVehicleOppositeHitClampsToMinusOne() {
        Delta delta = computeDelta(0.5, 0, 0, -4.5, 0, 0);
        double[] target = apply(delta, -4.5, 0, 0);
        assertEquals(-1.0, target[0], 1.0E-6);
        assertEquals(0.0, target[1], EPS);
        assertEquals(0.0, target[2], EPS);
    }

    @Test
    void repeatedPunchesFromRestNeverExceedOneMetrePerSecond() {
        double x = 0.0;
        double z = 0.0;
        for (int punch = 0; punch < 20; punch++) {
            double postX = x + 4.0;
            double postZ = z + 3.0;
            Delta delta = computeDelta(x, 0.0, z, postX, 0.0, postZ);
            double[] target = apply(delta, postX, 0.0, postZ);
            x = target[0];
            z = target[2];
            assertTrue(length(x, 0.0, z) <= MAX_PUSH_SPEED + 1.0E-6,
                    "punch " + punch + " exceeded 1 m/s: " + x + "," + z);
        }
        assertEquals(0.8, x, 1.0E-6);
        assertEquals(0.6, z, 1.0E-6);
    }

    @Test
    void nanAndInfinityAreSafe() {
        assertTrue(computeDelta(0, 0, 0, Double.NaN, 0, 0).isZero());
        assertTrue(computeDelta(0, 0, 0, Double.POSITIVE_INFINITY, 0, 0).isZero());
        assertTrue(computeDelta(0, 0, 0, 0, Double.NEGATIVE_INFINITY, 0).isZero());
        assertTrue(computeDelta(0, 0, 0, 5, Double.NaN, 0).isZero());
        assertTrue(computeDelta(Double.NaN, 0, 0, 5, 0, 0).isZero());
        assertTrue(computeDelta(Double.POSITIVE_INFINITY, 0, 0, 5, 0, 0).isZero());
        Delta huge = computeDelta(0, 0, 0, Double.MAX_VALUE, 0, 0);
        assertEquals(-Double.MAX_VALUE + 1.0, huge.x(), 1.0E292);
        double[][] inputs = {
                {0, 0, 0, 5, 0, 0},
                {0.5, 0, 0, 0.8, 0, 0},
                {10, 0, 0, 14, 0, 0},
                {Double.NaN, 0, 0, 5, 0, 0},
                {0, 0, 0, Double.POSITIVE_INFINITY, 0, 0},
                {0, 0, 0, Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE}
        };
        for (double[] in : inputs) {
            Delta delta = computeDelta(in[0], in[1], in[2], in[3], in[4], in[5]);
            assertTrue(Double.isFinite(delta.x()), "delta.x must stay finite");
            assertTrue(Double.isFinite(delta.y()), "delta.y must stay finite");
            assertTrue(Double.isFinite(delta.z()), "delta.z must stay finite");
        }
    }

    @Test
    void attackScopeNestsAndRestoresOuterDepth() {
        assertFalse(attackScopeActive(), "scope starts inactive");

        int outer = enterAttackScope();
        assertEquals(0, outer, "outermost scope starts at depth 0");
        assertTrue(attackScopeActive());

        int reentrant = enterAttackScope();
        assertEquals(1, reentrant, "nested scope sees depth 1");
        assertTrue(attackScopeActive());

        int deeplyNested = enterAttackScope();
        assertEquals(2, deeplyNested);
        exitAttackScope(deeplyNested);
        assertTrue(attackScopeActive(), "exiting inner scope must keep outer scope active");
        exitAttackScope(reentrant);
        assertTrue(attackScopeActive(), "exiting nested scope must keep outer scope active");
        exitAttackScope(outer);
        assertFalse(attackScopeActive(), "exiting outer scope must clear the scope");

        // A later scope starts clean again; the ThreadLocal is removed, not left at 0.
        assertEquals(0, enterAttackScope());
        exitAttackScope(0);
        assertFalse(attackScopeActive());
    }

    @Test
    void attackScopeRestoresThroughExceptions() {
        int scope = enterAttackScope();
        try {
            throw new IllegalStateException("boom");
        } catch (IllegalStateException expected) {
            // ignore
        } finally {
            exitAttackScope(scope);
        }
        assertFalse(attackScopeActive());
    }

    @Test
    void runInAttackScopeActivatesScopeAndClearsAfterReturn() {
        boolean[] activeInside = {false};
        runInAttackScope(() -> activeInside[0] = attackScopeActive());
        assertTrue(activeInside[0], "scope must be active inside the helper");
        assertFalse(attackScopeActive(), "scope must be cleared after the helper returns");
    }

    @Test
    void runInAttackScopeRestoresOuterScopeOnException() {
        int outer = enterAttackScope();
        try {
            assertTrue(attackScopeActive());
            IllegalStateException thrown = assertThrows(IllegalStateException.class,
                    () -> runInAttackScope(() -> {
                        assertTrue(attackScopeActive(), "nested helper scope must be active");
                        throw new IllegalStateException("boom");
                    }));
            assertEquals("boom", thrown.getMessage());
            assertTrue(attackScopeActive(), "inner exception must keep the outer scope active");
        } finally {
            exitAttackScope(outer);
        }
        assertFalse(attackScopeActive(), "outer scope cleanup must clear the thread scope");
    }

    @Test
    void runInAttackScopeClearsScopeWhenCalledFromInactiveThread() {
        assertFalse(attackScopeActive());
        assertThrows(IllegalArgumentException.class, () -> runInAttackScope(() -> {
            assertTrue(attackScopeActive());
            throw new IllegalArgumentException("boom");
        }));
        assertFalse(attackScopeActive(), "helper must clear scope even when it started inactive");
    }

    @Test
    void attackScopeIsPerThread() throws Exception {
        int outer = enterAttackScope();
        boolean[] otherThreadActive = {true};
        Thread thread = new Thread(() -> otherThreadActive[0] = attackScopeActive());
        thread.start();
        thread.join();
        assertFalse(otherThreadActive[0], "attack scope must not leak to another thread");
        assertTrue(attackScopeActive(), "outer thread scope stays active");
        exitAttackScope(outer);
        assertFalse(attackScopeActive());
    }

    @Test
    void hugeFiniteDiagonalFromRestClampsToExactUnitDirection() {
        double max = Double.MAX_VALUE;
        double expected = 1.0 / Math.sqrt(2.0);

        Velocity target = computeTarget(0, 0, 0, max, max, 0);
        assertNotNull(target, "finite MAX velocities must still be clamped");
        assertEquals(expected, target.x(), EPS);
        assertEquals(expected, target.y(), EPS);
        assertEquals(0.0, target.z(), EPS);

        Adjustment adjustment = computeAdjustment(0, 0, 0, max, max, 0);
        assertTrue(adjustment.resetPostFirst(), "huge post cannot land accurately with one delta");
        double[] applied = apply(adjustment, max, max, 0);
        assertEquals(expected, applied[0], EPS);
        assertEquals(expected, applied[1], EPS);
        assertEquals(0.0, applied[2], EPS);
        assertEquals(MAX_PUSH_SPEED, length(applied[0], applied[1], applied[2]), EPS);

        Delta delta = computeDelta(0, 0, 0, max, max, 0);
        assertFalse(delta.isZero(), "huge diagonal must never bypass the cap with a zero delta");
        assertTrue(Double.isFinite(delta.x()) && Double.isFinite(delta.y()) && Double.isFinite(delta.z()));
        double[] fromDelta = apply(delta, max, max, 0);
        assertTrue(length(fromDelta[0], fromDelta[1], fromDelta[2]) <= MAX_PUSH_SPEED + EPS,
                "post + delta must land within the cap");
    }

    @Test
    void hugeFiniteThreeDimensionalFromRestClampsToExactUnitDirection() {
        double max = Double.MAX_VALUE;
        double expected = 1.0 / Math.sqrt(3.0);

        Velocity target = computeTarget(0, 0, 0, max, max, max);
        assertNotNull(target);
        assertEquals(expected, target.x(), EPS);
        assertEquals(expected, target.y(), EPS);
        assertEquals(expected, target.z(), EPS);

        Adjustment adjustment = computeAdjustment(0, 0, 0, max, max, max);
        assertTrue(adjustment.resetPostFirst());
        double[] applied = apply(adjustment, max, max, max);
        assertEquals(expected, applied[0], EPS);
        assertEquals(expected, applied[1], EPS);
        assertEquals(expected, applied[2], EPS);
        assertEquals(MAX_PUSH_SPEED, length(applied[0], applied[1], applied[2]), EPS);
    }

    @Test
    void hugeFiniteLateralPostWithSlowYReachesUnitSphereExactly() {
        double postX = 1.0E16;
        double postY = 0.75;
        double expectedX = Math.sqrt(1.0 - 0.75 * 0.75);

        Velocity target = computeTarget(0, 0.75, 0, postX, postY, 0);
        assertNotNull(target);
        assertEquals(expectedX, target.x(), EPS);
        assertEquals(0.75, target.y(), EPS);
        assertEquals(0.0, target.z(), EPS);

        Adjustment adjustment = computeAdjustment(0, 0.75, 0, postX, postY, 0);
        assertTrue(adjustment.resetPostFirst(), "1e16 post needs the reset path to reach exact target");
        double[] applied = apply(adjustment, postX, postY, 0);
        assertEquals(expectedX, applied[0], 0.0,
                "must land exactly on the unit sphere along the attack direction, not at (0, 0.75, 0)");
        assertEquals(postY, applied[1], 0.0);
        assertEquals(0.0, applied[2], 0.0);
    }

    @Test
    void hugeOppositeSignDrivingReversalDoesNotOverflowOrFlip() {
        double max = Double.MAX_VALUE;

        Velocity target = computeTarget(-max, 0, 0, max, 0, 0);
        assertNotNull(target);
        assertEquals(-max, target.x(), 0.0);
        assertEquals(0.0, target.y(), 0.0);
        assertEquals(0.0, target.z(), 0.0);

        Adjustment adjustment = computeAdjustment(-max, 0, 0, max, 0, 0);
        assertTrue(adjustment.resetPostFirst(), "target - post overflows for opposite-sign MAX");
        assertTrue(Double.isFinite(adjustment.x()) && Double.isFinite(adjustment.y())
                && Double.isFinite(adjustment.z()));
        double[] applied = apply(adjustment, max, 0, 0);
        assertEquals(-max, applied[0], 0.0,
                "must brake back to the driving velocity instead of staying flipped to +MAX");
        assertEquals(0.0, applied[1], 0.0);
        assertEquals(0.0, applied[2], 0.0);

        Delta delta = computeDelta(-max, 0, 0, max, 0, 0);
        assertFalse(delta.isZero(), "overflowing target - post must still produce a safe delta");
        assertTrue(Double.isFinite(delta.x()) && Double.isFinite(delta.y()) && Double.isFinite(delta.z()));
    }

    @Test
    void hugeDiagonalTailwindLeavesNoForwardRoundoffBoost() {
        Velocity target = computeTarget(1, 1, 0, 1.0E16, 1.0E16, 0);
        assertNotNull(target, "huge diagonal tailwind must still be clamped");
        assertEquals(1.0, target.x(), EPS, "forward tailwind must not add a roundoff boost");
        assertEquals(1.0, target.y(), EPS, "forward tailwind must not add a roundoff boost");
        assertEquals(0.0, target.z(), 0.0);

        Adjustment adjustment = computeAdjustment(1, 1, 0, 1.0E16, 1.0E16, 0);
        assertTrue(adjustment.resetPostFirst(), "1e16 post cannot land accurately with one delta");
        double[] applied = apply(adjustment, 1.0E16, 1.0E16, 0);
        assertEquals(1.0, applied[0], EPS);
        assertEquals(1.0, applied[1], EPS);
        assertEquals(0.0, applied[2], 0.0);
    }

    @Test
    void hugeCollinearTailwindsNeverBoostForwardSpeed() {
        double[][] cases = {
                {3, 4, 0, 3.0E16, 4.0E16, 0},
                {1, 2, 3, 1.0E16, 2.0E16, 3.0E16}
        };
        for (double[] in : cases) {
            Velocity target = computeTarget(in[0], in[1], in[2], in[3], in[4], in[5]);
            assertNotNull(target, "huge collinear tailwind must still be clamped");
            assertEquals(in[0], target.x(), EPS);
            assertEquals(in[1], target.y(), EPS);
            assertEquals(in[2], target.z(), EPS);
        }
    }

    @Test
    void hugeTailwindWithRealLateralPushCapsOnlyPerpendicularComponent() {
        double lateral = 1.0 / Math.sqrt(2.0);
        double expectedX = 1.0 - lateral;
        double expectedY = 1.0 + lateral;

        Velocity target = computeTarget(1, 1, 0, 1.0E6, 1.0E6 + 50, 0);
        assertNotNull(target);
        assertEquals(expectedX, target.x(), EPS);
        assertEquals(expectedY, target.y(), EPS);
        assertEquals(0.0, target.z(), 0.0);

        Adjustment adjustment = computeAdjustment(1, 1, 0, 1.0E6, 1.0E6 + 50, 0);
        double[] applied = apply(adjustment, 1.0E6, 1.0E6 + 50, 0);
        assertEquals(expectedX, applied[0], EPS);
        assertEquals(expectedY, applied[1], EPS);
        assertEquals(0.0, applied[2], 0.0);
    }

    @Test
    void hugeTailwindWithRealTwoMetrePerSecondLateralPushIsCappedNotDiscarded() {
        Velocity target = computeTarget(10, 0, 0, 1.0E14, 0, 2);
        assertNotNull(target, "real lateral push must not be discarded as roundoff");
        assertEquals(10.0, target.x(), EPS);
        assertEquals(0.0, target.y(), EPS);
        assertEquals(1.0, target.z(), EPS);

        Adjustment adjustment = computeAdjustment(10, 0, 0, 1.0E14, 0, 2);
        double[] applied = apply(adjustment, 1.0E14, 0, 2);
        assertEquals(10.0, applied[0], EPS);
        assertEquals(0.0, applied[1], EPS);
        assertEquals(1.0, applied[2], EPS);
    }

    @Test
    void hugeTailwindWithSubCapLateralPushPreservesTheWholeLateralDelta() {
        Velocity target = computeTarget(10, 0, 0, 1.0E14, 0, 0.5);
        assertNotNull(target, "sub-cap lateral push must not be discarded as roundoff");
        assertEquals(10.0, target.x(), EPS);
        assertEquals(0.0, target.y(), EPS);
        assertEquals(0.5, target.z(), EPS);

        Adjustment adjustment = computeAdjustment(10, 0, 0, 1.0E14, 0, 0.5);
        double[] applied = apply(adjustment, 1.0E14, 0, 0.5);
        assertEquals(10.0, applied[0], EPS);
        assertEquals(0.0, applied[1], EPS);
        assertEquals(0.5, applied[2], EPS);
    }

    @Test
    void hugeLateralPostUsesResetPathToRespectUnitCap() {
        double expectedX = Math.sqrt(1.0 - 0.75 * 0.75);

        Velocity target = computeTarget(0, 0.75, 0, 1.0E10, 0.75, 0);
        assertNotNull(target);
        assertEquals(expectedX, target.x(), EPS);
        assertEquals(0.75, target.y(), EPS);
        assertEquals(0.0, target.z(), 0.0);

        Adjustment adjustment = computeAdjustment(0, 0.75, 0, 1.0E10, 0.75, 0);
        assertTrue(adjustment.resetPostFirst(),
                "single-step would land above the 1 m/s cap for a 1e10 post");
        double[] applied = apply(adjustment, 1.0E10, 0.75, 0);
        assertEquals(expectedX, applied[0], 0.0);
        assertEquals(0.75, applied[1], 0.0);
        assertEquals(0.0, applied[2], 0.0);
        assertTrue(length(applied[0], applied[1], applied[2]) <= MAX_PUSH_SPEED + 1.0E-12D);
    }

    @Test
    void normalVelocitiesUseSingleStepAdjustment() {
        assertSingleStep(0, 0, 0, 5, 0, 0, 1, 0, 0);
        assertSingleStep(10, 0, 0, 10, 0, 10, 10, 0, 1);
        assertSingleStep(0.5, 0, 0, 0.5, 0, 5, 0.5, 0, Math.sqrt(0.75));
        assertSingleStep(10, 0, 0, 15, 0, 0, 10, 0, 0);
        assertSingleStep(10, 0, 0, -10, 0, 0, 9, 0, 0);
        assertSingleStep(0, 0, 0, 3, 4, 12, 3.0 / 13.0, 4.0 / 13.0, 12.0 / 13.0);
        assertSingleStep(0.5, 0, 0, 3, 0, 0, 1, 0, 0);
    }

    @Test
    void computeTargetReturnsNullWhenNoClampOrNonFinite() {
        assertNull(computeTarget(0, 0, 0, 0.5, 0, 0));
        assertNull(computeTarget(0, 0, 0, 1, 0, 0));
        assertNull(computeTarget(10, 0, 0, 9, 0, 0));
        assertNull(computeTarget(10, 0, 0, 10, 0, 0));
        assertNull(computeTarget(0, 0, 0, Double.NaN, 0, 0));
        assertNull(computeTarget(0, 0, 0, Double.POSITIVE_INFINITY, 0, 0));
        assertNull(computeTarget(Double.NaN, 0, 0, 5, 0, 0));
        assertNull(computeTarget(Double.POSITIVE_INFINITY, 0, 0, 5, 0, 0));
        assertTrue(computeAdjustment(0, 0, 0, 0.5, 0, 0).isNoOp());
        assertEquals(Adjustment.NO_OP, computeAdjustment(0, 0, 0, 0.5, 0, 0));
    }
}
