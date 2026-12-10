package dimblend.experience.compat.tavern;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;

record RegionalCocktailState(boolean active, String dimension, int region, List<String> consumedRegions) {
    static final RegionalCocktailState EMPTY = new RegionalCocktailState(false, "", 0, List.of());

    static final Codec<RegionalCocktailState> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.BOOL.optionalFieldOf("active", false).forGetter(RegionalCocktailState::active),
            Codec.STRING.optionalFieldOf("dimension", "").forGetter(RegionalCocktailState::dimension),
            Codec.INT.optionalFieldOf("region", 0).forGetter(RegionalCocktailState::region),
            Codec.STRING.listOf().optionalFieldOf("consumedRegions", List.of())
                    .forGetter(RegionalCocktailState::consumedRegions)
    ).apply(instance, RegionalCocktailState::new));

    RegionalCocktailState {
        consumedRegions = List.copyOf(consumedRegions);
    }

    RegionalCocktailState clearActive() {
        return consumedRegions.isEmpty() ? EMPTY : new RegionalCocktailState(false, "", 0, consumedRegions);
    }
}
