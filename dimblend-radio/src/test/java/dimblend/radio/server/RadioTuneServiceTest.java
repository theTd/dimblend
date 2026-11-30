package dimblend.radio.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class RadioTuneServiceTest {
    @Test
    void sessionBindsPlayerDimensionAndPositionAndExpiresAtTtl() {
        var sessions = new RadioTuneSessions();
        var player = UUID.randomUUID();
        var pos = new BlockPos(3, 4, 5);
        int opened = 300;
        sessions.open(player, Level.OVERWORLD, pos, opened, 20);
        assertNull(sessions.get(UUID.randomUUID(), Level.OVERWORLD, pos, opened));
        assertNull(sessions.get(player, Level.NETHER, pos, opened));
        assertNull(sessions.get(player, Level.OVERWORLD, pos.above(), opened));
        int expires = opened + RadioTuneSessions.SESSION_TTL_TICKS;
        var session = sessions.get(player, Level.OVERWORLD, pos, expires - 1);
        assertNotNull(session);
        sessions.updateVolume(player, session, 30);
        assertEquals(30, sessions.get(player, Level.OVERWORLD, pos, expires - 1).volume());
        assertNull(sessions.get(player, Level.OVERWORLD, pos, expires));
        sessions.close(player);
        assertNull(sessions.get(player, Level.OVERWORLD, pos, opened));
    }

    @Test
    void requestsAreThrottledIndividuallyAndLogoutClearsState() {
        var sessions = new RadioTuneSessions();
        var player = UUID.randomUUID();
        int interval = RadioTuneSessions.REQUEST_INTERVAL_TICKS;
        assertTrue(sessions.acceptRequest(player, 0));
        assertFalse(sessions.acceptRequest(player, interval - 1));
        assertTrue(sessions.acceptRequest(UUID.randomUUID(), interval - 1));
        assertTrue(sessions.acceptRequest(player, interval));
        sessions.open(player, Level.OVERWORLD, BlockPos.ZERO, interval, 0);
        sessions.remove(player);
        assertNull(sessions.get(player, Level.OVERWORLD, BlockPos.ZERO, interval));
        assertTrue(sessions.acceptRequest(player, interval));
    }

    @Test
    void reachUsesProjectedCenterAndSkipsLookupForUnloadedPositions() {
        var eye = new Vec3(10, 70, 30);
        assertFalse(RadioTuneService.canReach(false, eye, () -> fail("unloaded target was projected")));
        assertTrue(RadioTuneService.canReach(true, eye, () -> eye.add(0, 0, 16)));
        assertFalse(RadioTuneService.canReach(true, eye, () -> eye.add(12, 0, 12)));
        assertFalse(RadioTuneService.canReach(true, eye, () -> eye.add(0, 16.001, 0)));
    }

    @Test
    void globalEditsRequireOnlyOperatorWhileBlockEditsAlsoRequireSession() {
        assertTrue(RadioTuneService.mayEdit(true, false, false));
        assertFalse(RadioTuneService.mayEdit(false, false, true));
        assertFalse(RadioTuneService.mayEdit(false, true, true));
        assertFalse(RadioTuneService.mayEdit(true, true, false));
        assertTrue(RadioTuneService.mayEdit(true, true, true));
    }
}
