package dimblend.experience.compat.tavern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.serialization.JsonOps;
import java.util.List;
import java.util.OptionalInt;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

class RegionalCocktailRulesTest {
    private static final String ROTATING = "dimblend:rotating";
    private static final String OVERWORLD = "minecraft:overworld";

    @Test
    void acceptsFixedAndSignatureCocktailsAndEligibleAddonItems() {
        for (String cocktail : List.of("white_lady", "emerald", "brass_heart", "godfather", "grasshopper",
                "screwdriver", "mojito", "allium_garden", "depth_charge", "nether_special",
                "bloody_mary", "sculk_special", "signature_cocktail")) {
            ResourceLocation id = ResourceLocation.fromNamespaceAndPath("kaleidoscope_tavern", cocktail);
            assertTrue(RegionalCocktailRules.isEligibleCocktail(id, true), cocktail);
        }
        assertTrue(RegionalCocktailRules.isEligibleCocktail(ResourceLocation.parse("addon:house_cocktail"), true));
        assertFalse(RegionalCocktailRules.isEligibleCocktail(ResourceLocation.parse("addon:rum"), false));
        assertFalse(RegionalCocktailRules.isEligibleCocktail(ResourceLocation.parse("kaleidoscope_tavern:mystery_cocktail"), true));
        assertFalse(RegionalCocktailRules.isEligibleCocktail(ResourceLocation.parse("addon:mystery_cocktail"), true));
        assertFalse(RegionalCocktailRules.isEligibleCocktail(ResourceLocation.parse("kaleidoscope_tavern:molotov"), false));
        assertFalse(RegionalCocktailRules.isEligibleCocktail(ResourceLocation.parse("kaleidoscope_tavern:molotov"), true));
    }

    @Test
    void staysAtOneBonusUntilAConfirmedRegionOrDimensionChange() {
        RegionalCocktailState active = drink(RegionalCocktailState.EMPTY, false);
        assertTrue(active.active());
        assertEquals(10.0, RegionalCocktailRules.HEALTH_BONUS);
        assertSame(active, drink(active, false));
        assertSame(active, RegionalCocktailRules.afterMove(active, ROTATING, OptionalInt.of(-1)));
        assertSame(active, RegionalCocktailRules.afterMove(active, ROTATING, OptionalInt.empty()));
        assertFalse(RegionalCocktailRules.afterMove(active, ROTATING, OptionalInt.of(0)).active());
        assertFalse(RegionalCocktailRules.afterMove(active, OVERWORLD, OptionalInt.of(-1)).active());

        RegionalCocktailState outside = RegionalCocktailRules.afterDrink(RegionalCocktailState.EMPTY, OVERWORLD, 0, false);
        assertFalse(RegionalCocktailRules.afterMove(outside, ROTATING, OptionalInt.empty()).active());
    }

    @Test
    void allowsRevisitsPerVisitAndRemembersThemInLifetimeMode() {
        RegionalCocktailState perVisit = leave(drink(RegionalCocktailState.EMPTY, false));
        assertTrue(drink(perVisit, false).active());

        RegionalCocktailState lifetime = leave(drink(RegionalCocktailState.EMPTY, true));
        assertEquals(List.of("dimblend:rotating#-1"), lifetime.consumedRegions());
        assertSame(lifetime, drink(lifetime, true));
        assertTrue(RegionalCocktailRules.afterDrink(lifetime, ROTATING, 0, true).active());
        assertTrue(RegionalCocktailRules.afterDrink(lifetime, OVERWORLD, -1, true).active());
        assertTrue(drink(lifetime, false).active());
    }

    @Test
    void deathCloneAndHeldTotemClearTheBonusAndRetainHistory() {
        RegionalCocktailState active = drink(RegionalCocktailState.EMPTY, true);
        RegionalCocktailState cleared = RegionalCocktailRules.afterDeathProtection(
                active, RegionalCocktailRules.CLEAR_ON_DEATH);
        assertFalse(cleared.active());
        assertEquals(active.consumedRegions(), cleared.consumedRegions());
        assertFalse(RegionalCocktailRules.needsHealthModifier(cleared, false));
        assertFalse(RegionalCocktailRules.needsIndicator(cleared, false));
        assertSame(cleared, RegionalCocktailRules.afterDeathProtection(cleared, true));

        RegionalCocktailState preserved = RegionalCocktailRules.afterDeathProtection(active, false);
        assertSame(active, preserved);
        assertSame(active, RegionalCocktailRules.afterMove(preserved, ROTATING, OptionalInt.of(-1)));
        assertFalse(leave(preserved).active());
    }

    @Test
    void restoresMissingIndicatorIndependentlyOfTheHealthModifier() {
        RegionalCocktailState active = drink(RegionalCocktailState.EMPTY, false);
        assertTrue(RegionalCocktailRules.needsHealthModifier(active, false));
        assertFalse(RegionalCocktailRules.needsHealthModifier(active, true));
        assertTrue(RegionalCocktailRules.needsIndicator(active, false));
        assertFalse(RegionalCocktailRules.needsIndicator(active, true));
        assertFalse(RegionalCocktailRules.needsHealthModifier(RegionalCocktailState.EMPTY, false));
        assertFalse(RegionalCocktailRules.needsIndicator(RegionalCocktailState.EMPTY, true));
    }

    @Test
    void persistsTheActiveRegionAndLifetimeHistory() {
        RegionalCocktailState active = drink(RegionalCocktailState.EMPTY, true);
        var encoded = RegionalCocktailState.CODEC.encodeStart(JsonOps.INSTANCE, active).getOrThrow();
        assertEquals(active, RegionalCocktailState.CODEC.parse(JsonOps.INSTANCE, encoded).getOrThrow());
    }

    private static RegionalCocktailState drink(RegionalCocktailState state, boolean lifetime) {
        return RegionalCocktailRules.afterDrink(state, ROTATING, -1, lifetime);
    }

    private static RegionalCocktailState leave(RegionalCocktailState state) {
        return RegionalCocktailRules.afterMove(state, ROTATING, OptionalInt.of(0));
    }
}
