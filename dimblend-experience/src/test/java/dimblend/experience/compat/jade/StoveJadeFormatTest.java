package dimblend.experience.compat.jade;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class StoveJadeFormatTest {

    @Test
    void formatsSecondsUnderOneMinuteWithCeilingRounding() {
        assertEquals(0, StoveJadeFormat.ticksToDisplaySeconds(-50));
        assertEquals(0, StoveJadeFormat.ticksToDisplaySeconds(0));
        assertEquals("0s", StoveJadeFormat.formatRemainingTime(0));

        assertEquals(1, StoveJadeFormat.ticksToDisplaySeconds(1));
        assertEquals("1s", StoveJadeFormat.formatRemainingTime(1));
        assertEquals("1s", StoveJadeFormat.formatRemainingTime(20));
        assertEquals("2s", StoveJadeFormat.formatRemainingTime(21));
        assertEquals("59s", StoveJadeFormat.formatRemainingTime(1180));
    }

    @Test
    void formatsMinutesAndZeroPaddedSecondsAtSixtySecondsAndAbove() {
        assertEquals("1:00", StoveJadeFormat.formatRemainingTime(1200));
        assertEquals("1:01", StoveJadeFormat.formatRemainingTime(1201));
        assertEquals("1:01", StoveJadeFormat.formatRemainingTime(1220));
        assertEquals("1:09", StoveJadeFormat.formatRemainingTime(1380));
        // Coal = 1600 ticks = 80s
        assertEquals("1:20", StoveJadeFormat.formatRemainingTime(1600));
        // Max capacity = 10000 ticks = 500s
        assertEquals("8:20", StoveJadeFormat.formatRemainingTime(10_000));
        // Lava bucket = 20000 ticks = 1000s
        assertEquals("16:40", StoveJadeFormat.formatRemainingTime(20_000));
    }
}
