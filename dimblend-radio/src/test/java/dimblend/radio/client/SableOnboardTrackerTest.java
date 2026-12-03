package dimblend.radio.client;

import java.util.UUID;

import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import dev.ryanhcode.sable.companion.math.BoundingBox3dc;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * 保持窗口与包围盒：跳跃/落地空窗不释放、第 20 tick 仍保持、第 21 tick 或越界立即清、
 * 换车即切、死亡/旁观即清，以及盒顶 1.5 格余量与横向/盒下边缘。
 */
class SableOnboardTrackerTest {
    private static final UUID CAR_A = new UUID(0, 1);
    private static final UUID CAR_B = new UUID(0, 2);
    /** 一节车厢的世界扫掠盒：XZ 投影 [-1,5]×[-1,9]，y ∈ [64,68]。 */
    private static final BoundingBox3dc CAR_BOX = new BoundingBox3d(-1, 64, -1, 5, 68, 9);

    private static Vec3 feet(double x, double y, double z) {
        return new Vec3(x, y, z);
    }

    @Test
    void aRealObservationIsAdoptedAtOnce() {
        var state = SableOnboardTracker.observe(SableOnboardTracker.State.EMPTY, 100, CAR_A, false, true);
        assertEquals(CAR_A, state.id());
        assertEquals(100, state.lastSeenTick());
    }

    @Test
    void switchingCarsAdoptsTheNewOneImmediatelyEvenInsideTheHoldWindow() {
        var carA = new SableOnboardTracker.State(CAR_A, 100);
        var carB = SableOnboardTracker.observe(carA, 101, CAR_B, true, true);
        assertEquals(CAR_B, carB.id());
        assertEquals(101, carB.lastSeenTick());
    }

    @Test
    void aJumpKeepsTheCarForTwentyTicksButNotTheTwentyFirst() {
        var car = new SableOnboardTracker.State(CAR_A, 100);
        for (long tick = 101; tick <= 100 + SableOnboardTracker.HOLD_TICKS; tick++) {
            // 同一个 prev 一直传回：保持期间不续期。
            assertSame(car, SableOnboardTracker.observe(car, tick, null, true, true), "tick " + tick);
            assertEquals(100, car.lastSeenTick());
        }
        assertSame(SableOnboardTracker.State.EMPTY,
                SableOnboardTracker.observe(car, 100 + SableOnboardTracker.HOLD_TICKS + 1, null, true, true));
    }

    @Test
    void leavingTheBoxClearsAtOnceEvenInsideTheWindow() {
        var car = new SableOnboardTracker.State(CAR_A, 100);
        assertEquals(SableOnboardTracker.State.EMPTY,
                SableOnboardTracker.observe(car, 101, null, false, true), "sideways or below the floor");
    }

    @Test
    void deathSpectatingOrReconnectClearsImmediatelyEvenWithARealObservation() {
        var car = new SableOnboardTracker.State(CAR_A, 100);
        assertEquals(SableOnboardTracker.State.EMPTY,
                SableOnboardTracker.observe(car, 101, CAR_A, true, false));
        // 重连/换客户端对象时 RadioController 先清空 State，再以 eligible=false 走一轮：旧车带不回来。
        assertEquals(SableOnboardTracker.State.EMPTY,
                SableOnboardTracker.observe(SableOnboardTracker.State.EMPTY, 100, null, false, false));
    }

    @Test
    void noPreviousCarNeverComesBackFromNullObservations() {
        assertEquals(SableOnboardTracker.State.EMPTY,
                SableOnboardTracker.observe(SableOnboardTracker.State.EMPTY, 100, null, true, true));
        assertEquals(SableOnboardTracker.State.EMPTY,
                SableOnboardTracker.observe(null, 100, null, true, true));
    }

    @Test
    void feetOnTheFloorAndRoofAreInside() {
        assertTrue(SableOnboardTracker.insideBounds(CAR_BOX, feet(2, 64, 4)), "standing on the deck");
        assertTrue(SableOnboardTracker.insideBounds(CAR_BOX, feet(2, 68, 4)), "standing on the roof");
        assertTrue(SableOnboardTracker.insideBounds(CAR_BOX, feet(-1, 64, -1)), "edge is inclusive");
    }

    @Test
    void aJumpAboveTheRoofStaysInsideUntilTheMarginRunsOut() {
        assertTrue(SableOnboardTracker.insideBounds(CAR_BOX, feet(2, 69.49, 4)), "inside the 1.5 margin");
        assertFalse(SableOnboardTracker.insideBounds(CAR_BOX, feet(2, 69.51, 4)), "above the 1.5 margin");
    }

    @Test
    void sidewaysOrBelowTheFloorLeavesAtOnce() {
        assertFalse(SableOnboardTracker.insideBounds(CAR_BOX, feet(5.01, 66, 4)), "beside the car");
        assertFalse(SableOnboardTracker.insideBounds(CAR_BOX, feet(2, 66, 9.01)), "past the end");
        assertFalse(SableOnboardTracker.insideBounds(CAR_BOX, feet(2, 63.99, 4)), "under the car");
        assertFalse(SableOnboardTracker.insideBounds(null, feet(2, 66, 4)), "missing sub-level box");
    }
}
