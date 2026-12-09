package dimblend.worldgen;

import com.google.common.base.Suppliers;
import com.google.common.collect.ImmutableSet;
import dimblend.mixin.BiomeSourceCacheAccessor;
import java.util.List;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterLists;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import org.jetbrains.annotations.Nullable;

public final class OverworldBiomeSourcePairing {
    private static final ResourceKey<LevelStem> ROTATING = ResourceKey.create(
            Registries.LEVEL_STEM, ResourceLocation.fromNamespaceAndPath("dimblend", "rotating"));

    private OverworldBiomeSourcePairing() {}

    public static void onServerAboutToStart(ServerAboutToStartEvent event) {
        Registry<LevelStem> stems = event.getServer().registryAccess().registryOrThrow(Registries.LEVEL_STEM);
        LevelStem overworld = stems.get(LevelStem.OVERWORLD);
        LevelStem rotating = stems.get(ROTATING);
        if (overworld != null && rotating != null && rotating.generator() instanceof RotatingChunkGenerator generator) {
            pair(overworld.generator(), generator, SourceAccess.MIXINS);
        }
    }

    static void pair(ChunkGenerator overworld, RotatingChunkGenerator rotating, SourceAccess sources) {
        MultiNoiseBiomeSource source = overworldNoiseSource(overworld);
        if (source == null) {
            return;
        }
        Climate.ParameterList<Holder<Biome>> parameters = sources.explicitParameters(source);
        if (parameters == null) {
            return;
        }

        var entries = List.copyOf(parameters.values());
        boolean paired = false;
        for (ChunkGenerator delegate : rotating.delegates()) {
            ChunkGenerator inner = delegate instanceof SlicedOverworldChunkGenerator sliced ? sliced.inner() : delegate;
            MultiNoiseBiomeSource target = overworldNoiseSource(inner);
            if (target == null || !target.stable(MultiNoiseBiomeSourceParameterLists.OVERWORLD)) {
                continue;
            }
            // Rebuild the search tree from the base entries. TerraBlender adds its own
            // mutable per-world state to each ParameterList during the LOWEST listener.
            sources.installParameters(target, new Climate.ParameterList<>(entries));
            sources.refreshPossibleBiomes(target);
            inner.refreshFeaturesPerStep();
            refreshSliceCaches(delegate, inner, sources);
            paired = true;
        }
        if (paired) {
            sources.refreshPossibleBiomes(rotating.getBiomeSource());
            rotating.refreshFeaturesPerStep();
        }
    }

    @Nullable
    private static MultiNoiseBiomeSource overworldNoiseSource(ChunkGenerator generator) {
        if (generator instanceof NoiseBasedChunkGenerator noise
                && noise.generatorSettings().is(NoiseGeneratorSettings.OVERWORLD)
                && noise.getBiomeSource() instanceof MultiNoiseBiomeSource source) {
            return source;
        }
        return null;
    }

    /** TerraBlender may append more biomes after the pairing listener clears the caches. */
    public static void refreshAfterTerraBlender(RotatingChunkGenerator rotating) {
        for (ChunkGenerator delegate : rotating.delegates()) {
            ChunkGenerator inner = delegate instanceof SlicedOverworldChunkGenerator sliced ? sliced.inner() : delegate;
            inner.refreshFeaturesPerStep();
            refreshSliceCaches(delegate, inner, SourceAccess.MIXINS);
        }
        SourceAccess.MIXINS.refreshPossibleBiomes(rotating.getBiomeSource());
        rotating.refreshFeaturesPerStep();
    }

    private static void refreshSliceCaches(ChunkGenerator delegate, ChunkGenerator inner, SourceAccess sources) {
        if (delegate == inner) {
            return;
        }
        if (delegate.getBiomeSource() != inner.getBiomeSource()) {
            sources.refreshPossibleBiomes(delegate.getBiomeSource());
        }
        delegate.refreshFeaturesPerStep();
    }

    public interface RuntimeParameters {
        @Nullable
        Climate.ParameterList<Holder<Biome>> dimblend$explicitParameters();

        void dimblend$pairParameters(Climate.ParameterList<Holder<Biome>> parameters);
    }

    // Plain JUnit runs without Mixin transformations. The test adapter replaces only the field access.
    interface SourceAccess {
        SourceAccess MIXINS = new SourceAccess() {
            @Override
            public Climate.ParameterList<Holder<Biome>> explicitParameters(MultiNoiseBiomeSource source) {
                return ((RuntimeParameters) source).dimblend$explicitParameters();
            }

            @Override
            public void installParameters(MultiNoiseBiomeSource source, Climate.ParameterList<Holder<Biome>> parameters) {
                ((RuntimeParameters) source).dimblend$pairParameters(parameters);
            }

            @Override
            public void refreshPossibleBiomes(BiomeSource source) {
                BiomeSourceCacheAccessor cache = (BiomeSourceCacheAccessor) source;
                cache.dimblend$setPossibleBiomes(Suppliers.memoize(
                        () -> cache.dimblend$collectPossibleBiomes().collect(ImmutableSet.toImmutableSet())));
            }
        };

        @Nullable
        Climate.ParameterList<Holder<Biome>> explicitParameters(MultiNoiseBiomeSource source);

        void installParameters(MultiNoiseBiomeSource source, Climate.ParameterList<Holder<Biome>> parameters);

        void refreshPossibleBiomes(BiomeSource source);
    }
}
