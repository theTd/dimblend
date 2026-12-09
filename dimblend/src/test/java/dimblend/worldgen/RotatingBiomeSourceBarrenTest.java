package dimblend.worldgen;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.serialization.MapCodec;
import dimblend.api.RegionOverrides;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderOwner;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.Climate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** The legacy force-End identifier never overwrites an End delegate's biome answer. */
class RotatingBiomeSourceBarrenTest {
    private static final int BAND_SIZE = BandIndex.DEFAULT_BAND_SIZE;
    private static final int FORCED_END_REGION = 40;

    private static final HolderOwner<Biome> OWNER = new HolderOwner<>() {
    };
    private static final Holder<Biome> BARRENS = holder(Biomes.END_BARRENS);
    private static final Holder<Biome> HIGHLANDS = holder(Biomes.END_HIGHLANDS);
    private static final Holder<Biome> SMALL_ISLANDS = holder(Biomes.SMALL_END_ISLANDS);

    @BeforeAll
    static void prepareMinecraftStatics() throws ReflectiveOperationException {
        RotatingChunkGeneratorStartupTest.prepareMinecraftStatics();
    }

    @AfterEach
    void detachFakeOverrides() {
        RegionOverrides.Impl.install(RegionOverrides.Impl.NONE);
    }

    @Test
    void forcedEndKeepsTheDelegateAnswerEvenWhenEndBarrensIsAvailable() {
        force(FORCED_END_REGION);
        RotatingBiomeSource source = sourceOf(List.of(HIGHLANDS, SMALL_ISLANDS, BARRENS));

        assertSame(HIGHLANDS, source.getNoiseBiome(quartInForcedEnd(0), 16, 0, null));
        assertSame(HIGHLANDS, source.getNoiseBiome(quartInForcedEnd(BAND_SIZE - 4), 16, 0, null));

        RotatingBiomeSource islands = sourceOf(List.of(SMALL_ISLANDS, HIGHLANDS, BARRENS));
        assertSame(SMALL_ISLANDS, islands.getNoiseBiome(quartInForcedEnd(255), 100, 0, null));
    }

    @Test
    void neighboursOfTheForcedRegionKeepTheirDelegateAnswer() {
        force(FORCED_END_REGION);
        RotatingBiomeSource source = sourceOf(List.of(HIGHLANDS, BARRENS));

        assertSame(HIGHLANDS,
                source.getNoiseBiome(quart((FORCED_END_REGION - 1) * BAND_SIZE), 16, 0, null));
        assertSame(HIGHLANDS,
                source.getNoiseBiome(quart((FORCED_END_REGION + 1) * BAND_SIZE), 16, 0, null));
    }

    @Test
    void noOverrideLeavesEveryRegionOnItsDelegate() {
        RotatingBiomeSource source = sourceOf(List.of(HIGHLANDS, BARRENS));

        assertSame(HIGHLANDS, source.getNoiseBiome(quartInForcedEnd(0), 16, 0, null));
        assertTrue(RegionOverrides.overrideOf(FORCED_END_REGION).isEmpty());
    }

    /** One stub source whose whole biome set is {@code offered} and which answers {@code offered.get(0)}. */
    private static RotatingBiomeSource sourceOf(List<Holder<Biome>> offered) {
        return new RotatingBiomeSource(List.of(new StubBiomeSource(offered)), BAND_SIZE);
    }

    /** Quart X inside the forced region, offset 0..bandSize-4 blocks from its west edge. */
    private static int quartInForcedEnd(int offset) {
        return quart(FORCED_END_REGION * BAND_SIZE + offset);
    }

    private static int quart(int blockX) {
        return blockX >> 2;
    }

    /** A {@code Holder.Reference} identified by its key: enough for the name lookup, no registry needed. */
    private static Holder<Biome> holder(ResourceKey<Biome> key) {
        return Holder.Reference.createStandAlone(OWNER, key);
    }

    /** Installs a fake api implementation: only {@code regions} are forced to the End. */
    private static void force(int... regions) {
        Set<Integer> barren = new HashSet<>();
        for (int region : regions) {
            barren.add(region);
        }
        RegionOverrides.Impl.install(new RegionOverrides.Impl() {
            @Override
            public boolean forceLane(MinecraftServer server, int region, RegionOverrides.Override override) {
                return false;
            }

            @Override
            public Optional<RegionOverrides.Override> overrideOf(int region) {
                return barren.contains(region)
                        ? Optional.of(RegionOverrides.Override.END_BARREN)
                        : Optional.empty();
            }
        });
    }

    /** Answers its first offered biome everywhere and offers exactly that list. */
    private static final class StubBiomeSource extends BiomeSource {
        private final List<Holder<Biome>> offered;
        private final MapCodec<StubBiomeSource> codec = MapCodec.unit(this);

        private StubBiomeSource(List<Holder<Biome>> offered) {
            this.offered = List.copyOf(offered);
        }

        @Override
        protected MapCodec<? extends BiomeSource> codec() {
            return this.codec;
        }

        @Override
        protected Stream<Holder<Biome>> collectPossibleBiomes() {
            return this.offered.stream();
        }

        @Override
        public Holder<Biome> getNoiseBiome(int x, int y, int z, Climate.Sampler sampler) {
            return this.offered.get(0);
        }
    }
}