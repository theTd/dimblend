package dimblend.worldgen;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import java.util.stream.Stream;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;

public final class RotatingBiomeSource extends BiomeSource {
    public static final MapCodec<RotatingBiomeSource> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
            BiomeSource.CODEC.listOf().fieldOf("sources").forGetter(source -> source.sources),
            Codec.INT.optionalFieldOf("band_size", BandIndex.DEFAULT_BAND_SIZE).forGetter(source -> source.bandSize)
    ).apply(instance, RotatingBiomeSource::new));

    /** BOP 的腐化群系只注册在 highlands 池里；走廊内退回 vanilla highlands。 */
    private static final ResourceKey<Biome> BOP_END_CORRUPTION = ResourceKey.create(
            Registries.BIOME, ResourceLocation.fromNamespaceAndPath("biomesoplenty", "end_corruption"));
    /**
     * Protects {@code |z| <= 256} with the corridor's 15-block margin for feature spillover.
     * Both the biome source and the generated chunk palette use these inclusive quart bounds.
     */
    private static final int END_CORRUPTION_FILTER_QUART_Z = 67;

    private final List<BiomeSource> sources;
    private final int bandSize;
    @javax.annotation.Nullable
    private volatile Holder<Biome> endHighlands;
    private volatile boolean endHighlandsResolved;
    @javax.annotation.Nullable
    private RotatingChunkGenerator generator;

    public RotatingBiomeSource(List<BiomeSource> sources, int bandSize) {
        if (sources.isEmpty()) {
            throw new IllegalArgumentException("sources empty");
        }
        if (bandSize < BandIndex.SEAM_WIDTH || bandSize % 16 != 0) {
            throw new IllegalArgumentException("bandSize");
        }
        this.sources = List.copyOf(sources);
        this.bandSize = bandSize;
    }

    void bind(RotatingChunkGenerator generator) {
        this.generator = generator;
    }

    @Override
    protected MapCodec<? extends BiomeSource> codec() {
        return CODEC;
    }

    @Override
    protected Stream<Holder<Biome>> collectPossibleBiomes() {
        return this.sources.stream().flatMap(source -> source.possibleBiomes().stream());
    }

    @Override
    public Holder<Biome> getNoiseBiome(int x, int y, int z, Climate.Sampler sampler) {
        int blockX = x << 2;
        int region = BandLayout.regionOfBlockX(blockX, this.bandSize);
        RotatingChunkGenerator rotating = this.generator;
        BandLayout layout = rotating == null ? null : rotating.layoutOrNull();
        if (layout == null) {
            int index = rotating == null ? 0 : BandLayout.fixedDelegateIndex(region, rotating.delegates());
            return filterEndCorruption(this.sources.get(index).getNoiseBiome(x, y, z, sampler), z);
        }
        if (layout.touchesSurfaceTwilightSeam(blockX, this.bandSize)) {
            float overworldWeight = layout.surfaceTwilightSeamWeight(blockX, this.bandSize);
            int index = overworldWeight >= 0.5f
                    ? layout.surfaceDelegateForSeam(blockX, this.bandSize)
                    : layout.twilightDelegateForSeam(blockX, this.bandSize);
            return filterEndCorruption(this.sources.get(index).getNoiseBiome(x, y, z, sampler), z);
        }
        int index = layout.delegateIndex(region);
        return filterEndCorruption(this.sources.get(index).getNoiseBiome(x, y, z, sampler), z);
    }

    private static boolean suppressEndCorruption(int quartZ) {
        return quartZ >= -END_CORRUPTION_FILTER_QUART_Z && quartZ <= END_CORRUPTION_FILTER_QUART_Z;
    }

    static boolean overlapsCorruptionWindow(int minBlockZ) {
        int minQuartZ = minBlockZ >> 2;
        return minQuartZ <= END_CORRUPTION_FILTER_QUART_Z && minQuartZ + 3 >= -END_CORRUPTION_FILTER_QUART_Z;
    }

    private Holder<Biome> filterEndCorruption(Holder<Biome> answer, int quartZ) {
        if (!suppressEndCorruption(quartZ) || !answer.is(BOP_END_CORRUPTION)) {
            return answer;
        }
        Holder<Biome> highlands = this.endHighlandsBiome();
        return highlands != null ? highlands : answer;
    }

    /**
     * The End delegate fills its own palette directly, including any blended biomes. Replace
     * corruption cells in that palette before later generation passes read it.
     */
    static void filterEndCorruptionPalette(ChunkAccess chunk, Holder<Biome> highlands, Climate.Sampler sampler) {
        int minQuartZ = chunk.getPos().getMinBlockZ() >> 2;
        for (LevelChunkSection section : chunk.getSections()) {
            if (!section.getBiomes().maybeHas(biome -> biome.is(BOP_END_CORRUPTION))) {
                continue;
            }
            section.fillBiomesFromNoise((x, y, z, ignored) -> {
                Holder<Biome> biome = section.getNoiseBiome(x, y, z);
                return suppressEndCorruption(minQuartZ + z) && biome.is(BOP_END_CORRUPTION) ? highlands : biome;
            }, sampler, 0, 0, 0);
        }
    }

    /** Resolve the replacement once from the union of delegate biome sets. */
    @javax.annotation.Nullable
    private Holder<Biome> endHighlandsBiome() {
        if (!this.endHighlandsResolved) {
            Holder<Biome> found = null;
            for (Holder<Biome> candidate : this.possibleBiomes()) {
                if (candidate.is(Biomes.END_HIGHLANDS)) {
                    found = candidate;
                    break;
                }
            }
            this.endHighlands = found;
            this.endHighlandsResolved = true;
        }
        return this.endHighlands;
    }
}
