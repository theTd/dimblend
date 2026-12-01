package dimblend.purge;

import static dimblend.purge.BogeyForceLoadRules.Action.ENSURE_TICKET;
import static dimblend.purge.BogeyForceLoadRules.Action.KEEP_AS_IS;
import static dimblend.purge.BogeyForceLoadRules.Action.REVOKE_DIRECT_TICKET;
import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class BogeyForceLoadRulesTest {
    @Test
    void readyUnprotectedPlotsFollowTheBogeyThresholdAcrossBothWindows() {
        for (int count : new int[]{0, 1}) {
            assertEquals(KEEP_AS_IS, BogeyForceLoadRules.decide(count, true, false, true, false));
            assertEquals(KEEP_AS_IS, BogeyForceLoadRules.decide(count, true, false, false, false));
            assertEquals(REVOKE_DIRECT_TICKET, BogeyForceLoadRules.decide(count, true, false, true, true));
            assertEquals(REVOKE_DIRECT_TICKET, BogeyForceLoadRules.decide(count, true, false, false, true));
        }
        for (int count : new int[]{2, 6}) {
            assertEquals(ENSURE_TICKET, BogeyForceLoadRules.decide(count, true, false, true, false));
            assertEquals(KEEP_AS_IS, BogeyForceLoadRules.decide(count, true, false, false, false));
            assertEquals(KEEP_AS_IS, BogeyForceLoadRules.decide(count, true, false, true, true));
            assertEquals(KEEP_AS_IS, BogeyForceLoadRules.decide(count, true, false, false, true));
        }
    }

    @Test
    void protectedNestsAndUnreadyPlotsKeepEveryTicketState() {
        boolean[] states = {false, true};
        for (int count : new int[]{0, 1, 2, 6}) {
            for (boolean withinWindow : states) {
                for (boolean hasTicket : states) {
                    assertEquals(KEEP_AS_IS,
                            BogeyForceLoadRules.decide(count, true, true, withinWindow, hasTicket));
                    assertEquals(KEEP_AS_IS,
                            BogeyForceLoadRules.decide(count, false, false, withinWindow, hasTicket));
                    assertEquals(KEEP_AS_IS,
                            BogeyForceLoadRules.decide(count, false, true, withinWindow, hasTicket));
                }
            }
        }
    }
}
