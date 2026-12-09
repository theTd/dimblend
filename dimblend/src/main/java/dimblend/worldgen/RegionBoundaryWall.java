package dimblend.worldgen;

import dev.ryanhcode.sable.companion.SableCompanion;
import dimblend.DimBlendRegistries;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.neoforge.event.level.ChunkEvent;

/**
 * Region partition wall + warp gate at band boundaries.
 *
 * <p><b>D1 status: new chunks carry the wall again.</b> With
 * {@link BandSeam#isFramelessSeam()} false (the default), every different-lane boundary column
 * gets a full-height seam wall, with warp-gate blocks replacing the
 * carved vault, the track and the roadbed. {@link OakTrackCorridor} skips its boundary-column
 * carving while the wall is on, so the column the wall writes is the column the corridor leaves
 * alone. The gate is a wall for unauthorized entities
 * ({@link dimblend.block.WarpGateBlock#getCollisionShape}) and air for Sable's world mesh /
 * Create carriages; {@link WarpGatePassageGuard} is only the clip/teleport safety net.</p>
 *
 * <p><b>Why.</b> The frameless version let the far side be faked with a moving cut surface, which
 * is what produced the reported white face, the full red wash and the V-shaped crack (see the D1
 * section of {@code docs/04-bandrift.md}): a cut surface tinted by a per-fragment "just behind the
 * plane" glow cannot tell the wall from the band when there is no wall. One stationary column gives
 * the client a fixed classifier — {@code VolumetricRiftMath}'s cloak plane sits 0.04 blocks in front
 * of its camera-facing face — and the doorway is filled by the vanilla end-gateway starfield
 * ({@code WarpGateBlockEntity extends TheEndGatewayBlockEntity}, drawn through
 * {@code WarpGateMembraneRenderer}). Setting {@link BandSeam#setFramelessSeam} to {@code true}
 * restores the W2 behaviour for tests and A/B.</p>
 *
 * <p>Boundaries whose adjacent regions share a lane name (see
 * {@link BandLayout#sameLaneAcrossBoundary}) get nothing in either mode — those stay open
 * corridors and skip {@link RegionBoundaryNoStructureZone}. Walled boundaries get that zone
 * on both sides so structures cannot grow into the wall.</p>
 *
 * <p>The wall cube has the full-cube properties of the legacy BoP null block. Old wall cells
 * are converted as their chunks load. Both states are protected by
 * {@link RegionBoundaryWallProtector}; warp-gate cells have their own protection.
 * BoP End Corruption uses the legacy block for tree trunks, so conversion and server-side
 * protection are scoped to different-lane boundary columns.</p>
 */
public final class RegionBoundaryWall {
    public static final ResourceLocation WALL_ID =
            ResourceLocation.fromNamespaceAndPath("biomesoplenty", "null_block");

    private RegionBoundaryWall() {
    }

    public static void place(WorldGenLevel level, ChunkAccess chunk) {
        if (BandSeam.isFramelessSeam()
                || !DimBlendRegistries.ROTATING_LEVEL.equals(level.getLevel().dimension())) {
            // W2 switch (off by default): no wall, no warp gate. Old saves keep their residual
            // blocks; nothing new is written, and OakTrackCorridor carves the corridor straight
            // through the seam.
            return;
        }
        ChunkGenerator generator = level.getLevel().getChunkSource().getGenerator();
        if (!(generator instanceof RotatingChunkGenerator rotating)) {
            return;
        }
        BlockState wall = DimBlendRegistries.SEAM_WALL.get().defaultBlockState();
        // Feature overhang (leaves, snow, fluids, trees) spills from any neighbor into a
        // boundary column after this chunk already wrote it. Mirror
        // OakTrackCorridor.placeLoadedVaultNeighbors: rewrite every loaded 3x3 chunk whose
        // west edge is a wall-owned boundary, so whichever side decorates last leaves the
        // column in its final wall/gate state. The previous east-only rewrite missed
        // north/south (and diagonal) spills along the same wall X.
        ChunkPos origin = chunk.getPos();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                ChunkAccess target;
                if (dx == 0 && dz == 0) {
                    target = chunk;
                } else if (level.hasChunk(origin.x + dx, origin.z + dz)) {
                    target = level.getChunk(origin.x + dx, origin.z + dz);
                } else {
                    continue;
                }
                int wallX = target.getPos().getMinBlockX();
                if (ownsBoundaryColumn(rotating, wallX)) {
                    writeColumn(target, rotating, wallX, wall);
                }
            }
        }
    }

    /** The server's FULL step posts this event before the chunk is available for sending. */
    public static void onChunkLoad(ChunkEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel level)
                || !(event.getChunk() instanceof LevelChunk chunk)
                || !DimBlendRegistries.ROTATING_LEVEL.equals(level.dimension())
                || !(level.getChunkSource().getGenerator() instanceof RotatingChunkGenerator rotating)) {
            return;
        }
        ChunkPos pos = chunk.getPos();
        if (pos.getMinBlockX() % rotating.bandSize() != 0
                || SableCompanion.INSTANCE.isInPlotGrid(level, pos.x, pos.z)) {
            return;
        }
        BuiltInRegistries.BLOCK.getOptional(WALL_ID).ifPresent(legacyWall ->
                migrateLegacyColumn(level.dimension(), rotating.layout(), rotating.bandSize(), chunk,
                        legacyWall, DimBlendRegistries.SEAM_WALL.get().defaultBlockState()));
    }

    static void migrateLegacyColumn(ResourceKey<Level> dimension, BandLayout layout, int bandSize,
            ChunkAccess chunk, Block legacyWall, BlockState wall) {
        ChunkPos pos = chunk.getPos();
        int x = pos.getMinBlockX();
        if (!DimBlendRegistries.ROTATING_LEVEL.equals(dimension) || !ownsBoundaryColumn(layout, bandSize, x)) {
            return;
        }
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int index = 0; index < chunk.getSectionsCount(); index++) {
            var section = chunk.getSection(index);
            if (!section.maybeHas(state -> state.is(legacyWall))) {
                continue;
            }
            int minY = SectionPos.sectionToBlockCoord(chunk.getSectionYFromSectionIndex(index));
            for (int y = 0; y < SectionPos.SECTION_SIZE; y++) {
                for (int z = 0; z < SectionPos.SECTION_SIZE; z++) {
                    if (section.getBlockState(0, y, z).is(legacyWall)) {
                        chunk.setBlockState(cursor.set(x, minY + y, pos.getMinBlockZ() + z), wall, false);
                    }
                }
            }
        }
    }

    /**
     * True when this block column is a boundary owned by the wall/gate, i.e. a region
     * boundary whose two sides differ in {@link BandLayout#laneName}. Shared by worldgen
     * and {@link WarpGatePassageGuard} so both always agree on where gates exist.
     */
    public static boolean ownsBoundaryColumn(RotatingChunkGenerator rotating, int blockX) {
        return BandSeam.ownsSeamColumn(rotating, blockX);
    }

    public static boolean ownsBoundaryColumn(BandLayout layout, int bandSize, int blockX) {
        return BandSeam.ownsSeamColumn(layout, bandSize, blockX);
    }

    /**
     * Runtime gate check kept for callers that predate {@link BandSeam}: returns the block X
     * of the first seam-column slab the given box overlaps, or -1.
     */
    public static int overlappedBoundaryColumn(
            RotatingChunkGenerator rotating,
            double minX, double maxX,
            double minY, double maxY,
            double minZ, double maxZ) {
        return BandSeam.overlappedSeamColumn(rotating, minX, maxX, minY, maxY, minZ, maxZ);
    }

    private static void writeColumn(ChunkAccess chunk, RotatingChunkGenerator rotating, int wallX, BlockState wall) {
        int maxDy = OakTrackCorridor.vaultMaxDy(rotating, wallX);
        BlockState gate = DimBlendRegistries.WARP_GATE.get().defaultBlockState();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        int minZ = chunk.getPos().getMinBlockZ();
        int maxZ = chunk.getPos().getMaxBlockZ();
        int minY = chunk.getMinBuildHeight();
        int maxY = chunk.getMaxBuildHeight();
        for (int z = minZ; z <= maxZ; z++) {
            int dz = z - OakTrackCorridor.CORRIDOR_Z;
            for (int y = minY; y < maxY; y++) {
                boolean gateCell = isGateCell(dz, y - OakTrackCorridor.TRACK_Y, maxDy);
                cursor.set(wallX, y, z);
                chunk.setBlockState(cursor, gateCell ? gate : wall, false);
                if (gateCell) {
                    // ProtoChunk.setBlockState never creates block entities — the vanilla
                    // gateway feature gets its BE from a follow-up getBlockEntity call,
                    // which we skip. Without this the gate cell has no BE, the server
                    // never syncs one, and the cell renders as a see-through hole.
                    chunk.setBlockEntity(DimBlendRegistries.WARP_GATE.get().newBlockEntity(cursor.immutable(), gate));
                }
            }
        }
    }

    /**
     * Gate cells: the carved vault octagon (including the roadbed row at dy = -1, which
     * {@link OakTrackCorridor#inVault} already covers at half-width 3) up to the per-band
     * carve ceiling. When the corridor does not carve here (maxDy < 0) there is no gate —
     * the plain wall runs the full column.
     */
    private static boolean isGateCell(int dz, int dy, int maxDy) {
        return maxDy >= 0
                && dy >= OakTrackCorridor.VAULT_FLOOR_DY
                && dy <= maxDy
                && OakTrackCorridor.inVault(dz, dy);
    }
}
