package dimblend.network;

import static dimblend.network.LoginTrainHint.hasForceLoadedSableInRegion;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.network.LoginTrainHint.XRange;
import dimblend.worldgen.BandIndex;
import java.util.List;
import org.junit.jupiter.api.Test;

class LoginTrainHintTest {
    private static final int SIZE = 2048;

    @Test
    void forceLoadedSableInTheSameRegionSuppressesTheHint() {
        assertTrue(hasForceLoadedSableInRegion(128, SIZE, List.of(new XRange(1000, 1010))));
    }

    @Test
    void seamStraddlingSableCountsOnBothSidesOfTheSeam() {
        var train = List.of(new XRange(-4, 4));
        assertTrue(hasForceLoadedSableInRegion(-0.01, SIZE, train));
        assertTrue(hasForceLoadedSableInRegion(200, SIZE, train));
        assertFalse(hasForceLoadedSableInRegion(-0.01, SIZE, List.of(new XRange(0, 4))));
    }

    @Test
    void repeatingTheSameWrappedBandDoesNotSuppressTheHint() {
        int here = SIZE + 100;
        int train = 21 * SIZE + 100;
        assertEquals(BandIndex.ofBlockX(here, SIZE, 20), BandIndex.ofBlockX(train, SIZE, 20));
        assertFalse(hasForceLoadedSableInRegion(here, SIZE, List.of(new XRange(train, train + 10))));
    }

    @Test
    void emptyForceLoadedSetShowsTheHint() {
        assertFalse(hasForceLoadedSableInRegion(128, SIZE, List.of()));
    }
}
