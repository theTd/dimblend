package dimblend.worldgen;

import java.util.function.IntPredicate;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ProtoChunk;

/**
 * Applies the nether band's roof seal and hanging icicle (see {@link NetherCeilingPlan} for the
 * geometry) to generated chunks.
 *
 * <p>Timing is the whole reason this class is not called from {@code applyBiomeDecoration}: it runs
 * once per chunk at {@code ChunkStatusTasks#initializeLight}, after the radius-2 {@code FEATURES}
 * barrier that {@code CorridorLavaChunkPyramidMixin} installs, i.e. after every neighbour chunk's
 * features returned. A neighbour decorated later can therefore no longer punch a
 * {@code BasaltPillarFeature} through a finished seal, so no neighbour re-seal pass is needed.</p>
 *
 * <p>Every read and write is chunk-local: {@link ChunkAccess#getBlockState}/{@link
 * ChunkAccess#setBlockState(BlockPos, BlockState, boolean)} only, never {@code level.getBlockState}
 * on a column the chunk does not own. Water is written with the {@code SurfaceSystem} convention —
 * {@code setBlockState(..., false)} plus {@link ChunkAccess#markPosForPostprocessing} — so {@link
 * PostProcessFluidFilter#pruneEnclosedInteriorWaterMarks} can drop the stagnant interior ticks at
 * {@code SPAWN} while the chunk-border columns still settle.</p>
 *
 * <p>{@link #FRAGILE_ICE_ID} is resolved through {@code BuiltInRegistries} on purpose: dimblend
 * core has no compile-time dependency on {@code dimblend-blocks}, and standalone unit tests load
 * this module without it. When the id is missing the overlay degrades to {@link Blocks#PACKED_ICE},
 * which keeps the roof solid instead of leaving holes.</p>
 */
public final class NetherCeiling {
    /** Overlay block id; {@code dimblend_blocks:fragile_ice} in production. */
    public static final ResourceLocation FRAGILE_ICE_ID =
            ResourceLocation.fromNamespaceAndPath("dimblend_blocks", "fragile_ice");
    /** Lane name of the vanilla nether delegate, as returned by {@link BandLayout#laneName}. */
    private static final String NETHER_LANE = "nether";

    private NetherCeiling() {
    }

    /**
     * Seal one freshly generated chunk. Only the nether lane is touched: the other lanes have no
     * nether roof at {@code y = 127} and no {@code ultrawarm:false} water table to build on.
     *
     * <p>A wall-owned boundary column is skipped: {@link RegionBoundaryWall} owns the whole column
     * (including {@code y = 128}/{@code 127}) and writes it during this chunk's {@code FEATURES}
     * step, before this pass runs.
     *
     * @return true when the chunk was a nether chunk and the roof pass ran
     */
    public static boolean place(ChunkAccess chunk, long seed, RotatingChunkGenerator rotating) {
        if (!(chunk instanceof ProtoChunk)) {
            // Generation-only: a live LevelChunk has no postprocess pass left, so the water marks
            // would only log a warning and the seal could fight block updates.
            return false;
        }
        ChunkPos pos = chunk.getPos();
        String laneName = BandLayout.laneName(rotating.delegateForBlockX(pos.getMinBlockX()));
        if (!isNether(laneName)) {
            return false;
        }
        placeInChunk(chunk, seed, laneName, ownsWallColumn(rotating, pos), true);
        return true;
    }

    /**
     * Mirage entry point: the same roof and icicle at real chunk coordinates, but no postprocess
     * marks (a mirage {@code ProtoChunk} is encoded straight into a payload and never loaded, so a
     * mark would only cost palette space) and no boundary-wall columns (mirage never calls
     * {@link RegionBoundaryWall}).
     */
    public static void placeForMirage(ChunkAccess chunk, String laneName, long seed) {
        placeInChunk(chunk, seed, laneName, false, false);
    }

    /** Shared nether gate. */
    static boolean isNether(@Nullable String laneName) {
        return NETHER_LANE.equals(laneName);
    }

    /**
     * One entry for both entry points. {@code hasWestWall} means {@link RegionBoundaryWall} owns the
     * chunk's {@code lx = 0} column: the icicle is drawn one column in and that column is never
     * written here.
     */
    static void placeInChunk(ChunkAccess chunk, long seed, String laneName,
            boolean hasWestWall, boolean markWater) {
        if (!isNether(laneName)) {
            return;
        }
        int wallX = chunk.getPos().getMinBlockX();
        IntPredicate skipColumn = hasWestWall ? x -> x == wallX : x -> false;
        BlockState ice = iceState();
        sealRoof(chunk, skipColumn, markWater, ice);
        carveIcicle(chunk, seed, skipColumn, hasWestWall, ice);
    }

    static void sealRoof(ChunkAccess chunk, IntPredicate skipColumn, boolean markWater) {
        sealRoof(chunk, skipColumn, markWater, iceState());
    }

    /**
     * R1. Idempotent by construction: every write is guarded by "not already that block", so a
     * second call on an already sealed chunk costs reads only.
     */
    private static void sealRoof(ChunkAccess chunk, IntPredicate skipColumn, boolean markWater, BlockState ice) {
        BlockState water = Blocks.WATER.defaultBlockState();
        BlockState bedrock = Blocks.BEDROCK.defaultBlockState();
        ChunkPos pos = chunk.getPos();
        int minX = pos.getMinBlockX();
        int minZ = pos.getMinBlockZ();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int lx = 0; lx < 16; lx++) {
            int x = minX + lx;
            if (skipColumn.test(x)) {
                continue;
            }
            for (int lz = 0; lz < 16; lz++) {
                int z = minZ + lz;
                cursor.set(x, NetherCeilingPlan.WATER_Y, z);
                if (!isSourceWater(chunk.getBlockState(cursor))) {
                    // Flowing water (LEVEL 1..7) is the same block, so matching the block alone
                    // would leave a half-spread layer on the roof. Any non-source water is
                    // rewritten as a still source.
                    replace(chunk, cursor, water);
                    if (markWater && chunk instanceof ProtoChunk) {
                        // Same convention as SurfaceSystem: only the freshly written fluid needs a
                        // postprocess tick; PostProcessFluidFilter prunes the enclosed interior ones.
                        // A LevelChunk has no postprocess pass left and would only log a warning, so
                        // the water there stays static.
                        chunk.markPosForPostprocessing(cursor);
                    }
                }
                cursor.set(x, NetherCeilingPlan.BEDROCK_Y, z);
                if (!chunk.getBlockState(cursor).is(Blocks.BEDROCK)) {
                    replace(chunk, cursor, bedrock);
                }
                for (int y = NetherCeilingPlan.SHELL_BOTTOM_Y; y <= NetherCeilingPlan.SHELL_TOP_Y; y++) {
                    cursor.set(x, y, z);
                    if (chunk.getBlockState(cursor).is(Blocks.BEDROCK)) {
                        replace(chunk, cursor, ice);
                    }
                }
            }
        }
    }

    /**
     * R2. The centre column and the four orthogonal side columns, all strictly inside this chunk.
     * The only hard bound is {@code y <= SHELL_TOP_Y}: the protected ceiling bedrock row is
     * {@code y = 127} and the bedrock floor is far below the scan floor, so nothing inside
     * {@code 94..126} is bedrock worth protecting.
     */
    private static void carveIcicle(ChunkAccess chunk, long seed, IntPredicate skipColumn,
            boolean hasWestWall, BlockState ice) {
        ChunkPos pos = chunk.getPos();
        int minX = pos.getMinBlockX();
        int minZ = pos.getMinBlockZ();
        NetherCeilingPlan.Center center =
                NetherCeilingPlan.center(seed, pos.x, pos.z, hasWestWall);
        int centerX = minX + center.lx();
        int centerZ = minZ + center.lz();
        if (skipColumn.test(centerX)) {
            return;
        }
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        NetherCeilingPlan.Icicle icicle = NetherCeilingPlan.icicle(center,
                y -> isIcicleReplaceable(chunk.getBlockState(cursor.set(centerX, y, centerZ))));
        Block iceBlock = ice.getBlock();
        // Centre column: unconditional ice from 126 down to the tip, so the seven head rows turn
        // netherrack into ice too (the shell pass only converted bedrock there, other columns keep
        // their netherrack).
        for (int y = icicle.yTip(); y <= NetherCeilingPlan.SHELL_TOP_Y; y++) {
            cursor.set(centerX, y, centerZ);
            if (chunk.getBlockState(cursor).is(iceBlock)) {
                continue;
            }
            replace(chunk, cursor, ice);
        }
        for (NetherCeilingPlan.Center side : icicle.sideColumns()) {
            if (!insideChunk(side.lx()) || !insideChunk(side.lz())) {
                // Defensive: CENTER_MIN/MAX_LOCAL already guarantee this, and a cross-chunk write
                // here would be a neighbour write from the wrong pass.
                continue;
            }
            int x = minX + side.lx();
            int z = minZ + side.lz();
            if (skipColumn.test(x)) {
                continue;
            }
            for (int y = icicle.ySideStart(); y <= NetherCeilingPlan.SHELL_TOP_Y; y++) {
                cursor.set(x, y, z);
                if (chunk.getBlockState(cursor).is(iceBlock)) {
                    continue;
                }
                replace(chunk, cursor, ice);
            }
        }
    }

    /** The scan predicate: solid, non-fluid, motion-blocking terrain. */
    static boolean isIcicleReplaceable(@Nullable BlockState state) {
        return state != null
                && !state.isAir()
                && state.getFluidState().isEmpty()
                && state.blocksMotion();
    }

    /**
     * Overlay state. Resolved by id every call (one registry lookup per chunk) instead of being
     * cached, so a unit test that registers the block after this class loaded still sees it.
     */
    static BlockState iceState() {
        Block ice = BuiltInRegistries.BLOCK.getOptional(FRAGILE_ICE_ID).orElse(Blocks.PACKED_ICE);
        return ice.defaultBlockState();
    }

    /**
     * Source water only: {@link Blocks#WATER} also matches the flowing levels {@code 1..7}, whose
     * {@code FluidState#isSource()} is false.
     */
    private static boolean isSourceWater(BlockState state) {
        return state.is(Blocks.WATER) && state.getFluidState().isSource();
    }

    /**
     * Chunk write with the block-entity bookkeeping {@code WorldGenRegion#setBlock} performs
     * ({@code WorldGenRegion.java:302-304}): a bare {@code ChunkAccess#setBlockState} leaves the old
     * block entity object, or its pending NBT, behind in the chunk maps.
     */
    private static void replace(ChunkAccess chunk, BlockPos pos, BlockState state) {
        if (chunk.getBlockState(pos).hasBlockEntity()
                || chunk.getBlockEntityNbt(pos) != null
                || (chunk instanceof ProtoChunk proto && proto.getBlockEntity(pos) != null)) {
            chunk.removeBlockEntity(pos);
        }
        chunk.setBlockState(pos, state, false);
    }

    /**
     * True when the chunk's west column is a wall-owned region boundary. A chunk is 16 wide and
     * {@code bandSize} is a multiple of 16, so only the west edge can be a boundary column.
     */
    static boolean ownsWallColumn(@Nullable RotatingChunkGenerator rotating, ChunkPos pos) {
        if (rotating == null || BandSeam.isFramelessSeam()) {
            return false;
        }
        BandLayout layout = rotating.layoutOrNull();
        if (layout == null) {
            return false;
        }
        return BandSeam.ownsSeamColumn(layout, rotating.bandSize(), pos.getMinBlockX());
    }

    private static boolean insideChunk(int local) {
        return local >= 0 && local < 16;
    }
}
