package dimblend.worldgen;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import net.minecraft.util.valueproviders.ConstantInt;
import net.minecraft.util.valueproviders.UniformInt;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;
import net.minecraft.world.level.levelgen.feature.configurations.TreeConfiguration;
import net.minecraft.world.level.levelgen.feature.featuresize.TwoLayersFeatureSize;
import net.minecraft.world.level.levelgen.feature.foliageplacers.RandomSpreadFoliagePlacer;
import net.minecraft.world.level.levelgen.feature.stateproviders.BlockStateProvider;
import net.minecraft.world.level.levelgen.feature.trunkplacers.BendingTrunkPlacer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class DecorationScopeTest {
    @BeforeAll
    static void bootstrap() throws ReflectiveOperationException {
        BandSeamTest.prepareMinecraftStatics();
    }

    private static WorldGenLevel region() {
        return (WorldGenLevel) Proxy.newProxyInstance(WorldGenLevel.class.getClassLoader(),
                new Class<?>[]{WorldGenLevel.class}, (self, method, args) -> {
                    throw new AssertionError("Unexpected world read: " + method);
                });
    }

    @Test
    void wallScopesIntersectByIdentityAndUnwindOnException() {
        var a = region();
        var b = region();
        try (var outer = FeatureWallClamp.enter(a, new FeatureWallClamp.Bounds(1, 100))) {
            assertThrows(IllegalArgumentException.class, () -> {
                try (var inner = FeatureWallClamp.enter(a, new FeatureWallClamp.Bounds(50, 200));
                     var other = FeatureWallClamp.enter(b, new FeatureWallClamp.Bounds(-10, 10))) {
                    assertFalse(FeatureWallClamp.permits(a, 10));
                    assertTrue(FeatureWallClamp.permits(b, 10));
                    assertTrue(FeatureWallClamp.permits(a, 50));
                    assertFalse(FeatureWallClamp.permits(a, 101));
                    throw new IllegalArgumentException();
                }
            });
            assertTrue(FeatureWallClamp.permits(a, 10));
            assertFalse(FeatureWallClamp.permits(a, 0));
            assertTrue(FeatureWallClamp.permits(b, 50));
        }
        assertTrue(FeatureWallClamp.permits(a, 0));
    }

    @Test
    void onlyDiscardedSurfaceTreesAreSuppressedInTheUndergroundDelegate() {
        var a = region();
        var b = region();
        var config = NoneFeatureConfiguration.INSTANCE;
        assertFalse(UndergroundTrees.suppress(a, 65, Feature.TREE, config));
        assertThrows(IllegalStateException.class, () -> UndergroundTrees.decorate(a, () -> {
            for (var tree : new Feature<?>[]{Feature.TREE, Feature.HUGE_FUNGUS,
                    Feature.HUGE_RED_MUSHROOM, Feature.HUGE_BROWN_MUSHROOM}) {
                assertFalse(UndergroundTrees.suppress(a, 20, tree, config));
                assertFalse(UndergroundTrees.suppress(a, 31, tree, config));
                assertTrue(UndergroundTrees.suppress(a, 32, tree, config));
                assertTrue(UndergroundTrees.suppress(a, 65, tree, config));
                assertFalse(UndergroundTrees.suppress(b, 65, tree, config));
            }
            // Mineshaft pieces are structures, not configured features. Leave cave and ore features alone.
            for (var other : new Feature<?>[]{Feature.ROOT_SYSTEM, Feature.BLOCK_COLUMN, Feature.ORE,
                    Feature.CORAL_TREE, Feature.GEODE, Feature.LARGE_DRIPSTONE, Feature.WEEPING_VINES}) {
                assertFalse(UndergroundTrees.suppress(a, 65, other, config));
            }
            UndergroundTrees.decorate(b, () -> assertTrue(UndergroundTrees.suppress(b, 65, Feature.TREE, config)));
            assertTrue(UndergroundTrees.suppress(a, 65, Feature.TREE, config));
            throw new IllegalStateException();
        }));
        assertFalse(UndergroundTrees.suppress(a, 65, Feature.TREE, config));
    }

    @Test
    void rootSystemCanStillPlaceItsNestedAzaleaAboveTheCut() {
        var level = region();
        var azalea = new TreeConfiguration.TreeConfigurationBuilder(
                BlockStateProvider.simple(Blocks.OAK_LOG),
                new BendingTrunkPlacer(4, 2, 0, 3, UniformInt.of(1, 2)),
                BlockStateProvider.simple(Blocks.AZALEA_LEAVES),
                new RandomSpreadFoliagePlacer(ConstantInt.of(3), ConstantInt.of(0), ConstantInt.of(2), 50),
                new TwoLayersFeatureSize(1, 0, 1)).dirt(BlockStateProvider.simple(Blocks.ROOTED_DIRT)).forceDirt().build();
        UndergroundTrees.decorate(level, () -> assertFalse(UndergroundTrees.suppress(level, 65, Feature.TREE, azalea)));
    }

    enum Orientation { STANDARD, UPSIDE_DOWN, SIDEWAYS }
    record NbtConfig(Orientation orientation) {}

    @Test
    void optionalNbtTreesMustBeKnownUpright() {
        assertTrue(UndergroundTrees.standardOrientation(new NbtConfig(Orientation.STANDARD)));
        assertFalse(UndergroundTrees.standardOrientation(new NbtConfig(Orientation.UPSIDE_DOWN)));
        assertFalse(UndergroundTrees.standardOrientation(new NbtConfig(Orientation.SIDEWAYS)));
        assertFalse(UndergroundTrees.standardOrientation(new Object()));
    }
}
