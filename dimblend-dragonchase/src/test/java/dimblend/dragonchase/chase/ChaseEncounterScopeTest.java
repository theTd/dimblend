package dimblend.dragonchase.chase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.api.BandTrainMarker;
import dimblend.dragonchase.music.ChaseMusicPhase;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ChaseEncounterScopeTest {
    private final UUID target = UUID.randomUUID();
    private final ChaseEncounterScope scope = ChaseEncounterScope.around(10_100, 10_200, 10_400, 10_450,
            512, Set.of(target));

    @Test
    void sendsTheBandFiveMarkerAndMusicOnlyToTheEncounter() {
        var bandFive = player(10_150, true, true, false, target);
        var bandOne = player(2_100, true, true, false, null);
        var red = new BandTrainMarker.Marker(10_400, true);
        var marker = new BandTrainMarker.ScopedMarker(red, scope.minX(), scope.maxX(),
                scope.participants(List.of(bandFive, bandOne)));
        var active = new ChaseMusicAudience.State(ChaseMusicPhase.PHASE_A, 2);

        assertTrue(marker.appliesTo(bandFive.id(), bandFive.x()));
        assertFalse(marker.appliesTo(bandOne.id(), bandOne.x()));
        assertEquals(active, active.within(scope.includes(bandFive)));
        assertEquals(ChaseMusicAudience.State.NONE, active.within(scope.includes(bandOne)));
    }

    @Test
    void scopeIncludesBothEdgesAndTracksRidersBeyondTheSpan() {
        assertEquals(9_588, scope.minX());
        assertEquals(10_962, scope.maxX());
        assertTrue(scope.includes(player(scope.minX(), true, true, false, null)));
        assertTrue(scope.includes(player(scope.maxX(), true, true, false, null)));
        assertTrue(scope.includes(player(scope.maxX() + 1, true, true, false, target)));
        assertFalse(scope.includes(player(scope.maxX() + 1, true, true, false, UUID.randomUUID())));
        assertFalse(scope.includes(player(10_150, false, true, false, target)));
    }

    @Test
    void floorWaitsForNearbyLivingCrewAndIgnoresOtherBandsAndDimensions() {
        var aboard = player(10_150, true, true, false, target);
        var distant = player(2_100, true, true, false, null);
        var overworld = player(10_150, false, true, false, null);
        var dead = player(10_150, true, false, false, target);
        var spectator = player(10_150, true, true, true, null);
        var onFoot = player(10_150, true, true, false, null);
        var otherTrain = player(10_150, true, true, false, UUID.randomUUID());

        assertTrue(scope.allEncounterCrewOnSable(List.of(aboard, distant, overworld, dead, spectator)));
        assertFalse(scope.allEncounterCrewOnSable(List.of(aboard, onFoot)));
        assertTrue(scope.allEncounterCrewOnSable(List.of(aboard, otherTrain)));
        assertFalse(scope.allEncounterCrewOnSable(List.of(distant, overworld, dead, spectator)));
        assertFalse(scope.allEncounterCrewOnSable(List.of()));
    }

    @Test
    void targetConsistIsGovernedOnlyBeforeVictoryAndWhileCrewIsAboard() {
        var aboard = player(10_150, true, true, false, target);
        var onFoot = player(10_160, true, true, false, null);

        assertTrue(ChaseDirector.targetFloorApplies(
                DragonChaseSavedData.Phase.WAITING, Long.MIN_VALUE, scope, List.of(aboard)));
        assertTrue(ChaseDirector.targetFloorApplies(
                DragonChaseSavedData.Phase.ACTIVE, Long.MIN_VALUE, scope, List.of(aboard)));
        assertFalse(ChaseDirector.targetFloorApplies(
                DragonChaseSavedData.Phase.ACTIVE, Long.MIN_VALUE, scope, List.of(aboard, onFoot)));
        assertFalse(ChaseDirector.targetFloorApplies(
                DragonChaseSavedData.Phase.WON, Long.MIN_VALUE, scope, List.of(aboard)));
    }

    private static ChaseEncounterScope.Player player(double x, boolean rotating, boolean alive, boolean spectator,
            UUID ridingCar) {
        return new ChaseEncounterScope.Player(UUID.randomUUID(), x, rotating, alive, spectator, ridingCar);
    }
}
