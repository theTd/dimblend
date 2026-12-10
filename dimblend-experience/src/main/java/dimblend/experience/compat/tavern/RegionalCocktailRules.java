package dimblend.experience.compat.tavern;

import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import net.minecraft.resources.ResourceLocation;

public final class RegionalCocktailRules {
    public static final boolean ONCE_PER_REGION_LIFETIME = false;
    public static final boolean CLEAR_ON_DEATH = true;
    static final double HEALTH_BONUS = 10.0;

    private static final ResourceLocation MOLOTOV = ResourceLocation.fromNamespaceAndPath("kaleidoscope_tavern", "molotov");

    static boolean isEligibleCocktail(ResourceLocation itemId, boolean cocktailItem) {
        return cocktailItem && !itemId.getPath().equals("mystery_cocktail") && !itemId.equals(MOLOTOV);
    }

    static RegionalCocktailState afterMove(RegionalCocktailState state, String dimension, OptionalInt region) {
        if (state.active() && (!state.dimension().equals(dimension)
                || (region.isPresent() && state.region() != region.getAsInt()))) {
            return state.clearActive();
        }
        return state;
    }

    /** Apply a finished drink after checking the active state's region. */
    static RegionalCocktailState afterDrink(RegionalCocktailState state, String dimension, int region,
            boolean oncePerRegionLifetime) {
        if (state.active()) {
            return state;
        }
        List<String> consumedRegions = state.consumedRegions();
        if (oncePerRegionLifetime) {
            String key = dimension + "#" + region;
            if (consumedRegions.contains(key)) {
                return state;
            }
            consumedRegions = new ArrayList<>(consumedRegions);
            consumedRegions.add(key);
        }
        return new RegionalCocktailState(true, dimension, region, consumedRegions);
    }

    static RegionalCocktailState afterDeathProtection(RegionalCocktailState state, boolean clear) {
        return clear && state.active() ? state.clearActive() : state;
    }

    static boolean needsHealthModifier(RegionalCocktailState state, boolean hasModifier) {
        return state.active() && !hasModifier;
    }

    static boolean needsIndicator(RegionalCocktailState state, boolean hasIndicator) {
        return state.active() && !hasIndicator;
    }

    private RegionalCocktailRules() {
    }
}
