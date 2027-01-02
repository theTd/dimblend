package dimblend.worldgen;

import java.util.HashMap;
import java.util.Map;
import java.util.function.IntPredicate;
import java.util.function.IntUnaryOperator;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;

/**
 * No-structure / no-building-feature zone on both sides of a partition wall.
 *
 * Railway-corridor Z clearance lives in {@link OakTrackCorridor}. Walls are the
 * X analogue: every region boundary whose two sides differ in
 * {@link BandLayout#laneName} (the same predicate as {@link RegionBoundaryWall})
 * gets the corridor's 16-chunk half-width (271 blocks) on non-Twilight sides and
 * a tighter 64-block clearance on the Twilight Forest side, where landmarks and
 * structures are smaller. Same-name continuous bands (surface 0/1, underground
 * 5/6, nether 11/12) have no wall and no zone.
 *
 * Structure starts are skipped when the origin chunk sits fully inside a zone,
 * then {@link #dropBlockedStarts} drops any remaining start whose AABB still
 * intersects one. Building-like biome features (see {@link BuildingLikeFeatures})
 * retreat from the same columns; trees and other decorations do not.
 */
public final class RegionBoundaryNoStructureZone {
    private RegionBoundaryNoStructureZone() {
    }

    /** Inclusive half-width in blocks for non-Twilight lanes; same 16-chunk band as the corridor. */
    public static int halfWidth() {
        return OakTrackCorridor.noStructureZoneHalfWidth();
    }

    /** Inclusive half-width in blocks on the Twilight Forest side of a partition wall. */
    public static int twilightHalfWidth() {
        return RegionBoundaryNoStructureGeometry.TWILIGHT_HALF_WIDTH;
    }

    /**
     * Inclusive partition-wall no-structure half-width for {@code region}:
     * {@link #twilightHalfWidth()} (64 blocks) inside Twilight Forest lanes, and
     * {@link #halfWidth()} (271 blocks) for all other lanes or when layout is absent.
     */
    public static int halfWidthForRegion(@Nullable BandLayout layout, int region) {
        if (layout != null && layout.isTwilightRegion(region)) {
            return twilightHalfWidth();
        }
        return halfWidth();
    }

    public static boolean originInside(RotatingChunkGenerator rotating, int blockX) {
        return RegionBoundaryNoStructureGeometry.originInside(
                blockX, rotating.bandSize(), wallAt(rotating), halfWidths(rotating));
    }

    public static boolean originFullyInside(RotatingChunkGenerator rotating, ChunkPos pos) {
        return RegionBoundaryNoStructureGeometry.originFullyInside(
                pos.getMinBlockX(),
                pos.getMaxBlockX(),
                rotating.bandSize(),
                wallAt(rotating),
                halfWidths(rotating));
    }

    public static boolean intersectsNoStructureZone(RotatingChunkGenerator rotating, StructureStart start) {
        if (start == null || !start.isValid()) {
            return false;
        }
        return RegionBoundaryNoStructureGeometry.aabbIntersects(
                start.getBoundingBox().minX(),
                start.getBoundingBox().maxX(),
                rotating.bandSize(),
                Math.max(halfWidth(), twilightHalfWidth()),
                wallAt(rotating),
                halfWidths(rotating));
    }

    /**
     * Drops starts whose AABB intersects a wall no-structure zone.
     * Safety net for origins that still generate: overlap-only chunks and
     * out-of-zone origins whose AABB crosses a walled boundary.
     */
    public static void dropBlockedStarts(RotatingChunkGenerator rotating, ChunkAccess chunk) {
        Map<Structure, StructureStart> starts = chunk.getAllStarts();
        if (starts.isEmpty()) {
            return;
        }
        Map<Structure, StructureStart> kept = new HashMap<>();
        boolean dropped = false;
        for (Map.Entry<Structure, StructureStart> entry : starts.entrySet()) {
            StructureStart start = entry.getValue();
            if (intersectsNoStructureZone(rotating, start)) {
                dropped = true;
                continue;
            }
            kept.put(entry.getKey(), start);
        }
        if (dropped) {
            chunk.setAllStarts(kept);
        }
    }

    /**
     * Small mod buildings ride the biome-decoration feature pipeline instead of
     * structure starts, so {@link #dropBlockedStarts} never sees them. Retreat
     * their origins from the whole wall no-structure zone, mirroring
     * {@link OakTrackCorridor#blocksBuildingOrigin}.
     */
    public static boolean blocksBuildingOrigin(WorldGenLevel level, BlockPos origin) {
        ChunkGenerator generator = level.getLevel().getChunkSource().getGenerator();
        if (!(generator instanceof RotatingChunkGenerator rotating)) {
            return false;
        }
        return originInside(rotating, origin.getX());
    }

    private static IntPredicate wallAt(RotatingChunkGenerator rotating) {
        BandLayout layout = rotating.layoutOrNull();
        if (layout == null) {
            return wallX -> false;
        }
        int bandSize = rotating.bandSize();
        return wallX -> RegionBoundaryWall.ownsBoundaryColumn(layout, bandSize, wallX);
    }

    private static IntUnaryOperator halfWidths(RotatingChunkGenerator rotating) {
        BandLayout layout = rotating.layoutOrNull();
        return region -> halfWidthForRegion(layout, region);
    }
}
