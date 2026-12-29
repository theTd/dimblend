package dimblend.worldgen;

import dimblend.mirage.MirageWorldGenRegion;
import java.lang.reflect.Method;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.HugeFungusFeature;
import net.minecraft.world.level.levelgen.feature.TreeFeature;
import net.minecraft.world.level.levelgen.feature.configurations.FeatureConfiguration;
import net.minecraft.world.level.levelgen.feature.configurations.TreeConfiguration;
import net.minecraft.world.level.levelgen.feature.trunkplacers.BendingTrunkPlacer;

/** Suppress discarded surface trees before they can spill into an already shifted neighbour. */
public final class UndergroundTrees {
    private static final boolean ENABLED = true;
    private static final ThreadLocal<WorldGenLevel> DECORATING = new ThreadLocal<>();
    private static final String NBT_TREE =
            "dev.corgitaco.ohthetreesyoullgrow.world.level.levelgen.feature.TreeFromStructureNBTFeature";

    private UndergroundTrees() {}

    static void decorate(WorldGenLevel level, Runnable delegate) {
        if (!ENABLED || level instanceof MirageWorldGenRegion) {
            delegate.run();
            return;
        }
        WorldGenLevel previous = DECORATING.get();
        DECORATING.set(level);
        try {
            delegate.run();
        } finally {
            if (previous == null) {
                DECORATING.remove();
            } else {
                DECORATING.set(previous);
            }
        }
    }

    public static boolean suppress(WorldGenLevel level, int y, Feature<?> feature, FeatureConfiguration config) {
        return ENABLED && y >= OverworldSlice.UNDERGROUND.sourceMaxExclusiveY()
                && DECORATING.get() == level && isSurfaceTree(feature, config);
    }

    // The corridor's broad TreeLikeFeatures also catches roots, vines and cave vegetation.
    static boolean isSurfaceTree(Feature<?> feature, FeatureConfiguration config) {
        // RootSystemFeature only places cave roots if its nested azalea (bending trunk)
        // succeeds. Also keep explicitly rooted trees such as mangroves.
        if (config instanceof TreeConfiguration tree
                && ((tree.rootPlacer != null && tree.rootPlacer.isPresent())
                        || tree.trunkPlacer instanceof BendingTrunkPlacer)) {
            return false;
        }
        Class<?> type = feature.getClass();
        if (type == TreeFeature.class || type == HugeFungusFeature.class
                || feature == Feature.HUGE_BROWN_MUSHROOM || feature == Feature.HUGE_RED_MUSHROOM
                || (feature instanceof TreeFeature && type.getPackageName().equals("biomesoplenty.worldgen.feature.tree"))) {
            return true;
        }
        // Oh The Trees You'll Grow also generates sideways and upside-down trees.
        return type.getName().equals(NBT_TREE) && standardOrientation(config);
    }

    private static final ClassValue<Method> ORIENTATION = new ClassValue<>() {
        @Override
        protected Method computeValue(Class<?> type) {
            try {
                return type.getMethod("orientation");
            } catch (NoSuchMethodException ignored) {
                return null;
            }
        }
    };

    static boolean standardOrientation(Object config) {
        Method method = ORIENTATION.get(config.getClass());
        try {
            return method != null && method.invoke(config) instanceof Enum<?> value && value.name().equals("STANDARD");
        } catch (ReflectiveOperationException ignored) {
            return false;
        }
    }
}
