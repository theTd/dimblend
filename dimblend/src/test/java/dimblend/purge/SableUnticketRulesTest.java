package dimblend.purge;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Unticket policy: an unmanned chain is unticketable regardless of how far it sits from the keep
 * centers, but every protection (force-load guard, plot grid, persistent ticket, nearby player,
 * tracked sub-level) still blocks. The predicate takes no distance argument — that absence is the
 * fix for abandoned corridor chassis that used to stay force-loaded forever.
 */
class SableUnticketRulesTest {
    @Test
    void unprotectedChainIsUnticketableAnywhere() {
        assertTrue(SableUnticketRules.eligible(false, false, false, false, false),
                "distance is not part of the policy: a car 10k blocks behind is still unticketable");
    }

    @Test
    void eachProtectionBlocks() {
        assertFalse(SableUnticketRules.eligible(true, false, false, false, false),
                "dragon-chase WAITING/ACTIVE nest keeps its tickets");
        assertFalse(SableUnticketRules.eligible(false, true, false, false, false),
                "Sable plot grid is sub-level storage, not terrain");
        assertFalse(SableUnticketRules.eligible(false, false, true, false, false),
                "a persistent vanilla ticket means somebody asked for the chunks");
        assertFalse(SableUnticketRules.eligible(false, false, false, true, false),
                "player inside the safety box must not be dropped");
        assertFalse(SableUnticketRules.eligible(false, false, false, false, true),
                "player standing on the sub-level must not be dropped");
    }

    @Test
    void oneProtectionIsEnoughEvenWhenEverythingElseIsClean() {
        for (int flag = 0; flag < 5; flag++) {
            boolean[] facts = new boolean[5];
            facts[flag] = true;
            assertFalse(SableUnticketRules.eligible(facts[0], facts[1], facts[2], facts[3], facts[4]),
                    "protection bit " + flag + " must block");
        }
    }
}
