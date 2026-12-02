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

    @Test
    void structureRootsStayForceLoadedOutsideTheTravelWindow() {
        boolean[] withinWindowStates = {false, true};
        for (int count : new int[]{4, 5, 6, 20}) {
            for (boolean withinWindow : withinWindowStates) {
                assertEquals(ENSURE_TICKET,
                        BogeyForceLoadRules.decide(count, true, false, true, withinWindow, false),
                        "a 4+ bogey root is force-loaded regardless of the travel window");
                assertEquals(KEEP_AS_IS,
                        BogeyForceLoadRules.decide(count, true, false, true, withinWindow, true));
            }
            assertEquals(KEEP_AS_IS, BogeyForceLoadRules.decide(count, false, false, true, false, false),
                    "an unready plot is never ticketed");
        }
    }

    @Test
    void protectedChainMembersNeverLoseTheirTicket() {
        boolean[] states = {false, true};
        for (int count : new int[]{0, 1, 2, 3}) {
            for (boolean withinWindow : states) {
                for (boolean hasTicket : states) {
                    assertEquals(KEEP_AS_IS,
                            BogeyForceLoadRules.decide(count, true, true, false, withinWindow, hasTicket),
                            "a coupled member of a protected structure is never revoked");
                    assertEquals(KEEP_AS_IS,
                            BogeyForceLoadRules.decide(count, false, true, false, withinWindow, hasTicket));
                }
            }
        }
    }

    @Test
    void twoToThreeBogeysStillFollowTheTravelWindow() {
        for (int count : new int[]{2, 3}) {
            assertEquals(ENSURE_TICKET, BogeyForceLoadRules.decide(count, true, false, false, true, false));
            assertEquals(KEEP_AS_IS, BogeyForceLoadRules.decide(count, true, false, false, false, false));
            assertEquals(KEEP_AS_IS, BogeyForceLoadRules.decide(count, true, false, false, true, true));
        }
    }

    @Test
    void structureFlagDoesNotChangeTheUnprotectedRegimes() {
        boolean[] states = {false, true};
        for (int count : new int[]{0, 1, 2, 3}) {
            for (boolean withinWindow : states) {
                for (boolean hasTicket : states) {
                    assertEquals(BogeyForceLoadRules.decide(count, true, false, withinWindow, hasTicket),
                            BogeyForceLoadRules.decide(count, true, false, false, withinWindow, hasTicket));
                    assertEquals(BogeyForceLoadRules.decide(count, false, false, withinWindow, hasTicket),
                            BogeyForceLoadRules.decide(count, false, false, false, withinWindow, hasTicket));
                }
            }
        }
    }
}
