package dimblend.band;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * {@link BandLaneSync#pushKey}: the "前方到达" push must re-send when an override is written or
 * cleared while the player is already in the previous region, and when the reveal tune flips in
 * place, so both are part of the dedupe key (requirements §3.3/§4). Without them the HUD keeps
 * "未知" next to a forced End, or keeps an announced End after the tune is switched off.
 */
class BandLaneSyncPushKeyTest {
    @Test
    void sameInputsGiveTheSameKey() {
        assertEquals(BandLaneSync.pushKey(39, false, false, false, false),
                BandLaneSync.pushKey(39, false, false, false, false));
    }

    @Test
    void overrideOnTheOutwardRegionForcesAResend() {
        int plain = BandLaneSync.pushKey(39, false, false, false, false);
        assertNotEquals(plain, BandLaneSync.pushKey(39, false, false, false, true),
                "下一区被强制成末地时必须重发，「未知」→「末地」");
        assertNotEquals(plain, BandLaneSync.pushKey(39, false, false, true, false),
                "本区被强制时当前区域名也要重发");
    }

    @Test
    void revealTuneForcesAResend() {
        int hidden = BandLaneSync.pushKey(40, false, false, false, false);
        assertNotEquals(hidden, BandLaneSync.pushKey(40, false, true, false, false),
                "面板里原地切换「揭示前方的末地区域」必须立刻刷新 HUD");
        // Reveal and an override are independent bits: no collision between the four states.
        assertNotEquals(BandLaneSync.pushKey(40, false, true, true, false),
                BandLaneSync.pushKey(40, false, false, false, true));
    }

    @Test
    void creativeFlagIsStillSeparated() {
        assertNotEquals(BandLaneSync.pushKey(40, false, true, true, true),
                BandLaneSync.pushKey(40, true, true, true, true));
    }

    @Test
    void everyCombinationOfFlagsAndBothSidesHasItsOwnKey() {
        Set<Integer> keys = new HashSet<>();
        for (int region = -50; region <= 50; region++) {
            for (boolean creative : new boolean[] {false, true}) {
                for (boolean revealEnd : new boolean[] {false, true}) {
                    for (boolean barrenHere : new boolean[] {false, true}) {
                        for (boolean barrenNext : new boolean[] {false, true}) {
                            assertTrue(keys.add(BandLaneSync.pushKey(region, creative, revealEnd,
                                            barrenHere, barrenNext)),
                                    "collision at region " + region + " creative=" + creative
                                            + " reveal=" + revealEnd + " here=" + barrenHere
                                            + " next=" + barrenNext);
                        }
                    }
                }
            }
        }
    }
}
