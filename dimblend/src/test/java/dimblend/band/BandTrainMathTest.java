package dimblend.band;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * 区域进度条白线的纯逻辑（{@link BandTrainMath}）：force-load 票据 + |z| ≤ 7 + 与玩家水平
 * 距离 ≤ 320 的筛选、|x| 最大的选择、整链车头/车尾极值、收不到新位置时保留最后一次、进度条
 * 列映射，以及创造位参与去重 key。
 */
class BandTrainMathTest {
    @Test
    void zAtBoundaryPasses() {
        assertTrue(BandTrainMath.isWithinTrainCorridor(7.0), "z=+7 在界内");
        assertTrue(BandTrainMath.isWithinTrainCorridor(-7.0), "z=-7 在界内");
        assertTrue(BandTrainMath.isWithinTrainCorridor(0.0));
        assertTrue(BandTrainMath.isWithinTrainCorridor(6.999));
    }

    @Test
    void zBeyondBoundaryFails() {
        assertFalse(BandTrainMath.isWithinTrainCorridor(7.001), "z 刚过 7 就不算");
        assertFalse(BandTrainMath.isWithinTrainCorridor(8.0));
        assertFalse(BandTrainMath.isWithinTrainCorridor(-8.0));
        assertFalse(BandTrainMath.isWithinTrainCorridor(Double.NaN), "NaN 不算合格");
    }

    @Test
    void subLevelWithoutTicketFails() {
        BandTrainMath.Candidate withTicket = new BandTrainMath.Candidate(100.0, 3.0, true);
        BandTrainMath.Candidate withoutTicket = new BandTrainMath.Candidate(200.0, 3.0, false);
        assertTrue(BandTrainMath.isEligible(withTicket));
        assertFalse(BandTrainMath.isEligible(withoutTicket), "没有 force-load 票据就不能当白线参照");
        // 无票据那辆即使 |x| 更大也抢不走选择
        assertEquals(Optional.of(BandTrainMath.Selection.at(100.0)),
                BandTrainMath.selectFrontmost(List.of(withTicket, withoutTicket), 0.0, 0.0));
    }

    @Test
    void frontmostIsLargestAbsoluteX() {
        BandTrainMath.Candidate near = new BandTrainMath.Candidate(120.0, 0.0, true);
        BandTrainMath.Candidate far = new BandTrainMath.Candidate(-180.0, 5.0, true);
        BandTrainMath.Candidate offTrack = new BandTrainMath.Candidate(310.0, 8.0, true);
        assertEquals(Optional.of(BandTrainMath.Selection.at(-180.0)),
                BandTrainMath.selectFrontmost(List.of(near, far, offTrack), 0.0, 0.0),
                "只挑合格候选里 |x| 最大的（离出生点最远）");
    }

    @Test
    void candidateWithinTrackingWindowPasses() {
        // 玩家在原点：319 格在窗口内，320 是含端点的边界
        assertTrue(BandTrainMath.isWithinTrackingWindow(
                new BandTrainMath.Candidate(319.0, 0.0, true), 0.0, 0.0));
        assertTrue(BandTrainMath.isWithinTrackingWindow(
                new BandTrainMath.Candidate(320.0, 0.0, true), 0.0, 0.0), "320 格含端点");
        assertEquals(Optional.of(BandTrainMath.Selection.at(319.0)),
                BandTrainMath.selectFrontmost(
                        List.of(new BandTrainMath.Candidate(319.0, 0.0, true)), 0.0, 0.0));
    }

    @Test
    void candidateBeyondTrackingWindowIsIgnored() {
        BandTrainMath.Candidate beyond = new BandTrainMath.Candidate(321.0, 0.0, true);
        assertFalse(BandTrainMath.isWithinTrackingWindow(beyond, 0.0, 0.0), "321 格超窗");
        assertEquals(Optional.empty(),
                BandTrainMath.selectFrontmost(List.of(beyond), 0.0, 0.0),
                "超出 320 格的候选不能被选中");
        // 窗口按玩家算：玩家走到它附近就能看见
        assertEquals(Optional.of(BandTrainMath.Selection.at(321.0)),
                BandTrainMath.selectFrontmost(List.of(beyond), 100.0, 0.0));
    }

    @Test
    void allCandidatesBeyondWindowKeepsPreviousPosition() {
        List<BandTrainMath.Candidate> outside = List.of(
                new BandTrainMath.Candidate(400.0, 0.0, true),
                new BandTrainMath.Candidate(-900.0, 3.0, true));
        Optional<BandTrainMath.Selection> fresh = BandTrainMath.selectFrontmost(outside, 0.0, 0.0);
        assertEquals(Optional.empty(), fresh, "全部超出窗口 → 本次没有结果");
        assertEquals(Optional.of(new BandTrainMath.Selection(555.0, 555.0)),
                BandTrainMath.keepLast(fresh, 555.0, 555.0),
                "本次没有结果时沿用上一次收到的位置（需求 #6）");
    }

    @Test
    void emptyResultKeepsPreviousPosition() {
        assertEquals(Optional.of(new BandTrainMath.Selection(4_321.0, 4_321.0)),
                BandTrainMath.keepLast(Optional.empty(), 4_321.0, 4_321.0),
                "服务端本次没有结果时沿用上一次收到的位置");
        assertEquals(Optional.of(new BandTrainMath.Selection(12.5, 20.0)),
                BandTrainMath.keepLast(Optional.of(new BandTrainMath.Selection(12.5, 20.0)), 4_321.0,
                        4_321.0),
                "有本次结果就用本次结果，两端一起用");
        assertEquals(Optional.empty(), BandTrainMath.keepLast(Optional.empty(), Double.NaN, Double.NaN),
                "从未收到过位置时不画");
        assertEquals(Optional.empty(), BandTrainMath.selectFrontmost(List.of(), 0.0, 0.0));
    }

    /**
     * 车头 = 离出生点更远那一端（{@code |x|} 更大）。列车会倒车，所以不能按“前进方向”猜；
     * 挂接链的几何极值不会因为倒车而翻转，这样两端的字形在整段行程里位置稳定。
     */
    @Test
    void headIsTheEndFurtherFromSpawn() {
        // 正侧走廊：车头在 +maxX
        BandTrainMath.Candidate positive = BandTrainMath.Candidate.fromExtent(2100.0, 0.0, true,
                2030.0, 2180.0);
        assertEquals(2180.0, positive.headX());
        assertEquals(2030.0, positive.tailX());

        // 负侧走廊：更远是更小的 x，车头在 minX
        BandTrainMath.Candidate negative = BandTrainMath.Candidate.fromExtent(-2100.0, 0.0, true,
                -2180.0, -2030.0);
        assertEquals(-2180.0, negative.headX());
        assertEquals(-2030.0, negative.tailX());
    }

    @Test
    void extentAroundSpawnIsSymmetricAndDeterministic() {
        // 骑在出生点两侧：两端 |x| 相等时取 +x 为车头，仍是稳定、可重复的答案
        BandTrainMath.Candidate straddling = BandTrainMath.Candidate.fromExtent(0.0, 0.0, true,
                -80.0, 80.0);
        assertEquals(80.0, straddling.headX());
        assertEquals(-80.0, straddling.tailX());
        assertEquals(BandTrainMath.Selection.at(0.0), BandTrainMath.Selection.at(0.0),
                "单点选择两端相等（龙巢/清警戒沿用的旧位置）");
    }

    @Test
    void selectionCarriesBothEndsOfTheCouple() {
        // 一整列（两节）编组：选中那辆的两端来自整条链的包围盒
        BandTrainMath.Candidate train = BandTrainMath.Candidate.fromExtent(4096.0, 1.0, true,
                4010.0, 4180.0);
        BandTrainMath.Selection selection = BandTrainMath.selectFrontmost(List.of(train), 4000.0, 0.0)
                .orElseThrow();
        assertEquals(4180.0, selection.headX());
        assertEquals(4010.0, selection.tailX());
    }

    @Test
    void markerColumnMapsProgressInsideTheBarInterior() {
        int bandSize = 2048;
        int left = 100;
        assertEquals(101, BandTrainMath.markerColumn(0, 0, 0, bandSize, left, 81),
                "区段起点贴在左内沿");
        assertEquals(180, BandTrainMath.markerColumn(2047, 0, 0, bandSize, left, 81),
                "区段终点贴在右内沿");
        assertEquals(141, BandTrainMath.markerColumn(1024, 0, 0, bandSize, left, 81),
                "中点落在条中央（0.5 × 79 取整 40，加在 left+1 上）");
        assertEquals(101, BandTrainMath.markerColumn(-2048, -1, 0, bandSize, left, 81),
                "列车在更靠近出生点的区段 → 钉左沿，提示往回走");
        assertEquals(180, BandTrainMath.markerColumn(2048, 1, 0, bandSize, left, 81),
                "列车在更远的区段 → 钉右沿");
        assertNotEquals(BandTrainMath.markerColumn(10, 0, 0, bandSize, left, 81),
                BandTrainMath.markerColumn(20, 0, 0, bandSize, left, 81));
    }

    @Test
    void creativeBitIsPartOfLaneDedupeKey() {
        assertEquals(BandTrainMath.lanePushKey(7, false), BandTrainMath.lanePushKey(7, false));
        assertNotEquals(BandTrainMath.lanePushKey(7, false), BandTrainMath.lanePushKey(7, true),
                "同一区域原地切创造模式必须重发");
        assertNotEquals(BandTrainMath.lanePushKey(-7, false), BandTrainMath.lanePushKey(-7, true));
        assertNotEquals(BandTrainMath.lanePushKey(7, true), BandTrainMath.lanePushKey(8, true));
        assertNotEquals(BandTrainMath.lanePushKey(-8, false), BandTrainMath.lanePushKey(-7, false));
    }
}
