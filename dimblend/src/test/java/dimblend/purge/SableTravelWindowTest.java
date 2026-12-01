package dimblend.purge;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SableTravelWindowTest {
    @Test
    void anyOnlineCenterCanProtectThePoseOrTheBoundsAtTheInclusiveEdge() {
        var window = new SableTravelWindow(new int[]{-100, 100}, 10);
        assertTrue(window.intersects(-110, -114, -111));
        assertTrue(window.intersects(120, 110, 122));
        assertTrue(window.intersects(120, 80, 130));
        assertFalse(window.intersects(120, 111, 125));
        assertFalse(window.intersects(0, -89, 89));
    }

    @Test
    void noOnlineCentersProtectsAllPositions() {
        assertTrue(new SableTravelWindow(new int[0], 10).intersects(120, 111, 125));
    }
}
