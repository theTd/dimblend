package dimblend.radio.client;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** 决策表：玩家所在 Sable 的唱片机 presence × 声源归属。 */
class SableRadioReceptionTest {
    private static final UUID CAR_A = new UUID(0, 1);
    private static final UUID CAR_B = new UUID(0, 2);

    @Test
    void withoutAIdentifiedPlayerSableNothingIsRestricted() {
        assertFalse(SableRadioReception.restricts(null, true), "not on any Sable, even with jukeboxes below");
        assertFalse(SableRadioReception.restricts(null, false));
    }

    @Test
    void aPlayerSableWithoutAnyJukeboxIsNotRestricted() {
        assertFalse(SableRadioReception.restricts(CAR_A, false), "empty car: every radio stays audible");
    }

    @Test
    void aPlayerSableWithAJukeboxRestricts() {
        assertTrue(SableRadioReception.restricts(CAR_A, true), "one jukebox is enough, empty or not");
    }

    @Test
    void unrestrictedPassesEverySourceIncludingGroundAndOtherSables() {
        assertTrue(SableRadioReception.allows(false, null, null));
        assertTrue(SableRadioReception.allows(false, null, CAR_A));
        assertTrue(SableRadioReception.allows(false, CAR_A, CAR_B));
        assertTrue(SableRadioReception.allows(false, CAR_A, null), "world ground source");
    }

    @Test
    void restrictedPassesOnlyTheSameNonEmptySable() {
        assertTrue(SableRadioReception.allows(true, CAR_A, CAR_A));
        assertFalse(SableRadioReception.allows(true, CAR_A, CAR_B), "a coupled car with its own UUID is blocked");
        assertFalse(SableRadioReception.allows(true, CAR_A, null), "world ground source is blocked");
    }

    @Test
    void restrictedWithAnIllegalNullPlayerBlocksEverything() {
        // restricts() can never produce this pair, but the decision must fail closed.
        assertFalse(SableRadioReception.allows(true, null, null));
        assertFalse(SableRadioReception.allows(true, null, CAR_A));
    }
}
