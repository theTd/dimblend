package dimblend.radio.client;

import java.util.List;

import org.junit.jupiter.api.Test;

import static dimblend.radio.client.RadioLoudestSelection.receivedVolume;
import static dimblend.radio.client.RadioLoudestSelection.select;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class RadioLoudestSelectionTest {
    private static final double RANGE = 64.0;

    @Test
    void noValidSignalLeavesNoWinner() {
        assertNull(select(List.of(), "previous"));
        assertNull(select(List.of(
                station("edge", 150, RANGE, 1),
                station("far", 150, RANGE + 1, 2),
                station("silent", 0, 0, 3),
                new RadioLoudestSelection.Candidate<>("previous", Double.POSITIVE_INFINITY, 0, 4),
                new RadioLoudestSelection.Candidate<>("nan", Double.NaN, 0, 5),
                new RadioLoudestSelection.Candidate<>("negative", -0.1, 0, 6)), "previous"));
    }

    @Test
    void calculatesLinearAttenuationAndRejectsInvalidInputs() {
        assertEquals(1.5, receivedVolume(150, -1, RANGE));
        assertEquals(0.5, receivedVolume(100, RANGE / 2, RANGE));
        assertEquals(0.0, receivedVolume(0, 0, RANGE));
        assertEquals(0.0, receivedVolume(100, RANGE, RANGE));
        assertEquals(0.0, receivedVolume(100, RANGE + 1, RANGE));
        assertEquals(0.0, receivedVolume(-10, 0, RANGE));
        assertEquals(0.0, receivedVolume(100, 0, 0));
        assertEquals(0.0, receivedVolume(100, 0, -1));
        assertEquals(0.0, receivedVolume(100, 0, Double.POSITIVE_INFINITY));
        assertEquals(0.0, receivedVolume(100, 0, Double.NaN));
        assertEquals(0.0, receivedVolume(100, Double.NEGATIVE_INFINITY, RANGE));
        assertEquals(0.0, receivedVolume(100, Double.NaN, RANGE));
    }

    @Test
    void aSingleValidStationWins() {
        var only = station("only", 100, 32, 1);
        assertEquals("only", select(List.of(only), null));
        assertEquals("only", select(List.of(only, station("silent", 0, 0, 2)), "silent"));
    }

    @Test
    void aFartherStationCanBeLouderThanNearbyStations() {
        var nearby = station("nearby", 10, 2, 1);
        var farther = station("farther", 150, 40, 2);
        var third = station("third", 50, 16, 3);
        assertEquals("farther", select(List.of(nearby, farther), null));
        assertEquals("farther", select(List.of(third, farther, nearby), null));
    }

    @Test
    void smallChangesKeepThePreviousStationUntilTheRivalClearlyLeads() {
        var left = station("left", 100, 32, 1);
        var right = station("right", 100, 31, 2);
        assertEquals("left", select(List.of(left, right), "left"));

        var louderRight = station("right", 100, 28, 2);
        var winner = select(List.of(left, louderRight), "left");
        assertEquals("right", winner);

        var slightlyQuieterRight = station("right", 100, 33, 2);
        assertEquals("right", select(List.of(left, slightlyQuieterRight), winner));
    }

    @Test
    void stoppedOrOutOfRangeWinnerIsImmediatelyReplaced() {
        var next = station("next", 100, 63, 1);
        var quieter = station("quieter", 10, 63, 2);
        assertEquals("next", select(List.of(quieter, next), "previous"));
        assertEquals("next", select(List.of(station("previous", 100, RANGE, 3), next, quieter), "previous"));
    }

    @Test
    void takeoverRequiresMoreThanTheRelativeAndAbsoluteMargin() {
        var current = station("current", 100, 32, 1);
        var atMargin = new RadioLoudestSelection.Candidate<>("rival", 0.535, 10, 2);
        var aboveMargin = new RadioLoudestSelection.Candidate<>("rival", Math.nextUp(0.535), 10, 2);
        assertEquals("current", select(List.of(current, atMargin), "current"));
        assertEquals("rival", select(List.of(current, aboveMargin), "current"));
    }

    @Test
    void equalVolumesPreferCloserThenLowerPackedPositionInEitherOrder() {
        var close = new RadioLoudestSelection.Candidate<>("close", 0.5, 10, 2);
        var far = new RadioLoudestSelection.Candidate<>("far", 0.5, 20, 1);
        var lowPosition = new RadioLoudestSelection.Candidate<>("lowPosition", 0.5, 10, -1);
        assertEquals("close", select(List.of(far, close), null));
        assertEquals("lowPosition", select(List.of(close, lowPosition, far), null));
        assertEquals("lowPosition", select(List.of(far, lowPosition, close), null));
        assertEquals("close", select(List.of(lowPosition, close, far), "close"));
    }

    private static RadioLoudestSelection.Candidate<String> station(String key, int volume, double distance, long pos) {
        return new RadioLoudestSelection.Candidate<>(key, receivedVolume(volume, distance, RANGE), distance, pos);
    }
}
