package dimblend.experience.exploration;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class BedRestRulesTest {
    @Test
    void overworldNeverSkipsNight() {
        assertTrue(BedRestRules.suppressesTimeSkip(true, false, false, false, true));
        assertTrue(BedRestRules.suppressesTimeSkip(true, false, true, false, true));
        assertTrue(BedRestRules.suppressesTimeSkip(true, false, false, true, false));
    }

    @Test
    void rotatingSurfaceBandKeepsVanillaSkip() {
        // surface 带（LOCKED #5）：白天小睡仍只休息，夜晚/雷雨照原版跳到早晨。
        assertTrue(BedRestRules.suppressesTimeSkip(false, true, true, false, true));
        assertFalse(BedRestRules.suppressesTimeSkip(false, true, false, false, true));
        assertFalse(BedRestRules.suppressesTimeSkip(false, true, false, true, true));
        assertFalse(BedRestRules.suppressesTimeSkip(false, true, true, true, true));
    }

    @Test
    void rotatingTimeLockedBandsAlwaysSuppressSkip() {
        // 没有任何 surface 带睡眠者 = 全在时间锁带：白天/夜晚/雷雨一律不跳夜，
        // 让 4 秒回血休息完整跑完（LOCKED #5 {@code bed_surface_only_skip}）。
        assertTrue(BedRestRules.suppressesTimeSkip(false, true, true, false, false));
        assertTrue(BedRestRules.suppressesTimeSkip(false, true, false, false, false));
        assertTrue(BedRestRules.suppressesTimeSkip(false, true, true, true, false));
        assertTrue(BedRestRules.suppressesTimeSkip(false, true, false, true, false));
    }

    @Test
    void otherDimensionsKeepVanillaSleep() {
        assertFalse(BedRestRules.suppressesTimeSkip(false, false, true, false, true));
        assertFalse(BedRestRules.suppressesTimeSkip(false, false, false, false, false));
    }

    @Test
    void restTimingMatchesTheFourSecondRestHeal() {
        assertEquals(160, BedRestRules.REST_REGENERATION_DURATION_TICKS);
        assertEquals(9, BedRestRules.REST_REGENERATION_AMPLIFIER);
        assertEquals(80, BedRestRules.REST_AUTO_WAKE_TICKS);
        assertEquals(20, BedRestRules.HEART_PARTICLE_INTERVAL_TICKS);
        assertEquals(3, BedRestRules.HEART_PARTICLE_COUNT);
    }

    @Test
    void regenerationIsGrantedOnTheFirstRestingTickOnly() {
        assertFalse(BedRestRules.grantsRegenerationOnTick(0));
        assertTrue(BedRestRules.grantsRegenerationOnTick(1));
        assertFalse(BedRestRules.grantsRegenerationOnTick(2));
        assertFalse(BedRestRules.grantsRegenerationOnTick(79));
        assertFalse(BedRestRules.grantsRegenerationOnTick(80));
    }

    @Test
    void heartsStartOnTheFirstTickAndRepeatEverySecond() {
        assertFalse(BedRestRules.emitsHeartsOnTick(0));
        assertTrue(BedRestRules.emitsHeartsOnTick(1));
        assertFalse(BedRestRules.emitsHeartsOnTick(20));
        assertTrue(BedRestRules.emitsHeartsOnTick(21));
        assertTrue(BedRestRules.emitsHeartsOnTick(61));
        assertFalse(BedRestRules.emitsHeartsOnTick(80));
    }

    @Test
    void everyRestTicksDownFourSecondsAndEmitsFourBursts() {
        assertEquals(4, BedRestRules.heartBurstsInFullRest());
        assertFalse(BedRestRules.autoWakesOnTick(0));
        assertFalse(BedRestRules.autoWakesOnTick(BedRestRules.REST_AUTO_WAKE_TICKS - 1));
        assertTrue(BedRestRules.autoWakesOnTick(BedRestRules.REST_AUTO_WAKE_TICKS));
        assertTrue(BedRestRules.autoWakesOnTick(BedRestRules.REST_AUTO_WAKE_TICKS + 1));
    }
}
