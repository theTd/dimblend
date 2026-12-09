package dimblend.worldgen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.google.common.base.Suppliers;
import com.google.common.collect.ImmutableSet;
import com.mojang.datafixers.util.Either;
import com.mojang.datafixers.util.Pair;
import dimblend.TestSourceTree;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Stream;
import net.minecraft.SharedConstants;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.RegistryDataLoader;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.packs.FilePackResources;
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.server.packs.repository.ServerPacksSource;
import net.minecraft.server.packs.resources.MultiPackResourceManager;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.FeatureSorter;
import net.minecraft.world.level.biome.FixedBiomeSource;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterList;
import net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterLists;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.neoforged.fml.loading.LoadingModList;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class OverworldBiomeSourcePairingTest {
    private static final TestSourceAccess ACCESS = new TestSourceAccess();
    private static RegistryAccess vanilla;

    @BeforeAll
    static void bootstrap() throws ReflectiveOperationException {
        if (LoadingModList.get() == null) {
            LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        }
        SharedConstants.tryDetectVersion();
        write(field(Bootstrap.class, "isBootstrapped"), null, true);
        // Populate vanilla dispatch codecs without freezing the built-in registries.
        // OrePileRulesTest registers its own probe blocks in the same JUnit JVM.
        if (BuiltInRegistries.CHUNK_GENERATOR.keySet().isEmpty()) {
            Method createContents = BuiltInRegistries.class.getDeclaredMethod("createContents");
            createContents.setAccessible(true);
            createContents.invoke(null);
        }
        try (var resources = new MultiPackResourceManager(PackType.SERVER_DATA,
                List.of(ServerPacksSource.createVanillaPackSource()))) {
            vanilla = loadWorldgen(resources);
        }
    }

    @Test
    void copiesParametersIndependentlyAndRebuildsAlreadyComputedCaches() {
        var surfaceNoise = preset(vanilla, NoiseGeneratorSettings.OVERWORLD);
        var undergroundNoise = preset(vanilla, NoiseGeneratorSettings.OVERWORLD);
        var surface = SlicedOverworldChunkGenerator.parse(surfaceNoise, OverworldSlice.SURFACE);
        var underground = SlicedOverworldChunkGenerator.parse(undergroundNoise, OverworldSlice.UNDERGROUND);
        var rotating = rotating(surface, underground);
        var generators = List.of(surfaceNoise, undergroundNoise, surface, underground, rotating);
        var before = generators.stream().map(OverworldBiomeSourcePairingTest::features).toList();
        var marker = vanilla.lookupOrThrow(Registries.BIOME).getOrThrow(Biomes.END_HIGHLANDS);
        assertTrue(generators.stream().noneMatch(gen -> gen.getBiomeSource().possibleBiomes().contains(marker)));

        var overworld = explicit(vanilla, NoiseGeneratorSettings.OVERWORLD, marker);
        OverworldBiomeSourcePairing.pair(overworld, rotating, ACCESS);

        var original = ACCESS.explicitParameters(multiNoise(overworld));
        var surfaceParameters = ACCESS.explicitParameters(multiNoise(surfaceNoise));
        var undergroundParameters = ACCESS.explicitParameters(multiNoise(undergroundNoise));
        assertEquals(original.values(), surfaceParameters.values());
        assertEquals(original.values(), undergroundParameters.values());
        assertNotSame(original, surfaceParameters);
        assertNotSame(original, undergroundParameters);
        assertNotSame(surfaceParameters, undergroundParameters);
        assertSame(surfaceNoise.getBiomeSource(), surface.getBiomeSource());
        assertSame(undergroundNoise.getBiomeSource(), ((SlicedOverworldBiomeSource) underground.getBiomeSource()).inner());

        for (int i = 0; i < generators.size(); i++) {
            ChunkGenerator generator = generators.get(i);
            assertEquals(Set.of(marker), generator.getBiomeSource().possibleBiomes());
            var after = features(generator);
            assertNotSame(before.get(i), after);
            assertEquals(marker.value().getGenerationSettings().features().stream().map(step -> step.stream()
                    .map(Holder::value).toList()).toList(), after.stream().map(FeatureSorter.StepFeatureData::features).toList());
        }
    }

    @Test
    void preservesVanillaAndCustomGeneratorSettingsAndBiomeSources() {
        var marker = vanilla.lookupOrThrow(Registries.BIOME).getOrThrow(Biomes.END_HIGHLANDS);
        var overworld = explicit(vanilla, NoiseGeneratorSettings.OVERWORLD, marker);
        var preset = preset(vanilla, NoiseGeneratorSettings.OVERWORLD);
        var wrongSettings = preset(vanilla, NoiseGeneratorSettings.NETHER);
        var custom = explicit(vanilla, NoiseGeneratorSettings.OVERWORLD, marker);
        var fixed = new NoiseBasedChunkGenerator(new FixedBiomeSource(marker), overworld.generatorSettings());

        var before = features(preset);
        var presetGraph = rotating(preset);
        OverworldBiomeSourcePairing.pair(preset(vanilla, NoiseGeneratorSettings.OVERWORLD), presetGraph, ACCESS);
        OverworldBiomeSourcePairing.pair(explicit(vanilla, NoiseGeneratorSettings.NETHER, marker), presetGraph, ACCESS);
        assertTrue(multiNoise(preset).stable(MultiNoiseBiomeSourceParameterLists.OVERWORLD));
        assertSame(before, features(preset));

        var customParameters = ACCESS.explicitParameters(multiNoise(custom));
        var fallbackFeatures = List.of(features(wrongSettings), features(custom), features(fixed));
        OverworldBiomeSourcePairing.pair(overworld, rotating(preset, wrongSettings, custom, fixed), ACCESS);
        assertEquals(Set.of(marker), preset.getBiomeSource().possibleBiomes());
        assertTrue(multiNoise(wrongSettings).stable(MultiNoiseBiomeSourceParameterLists.OVERWORLD));
        assertSame(customParameters, ACCESS.explicitParameters(multiNoise(custom)));
        assertSame(fallbackFeatures.get(0), features(wrongSettings));
        assertSame(fallbackFeatures.get(1), features(custom));
        assertSame(fallbackFeatures.get(2), features(fixed));
    }

    @Test
    void terralithSeedOneRestoresOceanBiomesAndKeepsRealMushroomIslands() {
        String jarName = "Terralith_1.21.x_v2.5.8.jar";
        Path dimblend = TestSourceTree.mainFile("").getParent().getParent();
        var jar = Stream.of(Path.of("E:/misc/TrainTripWorld/mods", jarName), dimblend.resolve("run/mods").resolve(jarName))
                .filter(Files::isRegularFile).findFirst();
        assumeTrue(jar.isPresent(), jarName + " is required for the Terralith regression");

        var location = new PackLocationInfo("terralith", Component.literal("Terralith"), PackSource.DEFAULT, Optional.empty());
        try (var resources = new MultiPackResourceManager(PackType.SERVER_DATA, List.of(
                ServerPacksSource.createVanillaPackSource(),
                new FilePackResources.FileResourcesSupplier(jar.orElseThrow()).openPrimary(location)))) {
            var worldgen = loadWorldgen(resources);
            var stems = RegistryDataLoader.load(resources, worldgen, RegistryDataLoader.DIMENSION_REGISTRIES);
            var overworld = stems.registryOrThrow(Registries.LEVEL_STEM).getOrThrow(LevelStem.OVERWORLD).generator();
            var surfaceNoise = preset(worldgen, NoiseGeneratorSettings.OVERWORLD);
            var surface = SlicedOverworldChunkGenerator.parse(surfaceNoise, OverworldSlice.SURFACE);
            var random = RandomState.create(surfaceNoise.generatorSettings().value(),
                    worldgen.lookupOrThrow(Registries.NOISE), 1L);
            var height = LevelHeightAccessor.create(surface.getMinY(), surface.getGenDepth());
            var mushroom = worldgen.lookupOrThrow(Registries.BIOME).getOrThrow(Biomes.MUSHROOM_FIELDS);
            assertEquals(0x9A8BE4, mushroom.value().getWaterColor());

            var points = List.of(new Column(7536, 1888), new Column(7552, 2112));
            for (Column point : points) {
                assertEquals(Biomes.MUSHROOM_FIELDS, biomeAt(surface.getBiomeSource(), point, 64, random));
                assertTrue(terrainY(surface, point, height, random) < surface.getSeaLevel(), point::toString);
            }
            OverworldBiomeSourcePairing.pair(overworld, rotating(surface), ACCESS);
            for (Column point : points) {
                assertEquals(Biomes.DEEP_LUKEWARM_OCEAN, biomeAt(overworld.getBiomeSource(), point, 64, random));
                assertEquals(Biomes.DEEP_LUKEWARM_OCEAN, biomeAt(surface.getBiomeSource(), point, 64, random));
            }
            for (Column island : List.of(new Column(-13824, -4096), new Column(-13440, -13440))) {
                assertEquals(Biomes.MUSHROOM_FIELDS, biomeAt(overworld.getBiomeSource(), island, 64, random));
                assertEquals(Biomes.MUSHROOM_FIELDS, biomeAt(surface.getBiomeSource(), island, 64, random));
                assertTrue(terrainY(surface, island, height, random) >= surface.getSeaLevel(), island::toString);
            }
        }
    }

    private static int terrainY(ChunkGenerator generator, Column point, LevelHeightAccessor height, RandomState random) {
        // Heightmap reports the first free block above the terrain.
        return generator.getBaseHeight(point.x(), point.z(), Heightmap.Types.OCEAN_FLOOR_WG, height, random) - 1;
    }

    private static ResourceKey<Biome> biomeAt(BiomeSource source, Column point, int y, RandomState random) {
        return source.getNoiseBiome(QuartPos.fromBlock(point.x()), QuartPos.fromBlock(y), QuartPos.fromBlock(point.z()),
                random.sampler()).unwrapKey().orElseThrow();
    }

    private record Column(int x, int z) {}

    private static RegistryAccess loadWorldgen(MultiPackResourceManager resources) {
        return RegistryDataLoader.load(resources, RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY),
                RegistryDataLoader.WORLDGEN_REGISTRIES);
    }

    private static NoiseBasedChunkGenerator preset(RegistryAccess registries, ResourceKey<NoiseGeneratorSettings> settings) {
        var preset = registries.lookupOrThrow(Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST)
                .getOrThrow(MultiNoiseBiomeSourceParameterLists.OVERWORLD);
        return new NoiseBasedChunkGenerator(MultiNoiseBiomeSource.createFromPreset(preset),
                registries.lookupOrThrow(Registries.NOISE_SETTINGS).getOrThrow(settings));
    }

    private static NoiseBasedChunkGenerator explicit(RegistryAccess registries, ResourceKey<NoiseGeneratorSettings> settings,
                                                      Holder<Biome> biome) {
        var parameters = new Climate.ParameterList<>(List.of(Pair.of(Climate.parameters(0, 0, 0, 0, 0, 0, 0), biome)));
        return new NoiseBasedChunkGenerator(MultiNoiseBiomeSource.createFromList(parameters),
                registries.lookupOrThrow(Registries.NOISE_SETTINGS).getOrThrow(settings));
    }

    private static RotatingChunkGenerator rotating(ChunkGenerator... generators) {
        return new RotatingChunkGenerator(List.of(generators), BandIndex.DEFAULT_BAND_SIZE);
    }

    private static MultiNoiseBiomeSource multiNoise(ChunkGenerator generator) {
        return (MultiNoiseBiomeSource) generator.getBiomeSource();
    }

    @SuppressWarnings("unchecked")
    private static List<FeatureSorter.StepFeatureData> features(ChunkGenerator generator) {
        var supplier = (Supplier<List<FeatureSorter.StepFeatureData>>) read(
                field(ChunkGenerator.class, "featuresPerStep"), generator);
        return supplier.get();
    }

    // JUnit uses untransformed Minecraft. These operations stand in for the field access and
    // parameters() override supplied by the two production mixins.
    private static final class TestSourceAccess implements OverworldBiomeSourcePairing.SourceAccess {
        private final Field parameters = field(MultiNoiseBiomeSource.class, "parameters");
        private final Field possibleBiomes = field(BiomeSource.class, "possibleBiomes");
        private final Method collectPossibleBiomes;

        private TestSourceAccess() {
            try {
                collectPossibleBiomes = BiomeSource.class.getDeclaredMethod("collectPossibleBiomes");
                collectPossibleBiomes.setAccessible(true);
            } catch (ReflectiveOperationException exception) {
                throw new AssertionError(exception);
            }
        }

        @Override
        @SuppressWarnings("unchecked")
        public Climate.ParameterList<Holder<Biome>> explicitParameters(MultiNoiseBiomeSource source) {
            var entries = (Either<Climate.ParameterList<Holder<Biome>>, Holder<MultiNoiseBiomeSourceParameterList>>)
                    read(parameters, source);
            return entries.left().orElse(null);
        }

        @Override
        public void installParameters(MultiNoiseBiomeSource source, Climate.ParameterList<Holder<Biome>> replacement) {
            write(parameters, source, Either.left(replacement));
        }

        @Override
        public void refreshPossibleBiomes(BiomeSource source) {
            Supplier<Set<Holder<Biome>>> cache = Suppliers.memoize(() -> {
                try {
                    @SuppressWarnings("unchecked")
                    var biomes = (Stream<Holder<Biome>>) collectPossibleBiomes.invoke(source);
                    return biomes.collect(ImmutableSet.toImmutableSet());
                } catch (ReflectiveOperationException exception) {
                    throw new AssertionError(exception);
                }
            });
            write(possibleBiomes, source, cache);
        }
    }

    private static Field field(Class<?> owner, String name) {
        try {
            Field field = owner.getDeclaredField(name);
            field.setAccessible(true);
            return field;
        } catch (ReflectiveOperationException exception) {
            throw new AssertionError(exception);
        }
    }

    private static Object read(Field field, Object owner) {
        try {
            return field.get(owner);
        } catch (IllegalAccessException exception) {
            throw new AssertionError(exception);
        }
    }

    private static void write(Field field, Object owner, Object value) {
        try {
            field.set(owner, value);
        } catch (IllegalAccessException exception) {
            throw new AssertionError(exception);
        }
    }
}
