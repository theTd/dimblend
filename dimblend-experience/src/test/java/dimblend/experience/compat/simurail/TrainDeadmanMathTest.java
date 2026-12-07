package dimblend.experience.compat.simurail;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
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

    @Test
    void graceWindowEndsExactlyOnTheConfiguredSecond() {
        assertEquals(0L, TrainDeadmanMath.graceTicks(0.0D));
        assertEquals(150L, TrainDeadmanMath.graceTicks(7.5D));
        assertEquals(160L, TrainDeadmanMath.graceTicks(8.0D));
        assertEquals(600L, TrainDeadmanMath.graceTicks(30.0D));
        assertEquals(0L, TrainDeadmanMath.graceTicks(-1.0D), "a negative value must never mean 'already elapsed'");

        var consist = oneFastCarriage();
        Map<UUID, Long> since = new HashMap<>();
        assertFalse(TrainDeadmanMath.advanceGrace(since, consist, true, false, false, 100, 160),
                "the streak starts silently");
        assertFalse(TrainDeadmanMath.advanceGrace(since, consist, true, false, false, 100 + 150, 160),
                "150 ticks (7.5 s) is still inside the 8 s window");
        assertTrue(TrainDeadmanMath.advanceGrace(since, consist, true, false, false, 100 + 160, 160),
                "160 ticks (8.0 s) latches");
        assertTrue(since.isEmpty(), "the latch takes over, so the timers start over after any release");
    }

    @Test
    void zeroGraceLatchesOnTheVeryFirstScan() {
        var consist = oneFastCarriage();
        Map<UUID, Long> since = new HashMap<>();
        assertTrue(TrainDeadmanMath.advanceGrace(since, consist, true, false, false, 0, 0),
                "grace 0 keeps the old 'brake immediately' behaviour");
        assertTrue(since.isEmpty());
    }

    @Test
    void boardingAgainRestartsTheWholeEightSecondWindow() {
        var consist = oneFastCarriage();
        Map<UUID, Long> since = new HashMap<>();
        assertFalse(TrainDeadmanMath.advanceGrace(since, consist, true, false, false, 0, 160));
        assertFalse(TrainDeadmanMath.advanceGrace(since, consist, true, false, false, 100, 160));
        // 第 7 秒有人上车：计时清零
        assertFalse(TrainDeadmanMath.advanceGrace(since, consist, false, false, false, 140, 160));
        assertTrue(since.isEmpty(), "getting back on board drops the streak");
        assertFalse(TrainDeadmanMath.advanceGrace(since, consist, true, false, false, 140, 160));
        assertFalse(TrainDeadmanMath.advanceGrace(since, consist, true, false, false, 140 + 159, 160),
                "a fresh 8 s window starts when the player leaves again");
        assertTrue(TrainDeadmanMath.advanceGrace(since, consist, true, false, false, 140 + 160, 160));
    }

    @Test
    void slowingToTheSpeedGateAndAnyRedstoneChangeBothClearTheTimers() {
        var fast = twoCarriageConsist(10);
        var slow = twoCarriageConsist(4.0);
        Map<UUID, Long> since = new HashMap<>();
        assertFalse(TrainDeadmanMath.advanceGrace(since, fast, true, false, false, 0, 160));
        assertFalse(TrainDeadmanMath.advanceGrace(since, fast, true, false, false, 100, 160));
        assertEquals(Set.of(id(1), id(2)), since.keySet());

        // 编组降到 ≤4 m/s：清零，之后重新加速也要重新计满 8 秒
        assertFalse(TrainDeadmanMath.advanceGrace(since, slow, false, false, false, 140, 160));
        assertTrue(since.isEmpty(), "4.0 m/s is not 'moving' and must drop the whole group");
        assertFalse(TrainDeadmanMath.advanceGrace(since, fast, true, false, false, 140, 160));

        // 任意车架红石等级变化：同样清零
        assertFalse(TrainDeadmanMath.advanceGrace(since, fast, true, false, false, 200, 160));
        assertEquals(Set.of(id(1), id(2)), since.keySet());
        assertFalse(TrainDeadmanMath.advanceGrace(since, fast, true, true, false, 200, 160));
        assertTrue(since.isEmpty());
    }

    @Test
    void mergingInAnAttendedCarriageRestartsTheGroupInsteadOfBrakingIt() {
        // 车 1 已无人值守 200 tick，车 2 刚联挂进来（此前有人值守）：Math.max ⇒ 整组按现在重新计时，
        // 不能用 Math.min——那会让一台长期无人的车厢把刚挂上的有值守车厢直接刹死。
        var merged = TrainDeadmanMath.cluster(List.of(
                carriage(1, List.of(2), 10),
                carriage(2, List.of(1), 10)));
        Map<UUID, Long> since = new HashMap<>();
        since.put(id(1), 0L);
        assertFalse(TrainDeadmanMath.advanceGrace(since, merged.getFirst(), true, false, false, 200, 160),
                "the freshly coupled carriage must not be braked the second it is hooked on");
        assertEquals(200L, since.get(id(1)));
        assertEquals(200L, since.get(id(2)), "the whole group shares the latest start tick");
        assertFalse(TrainDeadmanMath.advanceGrace(since, merged.getFirst(), true, false, false, 359, 160));
        assertTrue(TrainDeadmanMath.advanceGrace(since, merged.getFirst(), true, false, false, 360, 160));
    }

    @Test
    void anExistingLatchIsNeverReopenedByTheGraceWindow() {
        var consist = oneFastCarriage();
        Map<UUID, Long> since = new HashMap<>();
        assertFalse(TrainDeadmanMath.advanceGrace(since, consist, true, false, true, 0, 160),
                "an latched consist never starts a grace streak");
        assertTrue(since.isEmpty());
        assertEquals(Set.of(id(1)), TrainDeadmanMath.updateLatches(Set.of(id(1)),
                List.of(consist), Set.of(), group -> false),
                "the old rule stands: only a redstone change (or uncoupling) releases a latch");
    }

    @Test
    void clearGraceDropsEveryCarriageOfTheConsistOnly() {
        var consist = twoCarriageConsist(10);
        Map<UUID, Long> since = new HashMap<>();
        since.put(id(1), 5L);
        since.put(id(2), 5L);
        since.put(id(9), 5L);
        TrainDeadmanMath.clearGrace(since, consist);
        assertEquals(Set.of(id(9)), since.keySet(), "other consists keep their own timers");
    }

    @Test
    void aNewLatchIsOneRisingEdgeAndSteadyStateIsSilent() {
        // 批次 1207 · 条目 16：末影刹车播报只在「无锁存 → 新锁存」的那一刻发一次。
        var consists = TrainDeadmanMath.cluster(List.of(carriage(1, List.of(2)), carriage(2, List.of())));
        Set<UUID> empty = Set.of();
        Set<UUID> latched = Set.of(id(1), id(2));

        assertTrue(TrainDeadmanMath.newLatchRisingEdge(empty, latched, consists),
                "the transition itself is the rising edge");
        assertFalse(TrainDeadmanMath.newLatchRisingEdge(latched, latched, consists),
                "every following tick repeats the same set and must stay silent");
        assertFalse(TrainDeadmanMath.newLatchRisingEdge(latched, empty, consists),
                "a release is a falling edge, not an announcement");
    }

    @Test
    void aLatchThatComesBackAfterAReleaseFiresAgain() {
        var consists = List.of(twoCarriageConsist(10));
        // 编组先被锁存，车 1 的红石变化解除锁存，再次无人值守时产生新的上升沿。
        Set<UUID> first = TrainDeadmanMath.updateLatches(Set.of(), consists, Set.of(), group -> true);
        assertEquals(Set.of(id(1), id(2)), first);
        assertTrue(TrainDeadmanMath.newLatchRisingEdge(Set.of(), first, consists));
        assertFalse(TrainDeadmanMath.newLatchRisingEdge(first, first, consists));

        Set<UUID> released = TrainDeadmanMath.updateLatches(first, consists, Set.of(id(1)), group -> false);
        assertTrue(released.isEmpty(), "the redstone change drops the whole consist");
        assertFalse(TrainDeadmanMath.newLatchRisingEdge(first, released, consists));

        Set<UUID> again = TrainDeadmanMath.updateLatches(released, consists, Set.of(), group -> true);
        assertTrue(TrainDeadmanMath.newLatchRisingEdge(released, again, consists),
                "a relatch after a release is a fresh rising edge and must announce again");
    }

    @Test
    void couplingIntoAnAlreadyLatchedConsistIsNotARisingEdge() {
        var joined = TrainDeadmanMath.cluster(List.of(carriage(1, List.of(2)), carriage(2, List.of())));
        // 车 1 早就锁存；车 2 刚挂上来。next 多了 id(2)，但这一编组并不是「从无锁存到有锁存」。
        assertFalse(TrainDeadmanMath.newLatchRisingEdge(Set.of(id(1)), Set.of(id(1), id(2)), joined),
                "a carriage added to an already braked consist must not replay the 5 s announcement");
    }

    @Test
    void oneTrainLatchingDoesNotSwallowAnotherTrainsEdge() {
        var consists = TrainDeadmanMath.cluster(List.of(
                carriage(1, List.of(2)), carriage(2, List.of()),
                carriage(3, List.of(4)), carriage(4, List.of())));
        assertTrue(TrainDeadmanMath.newLatchRisingEdge(Set.of(id(3), id(4)), Set.of(id(1), id(2), id(3), id(4)),
                consists), "the newly latched train is its own edge");

        var alreadyLatched = TrainDeadmanMath.cluster(List.of(carriage(1, List.of(2)), carriage(2, List.of())));
        assertFalse(TrainDeadmanMath.newLatchRisingEdge(Set.of(id(1), id(2)), Set.of(id(1), id(2)),
                alreadyLatched), "a consist that stayed latched has no edge");
        assertFalse(TrainDeadmanMath.newLatchRisingEdge(Set.of(), Set.of(), List.of()),
                "an empty snapshot has no edge to announce");
    }

    @Test
    void anyLatchedCarriageSuppressesTheConsistsLocalBrakeSound() {
        // 共享 LATCHED 表把「无人值守 8 s 宽限」和「龙追末影」写在一起，所以这一层只看
        // 车厢是否在集合里：两种锁存都能让普通持续声闭嘴（批次 1207 · 条目 16）。
        List<UUID> consist = List.of(id(1), id(2), id(3));
        assertFalse(TrainDeadmanMath.consistLatched(Set.of(), consist));
        assertFalse(TrainDeadmanMath.consistLatched(Set.of(id(9)), consist),
                "another consist's latch must not silence this one");
        assertTrue(TrainDeadmanMath.consistLatched(Set.of(id(3)), consist),
                "any single carriage is enough for the whole consist");
        assertTrue(TrainDeadmanMath.consistLatched(Set.of(id(1), id(2), id(3)), consist));
        assertFalse(TrainDeadmanMath.consistLatched(Set.of(id(1)), List.of()));
    }


    private static TrainDeadmanMath.Consist oneFastCarriage() {
        return TrainDeadmanMath.cluster(List.of(carriage(1, List.of(), 10))).getFirst();
    }

    private static TrainDeadmanMath.Consist twoCarriageConsist(double speed) {
        return TrainDeadmanMath.cluster(List.of(
                carriage(1, List.of(2), speed),
                carriage(2, List.of(1)))).getFirst();
    }
}
