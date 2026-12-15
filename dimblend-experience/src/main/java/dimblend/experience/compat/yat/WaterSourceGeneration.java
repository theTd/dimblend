package dimblend.experience.compat.yat;

import dev.minhnh.yetanotherthirst.core.thirst.ThirstConfig;
import dimblend.experience.compat.sable.SableWaterClear;
import net.minecraft.server.level.GenerationChunkHolder;
import net.minecraft.util.StaticCache2D;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkDependencies;
import net.minecraft.world.level.chunk.status.ChunkPyramid;
import net.minecraft.world.level.chunk.status.ChunkStatus;

/**
 * LIGHT also runs on load. Only classify a center advancing past INITIALIZE_LIGHT.
 *
 * <p>Reading the eight neighbour chunks is only sound when {@code INITIALIZE_LIGHT} really waits
 * for the radius-2 {@code FEATURES} barrier that the core {@code dimblend} mod installs through
 * {@code CorridorLavaChunkPyramidMixin} → {@code CorridorLavaSources#finalizationDependencies}
 * ({@code addRequirement(ChunkStatus.FEATURES, 2)}). Vanilla's {@code INITIALIZE_LIGHT} step only
 * requires {@code FEATURES} in the center. Without the barrier, border reads return {@code -1}
 * (unknown), so bodies that touch the border keep their altitude band. Interior bodies still classify.
 */
public final class WaterSourceGeneration {
    /** Radius at which {@code INITIALIZE_LIGHT} must already have completed {@code FEATURES}. */
    private static final int NEIGHBOUR_RADIUS = 2;

    public static void classify(Level level, StaticCache2D<GenerationChunkHolder> cache, ChunkAccess center) {
        classify(level, cache, center, hasTwoRingFeaturesBarrier());
    }

    /** {@code readNeighbors == false} leaves all eight neighbour slots {@code null}. */
    public static void classify(Level level, StaticCache2D<GenerationChunkHolder> cache, ChunkAccess center,
            boolean readNeighbors) {
        if (center.getPersistedStatus() != ChunkStatus.INITIALIZE_LIGHT
                || center.isUpgrading()
                || SableWaterClear.isInSablePlot(level, center.getPos().getWorldPosition())) return;
        ChunkAccess[] chunks = new ChunkAccess[9];
        chunks[4] = center;
        if (readNeighbors) {
            for (int i = 0; i < 9; i++) {
                if (i == 4) continue;
                int cx = center.getPos().x + i % 3 - 1;
                int cz = center.getPos().z + i / 3 - 1;
                var holder = cache.contains(cx, cz) ? cache.get(cx, cz) : null;
                if (holder == null) continue;
                var neighbor = holder.getChunkIfPresentUnchecked(ChunkStatus.INITIALIZE_LIGHT);
                if (neighbor != null && neighbor.getPersistedStatus().isOrAfter(ChunkStatus.INITIALIZE_LIGHT)
                        && !SableWaterClear.isInSablePlot(level, neighbor.getPos().getWorldPosition())) {
                    chunks[i] = neighbor;
                }
            }
        }

        WaterBodyClassifier scan = new WaterBodyClassifier((x, y, z) -> {
            if (center.isOutsideBuildHeight(y)) return 0;
            ChunkAccess chunk = chunks[4 + (x >> 4) + 3 * (z >> 4)];
            if (chunk == null) return -1;
            // Read-only ImposterProtoChunk.getSection may return its own blank section.
            // getSections delegates to the wrapped LevelChunk even when writes are disabled.
            return WaterSourcePurityStore.source(chunk.getSections()[chunk.getSectionIndex(y)]
                    .getFluidState(x & 15, y & 15, z & 15)) ? 1 : 0;
        }, ThirstConfig.MOUNTAINS_Y, ThirstConfig.CAVES_Y, center.getMinBuildHeight());

        var sections = center.getSections();
        for (int i = 0; i < sections.length; i++) {
            int bottom = center.getSectionYFromSectionIndex(i) << 4;
            if (!scan.filtered(bottom) && !scan.filtered(bottom + 15)) continue;
            var section = sections[i];
            if (section.hasOnlyAir() || !section.maybeHas(s -> WaterSourcePurityStore.source(s.getFluidState()))) continue;
            for (int y = bottom; y < bottom + 16; y++) {
                if (!scan.filtered(y)) continue;
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        if (WaterSourcePurityStore.source(section.getFluidState(x, y & 15, z))) scan.visit(x, y, z);
                    }
                }
            }
        }
        var data = scan.finish();
        if (!data.isEmpty()) center.setData(WaterSourceAttachments.SOURCES.get(), data);
    }

    /** Checks the effective generation pyramid, including changes from other mods. */
    public static boolean hasTwoRingFeaturesBarrier() {
        ChunkDependencies dependencies = ChunkPyramid.GENERATION_PYRAMID
                .getStepTo(ChunkStatus.INITIALIZE_LIGHT).directDependencies();
        return dependencies.size() > NEIGHBOUR_RADIUS
                && dependencies.get(NEIGHBOUR_RADIUS).isOrAfter(ChunkStatus.FEATURES);
    }

    private WaterSourceGeneration() {}
}
