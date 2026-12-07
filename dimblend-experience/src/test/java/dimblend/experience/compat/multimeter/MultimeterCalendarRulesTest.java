package dimblend.experience.compat.multimeter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;

import org.junit.jupiter.api.Test;

/**
 * Pins the pure calendar table: temperate 12 slots, tropical 6-slot mapping copied from
 * Serene Seasons' {@code models/item/calendar.json} (not {@code TropicalSeason.ordinal()}),
 * cycle-tick normalization and the invalid-data fallbacks that hide the calendar.
 */
class MultimeterCalendarRulesTest {

    /** Serene Seasons 10.1.0.3 {@code models/item/calendar.json}, seasontype=1.0 order. */
    private static final int[] EXPECTED_TROPICAL = {1, 2, 2, 3, 3, 4, 4, 5, 5, 0, 0, 1};

    @Test
    void temperateFrameHitsEverySlotBoundary() {
        int duration = 192_000;
        for (int slot = 0; slot < MultimeterCalendarRules.TEMPERATE_FRAME_COUNT; slot++) {
            assertEquals(slot, MultimeterCalendarRules.temperateFrame(slot * duration, duration),
                    "slot start " + slot);
            assertEquals(slot, MultimeterCalendarRules.temperateFrame(slot * duration + duration - 1, duration),
                    "slot end " + slot);
        }
        // 满一圈回到 0（SeasonSavedData#load 允许 seasonCycleTicks == cycleDuration）
        assertEquals(0, MultimeterCalendarRules.temperateFrame(12 * duration, duration));
        assertEquals(11, MultimeterCalendarRules.temperateFrame(12 * duration - 1, duration));
    }

    @Test
    void temperateFrameWrapsWholeCyclesAndClampsNegatives() {
        int duration = 7;
        assertEquals(0, MultimeterCalendarRules.temperateFrame(0, duration));
        assertEquals(2, MultimeterCalendarRules.temperateFrame(17, duration));   // 17/7 = 2
        assertEquals(0, MultimeterCalendarRules.temperateFrame(-5, duration), "negative ticks must not throw or wrap");
        // int 除法与 long 除法在非负输入上一致
        int ticks = Integer.MAX_VALUE;
        assertEquals((ticks / duration) % 12, MultimeterCalendarRules.temperateFrame(ticks, duration));
    }

    @Test
    void invalidSubSeasonDurationHidesTheCalendar() {
        assertEquals(MultimeterCalendarRules.NO_FRAME, MultimeterCalendarRules.temperateFrame(100, 0));
        assertEquals(MultimeterCalendarRules.NO_FRAME, MultimeterCalendarRules.temperateFrame(100, -1));
        assertEquals(MultimeterCalendarRules.NO_FRAME, MultimeterCalendarRules.frameOf(false, 100, 0));
        assertEquals(MultimeterCalendarRules.NO_FRAME, MultimeterCalendarRules.frameOf(true, 100, -192_000));
    }

    @Test
    void tropicalTableMatchesSereneSeasonsCalendarJsonExactly() {
        int[] actual = new int[MultimeterCalendarRules.TEMPERATE_FRAME_COUNT];
        for (int slot = 0; slot < actual.length; slot++) {
            actual[slot] = MultimeterCalendarRules.tropicalFrame(slot);
        }
        assertArrayEqualsWithMessage(EXPECTED_TROPICAL, actual);
        assertFalse(Arrays.equals(actual, new int[]{0, 1, 2, 3, 4, 5, 0, 1, 2, 3, 4, 5}),
                "tropical mapping must not be the ordinal sequence");
        assertEquals(MultimeterCalendarRules.NO_FRAME, MultimeterCalendarRules.tropicalFrame(-1));
        assertEquals(MultimeterCalendarRules.NO_FRAME, MultimeterCalendarRules.tropicalFrame(12));
    }

    @Test
    void everyTropicalFrameIsARealTexture() {
        int duration = 10;
        for (int slot = 0; slot < MultimeterCalendarRules.TEMPERATE_FRAME_COUNT; slot++) {
            int frame = MultimeterCalendarRules.frameOf(true, slot * duration, duration);
            assertTrue(MultimeterCalendarRules.isValidFrame(true, frame), "tropical slot " + slot + " -> " + frame);
            assertEquals(EXPECTED_TROPICAL[slot], frame);
        }
        for (int frame = 0; frame < MultimeterCalendarRules.TROPICAL_FRAME_COUNT; frame++) {
            assertEquals("tropical_calendar_0" + frame,
                    MultimeterCalendarRules.textureName(true, frame));
        }
        for (int frame = 0; frame < MultimeterCalendarRules.TEMPERATE_FRAME_COUNT; frame++) {
            assertEquals(String.format("calendar_%02d", frame),
                    MultimeterCalendarRules.textureName(false, frame));
        }
    }

    @Test
    void sanitizeDegradesInsteadOfClamping() {
        assertEquals(-1, MultimeterCalendarRules.sanitizeFrame(false, -1));
        assertEquals(-1, MultimeterCalendarRules.sanitizeFrame(false, -7));
        assertEquals(-1, MultimeterCalendarRules.sanitizeFrame(false, 12));
        assertEquals(-1, MultimeterCalendarRules.sanitizeFrame(true, 6));
        assertEquals(11, MultimeterCalendarRules.sanitizeFrame(false, 11));
        assertEquals(5, MultimeterCalendarRules.sanitizeFrame(true, 5));
        assertTrue(MultimeterCalendarRules.isValidFrame(false, 0));
        assertFalse(MultimeterCalendarRules.isValidFrame(true, 6));
        assertNull(MultimeterCalendarRules.textureName(false, 12));
        assertNull(MultimeterCalendarRules.texturePath(true, 6));
        assertEquals("textures/item/tropical_calendar_05.png",
                MultimeterCalendarRules.texturePath(true, 5));
        assertEquals("textures/item/calendar_00.png",
                MultimeterCalendarRules.texturePath(false, 0));
    }

    @Test
    void frameCountFollowsTheTextureFamily() {
        assertEquals(12, MultimeterCalendarRules.frameCount(false));
        assertEquals(6, MultimeterCalendarRules.frameCount(true));
    }

    @Test
    void normalizeCycleTicksUsesPositiveModulo() {
        assertEquals(5, MultimeterCalendarRules.normalizeCycleTicks(5, 12));
        assertEquals(11, MultimeterCalendarRules.normalizeCycleTicks(-1, 12));
        assertEquals(0, MultimeterCalendarRules.normalizeCycleTicks(12, 12));
        assertEquals(3, MultimeterCalendarRules.normalizeCycleTicks(15, 12));
        assertEquals(0, MultimeterCalendarRules.normalizeCycleTicks(-12, 12));
        assertEquals(0, MultimeterCalendarRules.normalizeCycleTicks(5, 0));
        assertEquals(0, MultimeterCalendarRules.normalizeCycleTicks(Long.MAX_VALUE, 1));
    }

    @Test
    void seasonSourceFallsBackToOverworldOnlyWhenThePlayerDimensionIsInactive() {
        assertSame(MultimeterCalendarRules.SeasonSource.PLAYER_DIMENSION,
                MultimeterCalendarRules.selectSource(true));
        assertSame(MultimeterCalendarRules.SeasonSource.OVERWORLD,
                MultimeterCalendarRules.selectSource(false));
    }

    private static void assertArrayEqualsWithMessage(int[] expected, int[] actual) {
        assertEquals(expected.length, actual.length);
        for (int i = 0; i < expected.length; i++) {
            assertEquals(expected[i], actual[i], "slot " + i);
        }
    }
}
