package dimblend.experience.compat.simurail;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.DoubleStream;

import org.junit.jupiter.api.Test;

/** Coupler topology, carriage occupancy, and the emergency-brake signal-change reset. */
class TrainDeadmanMathTest {

    private static List<TrainDeadmanMath.Probe> probes(double... speeds) {
        return DoubleStream.of(speeds).mapToObj(TrainDeadmanMath.Probe::new).toList();
    }

    private static UUID id(int n) {
        return new UUID(0, n);
    }

    private static TrainDeadmanMath.Carriage carriage(int id, List<Integer> partners,
                                                       double... speeds) {
        return new TrainDeadmanMath.Carriage(id(id), partners.stream().map(TrainDeadmanMathTest::id).toList(),
                probes(speeds));
    }

    @Test
    void livingPlayerOnLocomotiveOrUnpoweredTrailerAttendsTheWholeConsist() {
        var groups = TrainDeadmanMath.cluster(List.of(
                carriage(1, List.of(2), 10),
                carriage(2, List.of(3), 3),
                carriage(3, List.of())));
        assertEquals(1, groups.size());
        var train = groups.getFirst();
        assertEquals(List.of(id(1), id(2), id(3)), train.carriageIds());
        assertTrue(TrainDeadmanMath.hasFast(train.bogeys()));
        assertFalse(TrainDeadmanMath.isUnattended(train, Set.of(id(1))));
        assertFalse(TrainDeadmanMath.isUnattended(train, Set.of(id(3))));
    }

    @Test
    void parallelParkedTrainCannotAttendDepartingTrain() {
        var groups = TrainDeadmanMath.cluster(List.of(
                carriage(1, List.of(), 0),
                carriage(2, List.of(3), 10),
                carriage(3, List.of(), 10)));
        assertEquals(2, groups.size());
        var moving = groups.stream().filter(consist -> TrainDeadmanMath.hasFast(consist.bogeys())).findFirst().orElseThrow();
        assertTrue(TrainDeadmanMath.isUnattended(moving, Set.of(id(1))));
    }

    @Test
    void sameCarriageBogeysStayTogetherWithoutCouplers() {
        var groups = TrainDeadmanMath.cluster(List.of(
                carriage(1, List.of(), 10, 3.9)));
        assertEquals(1, groups.size());
        assertEquals(2, groups.getFirst().bogeys().size());
        assertTrue(TrainDeadmanMath.hasFast(groups.getFirst().bogeys()));
    }

    @Test
    void carriageWithoutBogeysStillConnectsBothEnds() {
        var groups = TrainDeadmanMath.cluster(List.of(
                carriage(1, List.of(2), 10),
                carriage(2, List.of(3)),
                carriage(3, List.of(), 10)));
        assertEquals(1, groups.size());
        assertEquals(2, groups.getFirst().bogeys().size());
        var withoutBridge = TrainDeadmanMath.cluster(List.of(
                carriage(1, List.of(2), 10),
                carriage(3, List.of(), 10)));
        assertEquals(2, withoutBridge.size());
        assertTrue(withoutBridge.stream().allMatch(group -> group.bogeys().size() == 1));
    }

    @Test
    void missingPartnerAndUncoupledCarriageStaySeparate() {
        var groups = TrainDeadmanMath.cluster(List.of(
                carriage(1, List.of(99), 10),
                carriage(2, List.of(), 10)));
        assertEquals(2, groups.size());
    }

    @Test
    void playerOnThePlatformContributesNoCarriageOccupancy() {
        var consists = TrainDeadmanMath.cluster(List.of(carriage(1, List.of(), 10)));
        // A player with no Sable attachment contributes no ID, even beside the bogey.
        assertEquals(Set.of(id(1)), TrainDeadmanMath.updateLatches(Set.of(), consists, Set.of(),
                consist -> TrainDeadmanMath.isUnattended(consist, Set.of())));
    }

    @Test
    void deadAndSpectatorPlayersCannotAttend() {
        assertTrue(TrainDeadmanMath.canAttend(true, false));
        assertFalse(TrainDeadmanMath.canAttend(false, false));
        assertFalse(TrainDeadmanMath.canAttend(true, true));
        assertFalse(TrainDeadmanMath.canAttend(false, true));
    }

    @Test
    void slowStationaryAndEmptyConsistsCannotTriggerBrake() {
        var consists = TrainDeadmanMath.cluster(List.of(
                carriage(1, List.of(), 4.0, 3.9),
                carriage(2, List.of(), 0),
                carriage(3, List.of())));
        assertTrue(consists.stream().noneMatch(group -> TrainDeadmanMath.isUnattended(group, Set.of())));
        assertEquals(List.of(), TrainDeadmanMath.cluster(List.of()));
    }

    @Test
    void anyRawSignalLevelChangeCountsButFirstObservationDoesNot() {
        for (int current = 0; current <= 15; current++) {
            assertFalse(TrainDeadmanMath.signalChanged(null, current));
            for (int previous = 0; previous <= 15; previous++) {
                assertEquals(previous != current, TrainDeadmanMath.signalChanged(previous, current));
            }
        }
    }

    @Test
    void anyBogieSignalChangeReleasesAllConnectedCarriagesEvenIfStillUnattended() {
        var consists = TrainDeadmanMath.cluster(List.of(
                carriage(1, List.of(2), 10),
                carriage(2, List.of(3)),
                carriage(3, List.of(), 10)));
        for (int changedCarriage = 1; changedCarriage <= 3; changedCarriage++) {
            var next = TrainDeadmanMath.updateLatches(Set.of(id(1), id(2), id(3)), consists,
                    Set.of(id(changedCarriage)), group -> TrainDeadmanMath.isUnattended(group, Set.of()));
            assertEquals(Set.of(), next);
        }
    }

    @Test
    void releasingOneTrainDoesNotReleaseAnotherTrain() {
        var consists = TrainDeadmanMath.cluster(List.of(
                carriage(1, List.of(2)), carriage(2, List.of()),
                carriage(3, List.of(4)), carriage(4, List.of())));
        var next = TrainDeadmanMath.updateLatches(Set.of(id(1), id(2), id(3), id(4)), consists,
                Set.of(id(2)), group -> false);
        assertEquals(Set.of(id(3), id(4)), next);
    }

    @Test
    void signalOnUnlatchedTrainCannotReleaseLatchedNeighbor() {
        var consists = TrainDeadmanMath.cluster(List.of(carriage(1, List.of()), carriage(2, List.of())));
        assertEquals(Set.of(id(2)), TrainDeadmanMath.updateLatches(Set.of(id(2)), consists,
                Set.of(id(1)), group -> false));
    }

    @Test
    void signalChangeAlsoPreventsNewLatchForThatUpdateWhileAnotherTrainCanLatch() {
        var consists = TrainDeadmanMath.cluster(List.of(carriage(1, List.of(2)), carriage(2, List.of()),
                carriage(3, List.of())));
        assertEquals(Set.of(id(3)), TrainDeadmanMath.updateLatches(Set.of(), consists,
                Set.of(id(2)), group -> true));
    }

    @Test
    void latchFollowsNewConnectionsAndResetUsesCurrentConsist() {
        var joined = TrainDeadmanMath.cluster(List.of(carriage(1, List.of(2)), carriage(2, List.of())));
        assertEquals(Set.of(id(1), id(2)), TrainDeadmanMath.updateLatches(Set.of(id(1)), joined,
                Set.of(), group -> false));
        assertEquals(Set.of(), TrainDeadmanMath.updateLatches(Set.of(id(1)), joined,
                Set.of(id(2)), group -> false));
    }

    @Test
    void afterUncouplingOnlyTheChangedConsistReleases() {
        var split = TrainDeadmanMath.cluster(List.of(carriage(1, List.of()), carriage(2, List.of())));
        assertEquals(Set.of(id(2)), TrainDeadmanMath.updateLatches(Set.of(id(1), id(2)), split,
                Set.of(id(1)), group -> false));
    }

    @Test
    void unattendedDetectionLatchesOnlyTheOffendingConsistAndRetainsExistingLatch() {
        var consists = TrainDeadmanMath.cluster(List.of(carriage(1, List.of(2)), carriage(2, List.of()),
                carriage(3, List.of()), carriage(4, List.of())));
        var next = TrainDeadmanMath.updateLatches(Set.of(id(3)), consists, Set.of(),
                group -> group.carriageIds().contains(id(1)));
        assertEquals(Set.of(id(1), id(2), id(3)), next);
    }

    @Test
    void temporarilyMissingCarriageRetainsLatchUntilItReturns() {
        assertEquals(Set.of(id(1)), TrainDeadmanMath.updateLatches(Set.of(id(1)), List.of(),
                Set.of(), group -> false));
    }

    @Test
    void aRewardWagonContributesNoBogeyToTheUnattendedCheck() {
        // 2026-11-04：奖励车厢的车架不参与玩家掉落检测。一个自己会跑的马达板车，若把它的车架
        // 算进来，就等于「编组在动 + 无人在车上」，锁存会当场把它刹死。
        List<TrainDeadmanMath.Probe> fast = probes(12.0);
        assertEquals(List.of(), TrainDeadmanMath.crewProbes(fast, true),
                "奖励车厢的转向架不参与速度判定");
        assertEquals(fast, TrainDeadmanMath.crewProbes(fast, false),
                "普通车厢的车架照旧参与");
        var consist = TrainDeadmanMath.cluster(List.of(
                new TrainDeadmanMath.Carriage(id(1), List.of(),
                        TrainDeadmanMath.crewProbes(fast, true))));
        assertFalse(TrainDeadmanMath.hasFast(consist.get(0).bogeys()),
                "只剩自己的奖励车厢不算「在动」");
    }

    @Test
    void occupancyOnlyPreventsNewLatchesOnItsOwnConsist() {
        var consists = TrainDeadmanMath.cluster(List.of(
                carriage(1, List.of(2), 8),
                carriage(2, List.of(1), 0),
                carriage(5, List.of(6), 8),
                carriage(6, List.of(5), 0)));
        Set<UUID> occupiedCarriages = Set.of(id(2));
        Set<UUID> latched = TrainDeadmanMath.updateLatches(Set.of(), consists, Set.of(),
                consist -> TrainDeadmanMath.isUnattended(consist, occupiedCarriages));
        assertEquals(Set.of(id(5), id(6)), latched);

        Set<UUID> bothOccupied = Set.of(id(2), id(6));
        assertEquals(Set.of(), TrainDeadmanMath.updateLatches(Set.of(), consists, Set.of(),
                consist -> TrainDeadmanMath.isUnattended(consist, bothOccupied)));
        assertEquals(latched, TrainDeadmanMath.updateLatches(latched, consists, Set.of(),
                consist -> TrainDeadmanMath.isUnattended(consist, bothOccupied)));
    }
}
