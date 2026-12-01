package dimblend.experience.compat.create;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.experience.compat.create.HornPlaybackMath.Action;
import dimblend.experience.compat.create.HornPlaybackMath.SignalHistory;
import org.junit.jupiter.api.Test;

/**
 * 列车汽笛播放判定表（2026-10-31 用户改版：「沿开始、电平结束」，取代 2026-10-26 规则 B）。
 *
 * <p>用户原话：「只有连续不断的红石信号会播汽笛声直到结束，期间信号中断，声音也中断，
 * 播完声音一次后结束，等待断开信号」。四条不变量：</p>
 *
 * <ol>
 * <li>false→true 上升沿起播一次（抖动锁内除外）；</li>
 * <li>true→false 下降沿立即停；</li>
 * <li>素材自然播完回 IDLE，高电平保持不重播（没有沿就没有起播）；</li>
 * <li>播完 + 断电后再次上升沿重新起播；连续同电平（无沿）不动作。</li>
 * </ol>
 *
 * <p>纯函数，无任何 Minecraft 类型：判定表就是需求的可执行副本，服务端两条边沿都走它。</p>
 */
class HornPlaybackMathTest {

    private static final boolean POWERED = true;
    private static final boolean UNPOWERED = false;
    private static final boolean LOCK = true;
    private static final boolean FREE = false;
    private static final boolean PLAYING = false; // clipEnded = false → 素材还没播完
    private static final boolean ENDED = true;

    @Test
    void risingEdgeFromIdleStartsTheHorn() {
        assertEquals(Action.START, HornPlaybackMath.decide(UNPOWERED, POWERED, FREE, ENDED),
                "false->true must start the horn");
        assertEquals(Action.START, HornPlaybackMath.decide(UNPOWERED, POWERED, FREE, PLAYING),
                "false->true must start the horn even straight after a cut");
    }

    @Test
    void fallingEdgeStopsThePlayingHorn() {
        assertEquals(Action.STOP, HornPlaybackMath.decide(POWERED, UNPOWERED, FREE, PLAYING),
                "true->false must cut the sound immediately");
        // 抖动锁在下降沿不得拦下停止：锁只防重复起播，不防停止
        assertEquals(Action.STOP, HornPlaybackMath.decide(POWERED, UNPOWERED, LOCK, PLAYING),
                "the debounce lock must never keep a horn playing after power loss");
    }

    @Test
    void fallingEdgeAfterTheClipEndedIsJustIdle() {
        assertEquals(Action.IDLE, HornPlaybackMath.decide(POWERED, UNPOWERED, FREE, ENDED),
                "a falling edge with nothing playing has nothing to stop");
    }

    @Test
    void risingEdgeInsideTheDebounceIsIgnored() {
        assertEquals(Action.IGNORE, HornPlaybackMath.decide(UNPOWERED, POWERED, LOCK, PLAYING),
                "a rising edge inside the one-tick debounce must not start a second horn");
        assertEquals(Action.IGNORE, HornPlaybackMath.decide(UNPOWERED, POWERED, LOCK, ENDED),
                "the debounce blocks a duplicate start even when the clip already ended");
    }

    @Test
    void heldHighNeverRestartsAfterTheClipEnded() {
        assertEquals(Action.IDLE, HornPlaybackMath.decide(POWERED, POWERED, FREE, ENDED),
                "holding the signal high must not replay the clip (no edge, no start)");
        assertEquals(Action.IGNORE, HornPlaybackMath.decide(POWERED, POWERED, FREE, PLAYING),
                "holding the signal high while playing must not restart it");
        assertEquals(Action.IDLE, HornPlaybackMath.decide(POWERED, POWERED, LOCK, ENDED),
                "held high inside a debounce is still a no-op");
    }

    @Test
    void heldLowDoesNothing() {
        assertEquals(Action.IDLE, HornPlaybackMath.decide(UNPOWERED, UNPOWERED, FREE, ENDED),
                "a steady low signal has nothing to do");
        assertEquals(Action.IDLE, HornPlaybackMath.decide(UNPOWERED, UNPOWERED, LOCK, PLAYING),
                "a steady low signal has nothing to do, lock or not");
    }

    /** 播完 + 断电 + 新的上升沿 → 重新起播（用户「等待断开信号」之后的那一次）。 */
    @Test
    void restartAfterClipEndedAndPowerCutStartsAgain() {
        Action afterClipEndedWhileHeld = HornPlaybackMath.decide(POWERED, POWERED, FREE, ENDED);
        Action afterCut = HornPlaybackMath.decide(POWERED, UNPOWERED, FREE, ENDED);
        Action newEdge = HornPlaybackMath.decide(UNPOWERED, POWERED, FREE, ENDED);
        assertEquals(Action.IDLE, afterClipEndedWhileHeld);
        assertEquals(Action.IDLE, afterCut);
        assertEquals(Action.START, newEdge,
                "after the clip ended and the signal was released, a new edge must play again");
    }

    /** 一 tick 的断电/复电：切一次、再起播一次（电平语义，不是「响一次就锁死」）。 */
    @Test
    void oneTickPowerGlitchCutsThenRestarts() {
        // 起播 tick：锁只活 1 tick，本 tick 内重复上升沿被挡
        assertEquals(Action.START, HornPlaybackMath.decide(UNPOWERED, POWERED, FREE, PLAYING));
        assertEquals(Action.STOP, HornPlaybackMath.decide(POWERED, UNPOWERED, FREE, PLAYING));
        assertEquals(Action.START, HornPlaybackMath.decide(UNPOWERED, POWERED, FREE, ENDED));
    }

    @Test
    void debounceWidensByOneTickOnly() {
        assertEquals(1, HornPlaybackMath.DEBOUNCE_TICKS,
                "the lock is a one-tick debounce, not the whole clip length any more");
    }

    @Test
    void firstSignalFadesIn() {
        SignalHistory firstSignal = new SignalHistory(false, -1L).withPower(true, 0L);
        assertTrue(firstSignal.powered());
        assertEquals(40, firstSignal.riseFadeInTicks(0L));
    }

    @Test
    void quietPeriodIsMeasuredFromFallingEdge() {
        long fallingTick = 10L;
        SignalHistory low = new SignalHistory(true, -1L).withPower(false, fallingTick);
        assertFalse(low.powered());
        assertEquals(fallingTick, low.lastPoweredEndTick());
        for (long elapsed : new long[]{0L, 1L, 159L}) {
            long now = fallingTick + elapsed;
            assertEquals(0, low.withPower(true, now).riseFadeInTicks(now), "low for " + elapsed + " ticks");
        }
        for (long elapsed : new long[]{160L, 161L, 400L}) {
            long now = fallingTick + elapsed;
            assertEquals(40, low.withPower(true, now).riseFadeInTicks(now), "low for " + elapsed + " ticks");
        }
    }

    @Test
    void fallingEdgeAfterNaturalClipEndStillResetsQuietTimer() {
        SignalHistory high = new SignalHistory(false, -1L).withPower(true, 0L);
        assertEquals(Action.IDLE, HornPlaybackMath.decide(true, false, false, true));

        SignalHistory low = high.withPower(false, 240L).withPower(false, 250L);
        assertEquals(240L, low.lastPoweredEndTick());
        assertEquals(0, low.withPower(true, 260L).riseFadeInTicks(260L));
    }

    @Test
    void fadeInReachesFullVolumeAtFortyTicks() {
        assertEquals(0.0F, HornPlaybackMath.envelope(0, 40, -1));
        assertEquals(0.5F, HornPlaybackMath.envelope(20, 40, -1));
        assertEquals(1.0F, HornPlaybackMath.envelope(40, 40, -1));
        assertEquals(1.0F, HornPlaybackMath.envelope(60, 40, -1));
        assertEquals(1.0F, HornPlaybackMath.envelope(0, 0, -1));
    }

    @Test
    void stopDuringFadeInOnlyDecreasesVolume() {
        assertEquals(HornPlaybackMath.envelope(1, 40, -1), HornPlaybackMath.envelope(1, 40, 1));
        assertEquals(0.01875F, HornPlaybackMath.envelope(2, 40, 1), 0.000001F);
        assertEquals(0.0F, HornPlaybackMath.envelope(5, 40, 1));
        assertEquals(0.0F, HornPlaybackMath.envelope(1, 40, 0));
        assertEquals(0.75F, HornPlaybackMath.envelope(21, 0, 20));
    }

    @Test
    void specialHornScalesDistanceAndEnvelopeVolume() {
        assertEquals(1.5F, HornPlaybackMath.SPECIAL_HORN_VOLUME_SCALE);
        assertEquals(1.5F, HornPlaybackMath.scaledVolume(1.0F));

        float fullDistanceVolume = HornPlaybackMath.distanceVolume(false, HornPlaybackMath.FLAT_RADIUS);
        float halfwayFadeIn = HornPlaybackMath.envelope(20, 40, -1);
        assertEquals(0.75F, HornPlaybackMath.scaledVolume(fullDistanceVolume * halfwayFadeIn));

        float halfwayDistanceVolume = HornPlaybackMath.distanceVolume(false, 384.0D);
        float halfwayFadeOut = HornPlaybackMath.envelope(42, 40, 40);
        assertEquals(0.375F, HornPlaybackMath.scaledVolume(halfwayDistanceVolume * halfwayFadeOut));
    }

    @Test
    void engineVolumeFollowsCategorySliderUpToSpecialHornLimit() {
        assertEquals(0.0F, HornPlaybackMath.engineVolume(1.5F, 0.0F));
        assertEquals(0.75F, HornPlaybackMath.engineVolume(1.5F, 0.5F));
        assertEquals(1.5F, HornPlaybackMath.engineVolume(1.5F, 1.0F));
        assertEquals(1.5F, HornPlaybackMath.engineVolume(2.0F, 1.0F));
    }

    @Test
    void negativeAndNonFiniteVolumesAreSilent() {
        for (float invalidVolume : new float[]{-1.0F, Float.NaN, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY}) {
            assertEquals(0.0F, HornPlaybackMath.scaledVolume(invalidVolume));
            assertEquals(0.0F, HornPlaybackMath.engineVolume(invalidVolume, 1.0F));
            assertEquals(0.0F, HornPlaybackMath.engineVolume(1.5F, invalidVolume));
        }
    }

    @Test
    void dimensionWidePlaybackBypassesDistanceRules() {
        assertEquals(528.0D, HornPlaybackMath.BROADCAST_RADIUS);
        assertTrue(HornPlaybackMath.canStartAtDistance(false, 511.99D));
        assertFalse(HornPlaybackMath.canStartAtDistance(false, 512.0D));
        assertTrue(HornPlaybackMath.canStartAtDistance(true, 20_000.0D));
        assertEquals(1.0F, HornPlaybackMath.distanceVolume(false, 256.0D));
        assertEquals(0.5F, HornPlaybackMath.distanceVolume(false, 384.0D));
        assertEquals(0.0F, HornPlaybackMath.distanceVolume(false, 512.0D));
        assertEquals(0.0F, HornPlaybackMath.distanceVolume(false, 20_000.0D));
        assertEquals(1.0F, HornPlaybackMath.distanceVolume(true, 384.0D));
        assertEquals(1.0F, HornPlaybackMath.distanceVolume(true, 20_000.0D));
    }
}
