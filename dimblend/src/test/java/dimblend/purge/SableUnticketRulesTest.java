package dimblend.purge;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SableUnticketRulesTest {
    @Test
    void unprotectedChainIsUnticketableOutsideTravelWindow() {
        assertTrue(SableUnticketRules.eligible(false, false, false, false, false, false));
    }

    @Test
    void eachProtectionBlocks() {
        assertFalse(SableUnticketRules.eligible(true, false, false, false, false, false),
                "dragon-chase WAITING/ACTIVE nest keeps its tickets");
        assertFalse(SableUnticketRules.eligible(false, true, false, false, false, false),
                "Sable plot grid is sub-level storage, not terrain");
        assertFalse(SableUnticketRules.eligible(false, false, true, false, false, false),
                "a persistent vanilla ticket means somebody asked for the chunks");
        assertFalse(SableUnticketRules.eligible(false, false, false, true, false, false),
                "player inside the safety box must not be dropped");
        assertFalse(SableUnticketRules.eligible(false, false, false, false, true, false),
                "player standing on the sub-level must not be dropped");
        assertFalse(SableUnticketRules.eligible(false, false, false, false, false, true),
                "a chain within the online travel window keeps its tickets");
    }
}
