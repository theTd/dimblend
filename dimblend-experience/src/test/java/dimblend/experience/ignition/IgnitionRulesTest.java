package dimblend.experience.ignition;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class IgnitionRulesTest {
    @Test
    void positiveSurvivalOrDispenserDamageCostsOneItem() {
        assertEquals(1, IgnitionRules.flintCost(1, false));
        assertEquals(1, IgnitionRules.flintCost(64, false));
        assertEquals(0, IgnitionRules.flintCost(1, true));
        assertEquals(0, IgnitionRules.flintCost(0, false));
        assertEquals(0, IgnitionRules.flintCost(-1, false));
    }

    @Test
    void lighterRequiresOpenIgnitedStateAndNonemptyFlammableFuel() {
        assertTrue(IgnitionRules.canLightWithLighter(true, 1, true));
        assertFalse(IgnitionRules.canLightWithLighter(false, 200, true));
        assertFalse(IgnitionRules.canLightWithLighter(true, 0, true));
        assertFalse(IgnitionRules.canLightWithLighter(true, 200, false));
    }

    @Test
    void lighterSpendsOneMillibucketExceptInCreative() {
        assertEquals(199, IgnitionRules.remainingLighterFuel(200, false));
        assertEquals(0, IgnitionRules.remainingLighterFuel(1, false));
        assertEquals(0, IgnitionRules.remainingLighterFuel(0, false));
        assertEquals(1, IgnitionRules.remainingLighterFuel(1, true));
    }

    @Test
    void radiusScalesWithFuelAndHasSafetyBounds() {
        assertEquals(4.0F, IgnitionRules.explosionRadius(4000, 0.5F), 0.0001F);
        assertEquals(4.8F, IgnitionRules.explosionRadius(4000, 0.6F), 0.0001F);
        assertEquals(7.2F, IgnitionRules.explosionRadius(4000, 0.9F), 0.0001F);
        assertEquals(8.8F, IgnitionRules.explosionRadius(4000, 1.1F), 0.0001F);
        assertEquals(15.4F, IgnitionRules.explosionRadius(7000, 1.1F), 0.0001F);
        assertEquals(17.6F, IgnitionRules.explosionRadius(8000, 1.1F), 0.0001F);
        assertEquals(19.8F, IgnitionRules.explosionRadius(9000, 1.1F), 0.0001F);
        assertEquals(0.0F, IgnitionRules.explosionRadius(0, 1.1F));
        assertEquals(0.0F, IgnitionRules.explosionRadius(4000, 0.0F));
        assertEquals(0.0F, IgnitionRules.explosionRadius(4000, -0.5F));
        assertEquals(0.25F, IgnitionRules.explosionRadius(1, 0.5F));
        assertEquals(32.0F, IgnitionRules.explosionRadius(20000, 1.1F));
    }

    @Test
    void directFuseScalesForEachFuelAndCapacity() {
        assertEquals(80, IgnitionRules.directFuse(4.0F));
        assertEquals(80, IgnitionRules.directFuse(IgnitionRules.explosionRadius(4000, 0.5F)));
        assertEquals(96, IgnitionRules.directFuse(IgnitionRules.explosionRadius(4000, 0.6F)));
        assertEquals(144, IgnitionRules.directFuse(IgnitionRules.explosionRadius(4000, 0.9F)));
        assertEquals(176, IgnitionRules.directFuse(IgnitionRules.explosionRadius(4000, 1.1F)));
        assertEquals(308, IgnitionRules.directFuse(IgnitionRules.explosionRadius(7000, 1.1F)));
        assertEquals(640, IgnitionRules.directFuse(IgnitionRules.MAX_EXPLOSION_RADIUS));
        assertEquals(10, IgnitionRules.directFuse(0.25F));
    }

    @Test
    void chainFuseScalesTheVanillaRandomRangeAndKeepsAtLeastFiveTicks() {
        assertEquals(10, IgnitionRules.chainFuse(4.0F, 10));
        assertEquals(29, IgnitionRules.chainFuse(4.0F, 29));
        assertEquals(5, IgnitionRules.chainFuse(2.0F, 10));
        assertEquals(15, IgnitionRules.chainFuse(2.0F, 29));
        assertEquals(39, IgnitionRules.chainFuse(15.4F, 10));
        assertEquals(112, IgnitionRules.chainFuse(15.4F, 29));
        assertEquals(5, IgnitionRules.chainFuse(0.25F, 10));
    }
}
