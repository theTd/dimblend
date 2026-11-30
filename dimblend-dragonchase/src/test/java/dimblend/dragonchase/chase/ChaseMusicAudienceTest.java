package dimblend.dragonchase.chase;

import static dimblend.dragonchase.chase.ChaseMusicAudience.State.NONE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.dragonchase.music.ChaseMusicPhase;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ChaseMusicAudienceTest {
    private final ChaseMusicAudience audience = new ChaseMusicAudience();
    private final ChaseMusicAudience.State active = new ChaseMusicAudience.State(ChaseMusicPhase.PHASE_B, 3);
    private final UUID id = UUID.randomUUID();

    @Test
    void enteringAndLeavingSendTransitionsWithNoDuplicatePackets() {
        var scope = ChaseEncounterScope.around(10_100, 10_100, 10_400, 10_400, 512, Set.of());
        var outside = new ChaseEncounterScope.Player(id, scope.minX() - 1, true, true, false, null);
        var inside = new ChaseEncounterScope.Player(id, scope.minX(), true, true, false, null);
        assertTrue(audience.update(id, active.within(scope.includes(outside))));
        assertEquals(NONE, audience.previous(id));
        assertTrue(audience.update(id, active.within(scope.includes(inside))));
        assertEquals(active, audience.previous(id));
        assertFalse(audience.update(id, active.within(scope.includes(inside))));
        assertTrue(audience.update(id, active.within(scope.includes(outside))));
        assertEquals(NONE, audience.previous(id));
        assertTrue(audience.update(id, active.within(scope.includes(inside))));
    }

    @Test
    void logoutForgetsPreviousConnectionAndStopResetsOnlyAudiblePlayers() {
        UUID silent = UUID.randomUUID();
        audience.update(silent, NONE);
        audience.update(id, active);
        audience.forget(id);
        assertNull(audience.previous(id));
        assertTrue(audience.update(id, active));
        Map<UUID, ChaseMusicAudience.State> resets = new HashMap<>();
        audience.drain(resets::put);
        assertEquals(Map.of(id, NONE), resets);
        assertNull(audience.previous(id));
        assertNull(audience.previous(silent));
        assertTrue(audience.update(id, active));
        audience.clear();
        assertNull(audience.previous(id));
    }
}
