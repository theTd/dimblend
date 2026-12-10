package dimblend.experience.client.cdg;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LighterTooltipTest {
    @Test
    void dropsOnlyTheLighterRenamePairByItsTranslationKey() {
        String key = "item.createdieselgenerators.lighter.tooltip.";
        assertFalse(LighterTooltip.showBehaviour(key + "condition3"));
        assertTrue(LighterTooltip.showBehaviour(key + "summary"));
        assertTrue(LighterTooltip.showBehaviour(key + "condition1"));
        assertTrue(LighterTooltip.showBehaviour(key + "condition2"));
        assertTrue(LighterTooltip.showBehaviour(key + "condition4"));
        assertTrue(LighterTooltip.showBehaviour("item.createdieselgenerators.canister.tooltip.condition3"));
    }
}
