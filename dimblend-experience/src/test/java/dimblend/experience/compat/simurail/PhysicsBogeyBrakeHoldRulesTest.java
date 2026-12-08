package dimblend.experience.compat.simurail;

import static dimblend.experience.compat.simurail.PhysicsBogeyBrakeHoldRules.limitBrakeForce;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PhysicsBogeyBrakeHoldRulesTest {
    // 20 m/s² native full braking on a 100 kg body with the full mass at the contact.
    private static final double FORCE = 2000.0;
    private static final double INVERSE_MASS = 0.01;
    private static final double TICK = 0.05;

    @Test
    void brakingIsLimitedOnlyByTheRemainingForwardMomentum() {
        assertEquals(FORCE, limitBrakeForce(FORCE, 1, INVERSE_MASS, TICK, 0.5, 0));
        assertEquals(FORCE, limitBrakeForce(FORCE, 1, INVERSE_MASS, TICK, 15, 1));
        assertEquals(FORCE / 2, limitBrakeForce(FORCE, 1, INVERSE_MASS, TICK, 1.5, 1));
        assertEquals(FORCE / 4, limitBrakeForce(FORCE / 4, 1, INVERSE_MASS, TICK, 1.5, 1));
        assertEquals(0.0, limitBrakeForce(FORCE, 1, INVERSE_MASS, TICK, 1, 1));
        assertEquals(0.0, limitBrakeForce(FORCE, 1, INVERSE_MASS, TICK, 0.5, 1));
        assertEquals(0.0, limitBrakeForce(FORCE, 1, INVERSE_MASS, TICK, 2, 2));
    }

    @Test
    void brakeProjectionHandlesCurvesOppositeAxleOrientationAndMovingContacts() {
        assertEquals(-FORCE / 2, limitBrakeForce(-FORCE, -0.5, INVERSE_MASS, TICK, 1.25, 1));
        assertEquals(FORCE, limitBrakeForce(FORCE, 0, INVERSE_MASS, TICK, 1, 1));
        assertEquals(-FORCE, limitBrakeForce(-FORCE, 1, INVERSE_MASS, TICK, 0.5, 1));
    }

    @Test
    void successiveAxlesAndSubstepsBrakeDownToTheFloorAndReleaseAfterTheCrossing() {
        for (int substeps : new int[]{1, 4}) {
            for (double strength : new double[]{1.0, 1.0 / 15.0}) {
                double dt = TICK / substeps;
                double vx = 15.25;
                for (int step = 0; step < 200 * substeps; step++) {
                    for (int axle = 0; axle < 4; axle++) {
                        double force = limitBrakeForce(FORCE * strength, 1, INVERSE_MASS, dt, vx, 1);
                        vx -= force * dt * INVERSE_MASS;
                        assertTrue(vx >= 1.0);
                    }
                }
                assertEquals(1.0, vx);
                assertEquals(0.0, vx - limitBrakeForce(FORCE, 1, INVERSE_MASS, TICK, vx, 0) * TICK * INVERSE_MASS);
            }
        }
    }
}
