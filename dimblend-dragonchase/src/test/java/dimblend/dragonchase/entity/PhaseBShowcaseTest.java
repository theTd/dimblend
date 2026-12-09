package dimblend.dragonchase.entity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class PhaseBShowcaseTest {
    @Test
    void poseRisesBeforeEightShotsAndReturnsInSixSeconds() {
        List<Integer> shots = new ArrayList<>();
        float previous = 0.0F;
        for (int tick = 0; tick <= PhaseBShowcase.DURATION_TICKS; tick++) {
            float pitch = PhaseBShowcase.headUp(tick);
            assertTrue(tick <= 104 ? pitch >= previous : pitch <= previous);
            if (PhaseBShowcase.shotIndex(tick) >= 0) {
                assertEquals(1.0F, pitch);
                shots.add(tick);
            }
            previous = pitch;
        }
        assertEquals(List.of(80, 83, 86, 89, 92, 95, 98, 101), shots);
        assertEquals(0.0F, previous);
        assertEquals(120, PhaseBShowcase.DURATION_TICKS);
    }

    @Test
    void retreatReachesTheLiveStationWithoutResidualOffset() {
        Vec3 offset = new Vec3(90, 32, -15);
        Vec3 velocity = new Vec3(2, 0.2, -1);
        assertEquals(offset, PhaseBShowcase.retreatOffset(offset, velocity, 0));
        assertEquals(0.0D, PhaseBShowcase.retreatOffset(offset, velocity, 60).lengthSqr());
        assertTrue(PhaseBShowcase.retreatOffset(offset, velocity, 59).length() < 0.2D);
    }

    @Test
    void rendererYFlipMakesNegativeModelPitchPointTheMouthUp() {
        for (int part = 0; part < 5; part++) {
            float degrees = PhaseBShowcase.headPartOffset(part) * 7.5F;
            assertEquals(-18.0F * (part + 1), degrees, 0.001F);
            assertTrue(-Math.sin(Math.toRadians(degrees)) > 0.0D);
        }
        assertEquals(-90.0F, PhaseBShowcase.headPartOffset(6) * 7.5F, 0.001F);
        assertEquals(0.0F, PhaseBShowcase.headPartOffset(5));
    }
}
