package dimblend.spyglass.server;

import dimblend.spyglass.structure.OutlineBox;
import dimblend.spyglass.structure.StructureKey;
import dimblend.spyglass.structure.StructureOutline;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import javax.annotation.Nullable;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;

/**
 * Collects structure starts from chunks that are already <b>loaded in memory</b>, on the server
 * tick thread and within a sliceable per-tick budget.
 *
 * <p><b>Why this exists.</b> The disk scan can only see chunks that were saved. A structure in a
 * chunk the player has loaded but that has not been written yet — or one whose saved start was
 * replaced by a re-generation — is invisible to the region files, so it used to be either missing
 * from the snapshot or answered with a {@code ?} prediction. {@link net.minecraft.server.level.ServerChunkCache#getChunkNow}
 * returns exactly the chunks whose {@code FULL} chunk is resident, and their
 * {@code getAllStarts()} map already holds every structure start the generator placed (an invalid
 * start is simply absent from the map, {@code ChunkGenerator#tryGenerateStructure}).
 *
 * <p><b>Authority.</b> A chunk that {@code getChunkNow} returned is evidence: its start map is the
 * live result of {@code STRUCTURE_STARTS}, so a requested structure <b>not</b> in that map is a real,
 * generated negative — it must not be predicted. Only chunks that were never probed stay
 * "unknown", and only those are allowed to reach {@link StructurePredictor}.
 *
 * <p><b>Cost.</b> The scan window is roughly 200×200 chunks ({@link StructureCandidates#SCAN_RADIUS_CHUNKS}),
 * so a full sweep is tens of thousands of lookups. The sweep is therefore spread over server ticks
 * through a {@link Budget} shared by every player on the server, and ordered <b>near-to-far</b>
 * (Chebyshev rings around the player) so the chunks that can produce a visible mark are decided
 * first. A sweep never blocks the tick thread and is resumable between ticks.
 *
 * <p>Server tick thread only: the collector is created, advanced and read on the tick thread.
 */
final class LoadedStructureStarts {
    /**
     * Chunk probes one server tick may spend for every player together. A probe is a
     * {@code getChunkNow} lookup (a few hash lookups), so this stays well inside a tick; the whole
     * 199×199 window drains in five ticks for a single scoping player.
     */
    static final int CHECKS_PER_TICK = 8192;

    private LoadedStructureStarts() {
    }

    /**
     * What one sweep proved, immutable and safe to hand to the scan executor.
     *
     * @param outlines       every start read from a loaded chunk, as a client-ready outline
     * @param visitedChunks  {@link ChunkPos#asLong} of every chunk the sweep probed and found loaded;
     *                       the authoritative "this chunk is generated" evidence
     */
    record Snapshot(List<StructureOutline> outlines, Set<Long> visitedChunks) {
        Snapshot {
            outlines = List.copyOf(outlines);
            visitedChunks = Set.copyOf(visitedChunks);
        }

        int loadedChunks() {
            return this.visitedChunks.size();
        }
    }

    /** Reads one chunk's loaded starts, or {@code null} when that chunk is not resident. */
    @FunctionalInterface
    interface ChunkReader {
        @Nullable
        List<StructureOutline> loadedStarts(int chunkX, int chunkZ);
    }

    /**
     * Production reader: {@code ServerChunkCache#getChunkNow} plus the structure registry, converted
     * to the same immutable outline DTO the disk scan produces.
     *
     * <p>Called on the server tick thread only; {@code getChunkNow} returns {@code null} from any
     * other thread by contract.
     */
    static ChunkReader serverReader(ServerLevel level) {
        Registry<Structure> registry = level.registryAccess().registryOrThrow(Registries.STRUCTURE);
        return (chunkX, chunkZ) -> {
            LevelChunk chunk = level.getChunkSource().getChunkNow(chunkX, chunkZ);
            return chunk == null ? null : readStarts(chunk, registry, chunkX, chunkZ);
        };
    }

    /** Converts one chunk's live starts to outlines; mirrors the saved-start DTO shape. */
    static List<StructureOutline> readStarts(
            LevelChunk chunk, Registry<Structure> registry, int chunkX, int chunkZ) {
        List<StructureOutline> outlines = new ArrayList<>();
        for (Map.Entry<Structure, StructureStart> entry : chunk.getAllStarts().entrySet()) {
            StructureStart start = entry.getValue();
            if (start == null || !start.isValid()) {
                // The generator stores nothing for a structure it could not assemble
                // (ChunkGenerator#tryGenerateStructure), so this is a real negative too; it simply
                // contributes no outline.
                continue;
            }
            ResourceLocation id = registry.getKey(entry.getKey());
            if (id == null) {
                continue;
            }
            List<OutlineBox> pieces = piecesOf(start);
            if (pieces.isEmpty()) {
                continue;
            }
            StructureKey key;
            try {
                key = new StructureKey(id, chunkX, chunkZ);
            } catch (IllegalArgumentException outsideWorld) {
                continue;
            }
            outlines.add(StructureOutline.of(key, pieces));
        }
        return List.copyOf(outlines);
    }

    /**
     * Piece boxes exactly as a saved start stores them, so an in-memory outline and a disk outline
     * of the same structure are indistinguishable to the limiter and the client.
     */
    private static List<OutlineBox> piecesOf(StructureStart start) {
        List<StructurePiece> pieces = start.getPieces();
        List<OutlineBox> boxes = new ArrayList<>(pieces.size());
        for (StructurePiece piece : pieces) {
            BoundingBox box = piece.getBoundingBox();
            try {
                boxes.add(new OutlineBox(
                        box.minX(), box.minY(), box.minZ(),
                        box.maxX(), box.maxY(), box.maxZ()));
            } catch (IllegalArgumentException outsideWorld) {
                // Same rule as the NBT read path: a box outside the representable world is dropped
                // instead of failing the structure.
            }
        }
        return boxes;
    }

    /**
     * The server-wide per-tick probe budget. {@link #reset()} once per server tick, then every
     * player's collector spends from it; a collector that runs out resumes next tick.
     */
    static final class Budget {
        private final int perTick;
        private int remaining;

        Budget(int perTick) {
            if (perTick < 0) {
                throw new IllegalArgumentException("Negative probe budget: " + perTick);
            }
            this.perTick = perTick;
            // A fresh budget starts with its full tick allowance; reset() refills it every tick.
            this.remaining = perTick;
        }

        static Budget shared() {
            return new Budget(CHECKS_PER_TICK);
        }

        void reset() {
            this.remaining = this.perTick;
        }

        int remaining() {
            return this.remaining;
        }

        boolean trySpend() {
            if (this.remaining <= 0) {
                return false;
            }
            this.remaining--;
            return true;
        }
    }

    /**
     * One resumable sweep of a clipped chunk window, near-to-far.
     *
     * <p>The cursor walks Chebyshev rings around the centre so the closest chunks are probed first;
     * cells outside the window are skipped without spending budget. Every probed chunk that turns
     * out to be loaded is recorded in {@link #snapshot()}'s visited set.
     */
    static final class Collector {
        private final int centerChunkX;
        private final int centerChunkZ;
        private final StructureCandidates.ChunkWindow window;
        private final ChunkReader reader;
        private final BooleanSupplier cancelled;
        private final int maxRadius;
        /** Cells of the clipped window, computed once so a sweep percentage costs no extra scan. */
        private final long area;
        private final List<StructureOutline> outlines = new ArrayList<>();
        private final Set<Long> visited = new HashSet<>();
        private boolean started;
        private int radius;
        private int phase;
        private int index;
        private int cursorX;
        private int cursorZ;
        private boolean finished;
        private boolean aborted;
        private int probes;

        Collector(
                int centerChunkX,
                int centerChunkZ,
                StructureCandidates.ChunkWindow window,
                ChunkReader reader,
                BooleanSupplier cancelled) {
            this.centerChunkX = centerChunkX;
            this.centerChunkZ = centerChunkZ;
            this.window = window;
            this.reader = reader;
            this.cancelled = cancelled;
            this.maxRadius = Math.max(
                    Math.max(Math.abs(centerChunkX - window.minX()), Math.abs(window.maxX() - centerChunkX)),
                    Math.max(Math.abs(centerChunkZ - window.minZ()), Math.abs(window.maxZ() - centerChunkZ)));
            this.area = ((long) window.maxX() - window.minX() + 1L)
                    * ((long) window.maxZ() - window.minZ() + 1L);
        }

        /**
         * Spends budget until it runs out or the window is done.
         *
         * @return true when the sweep is over (completed or cancelled); false when it should be
         *         resumed on a later tick
         */
        boolean advance(Budget budget) {
            while (!this.finished) {
                if (this.cancelled.getAsBoolean()) {
                    this.finished = true;
                    this.aborted = true;
                    return true;
                }
                if (!budget.trySpend()) {
                    return false;
                }
                if (!advanceCursor()) {
                    this.finished = true;
                    return true;
                }
                probe();
            }
            return true;
        }

        boolean isFinished() {
            return this.finished;
        }

        /** True when the sweep stopped because its owner was cancelled, not because it finished. */
        boolean isAborted() {
            return this.aborted;
        }

        /** Sweeps without a budget; only for tests and one-shot callers. */
        void drain() {
            advance(new Budget(Integer.MAX_VALUE));
        }

        int probes() {
            return this.probes;
        }

        /**
         * Number of cells in the clipped window, i.e. the denominator of {@link #probes()} once the
         * sweep finishes. Computed from the window at construction, so reporting a percentage never
         * walks the window again.
         */
        long area() {
            return this.area;
        }

        Snapshot snapshot() {
            return new Snapshot(this.outlines, this.visited);
        }

        /** Moves the cursor to the next cell inside the window; false when the window is exhausted. */
        private boolean advanceCursor() {
            if (!this.started) {
                this.started = true;
                this.radius = 0;
                this.phase = 0;
                this.index = 0;
            } else {
                this.index++;
            }
            while (true) {
                int sideLength = sideLength(this.radius, this.phase);
                if (this.index < sideLength) {
                    switch (this.phase) {
                        case 0 -> {
                            this.cursorZ = this.centerChunkZ - this.radius;
                            this.cursorX = this.centerChunkX - this.radius + this.index;
                        }
                        case 1 -> {
                            this.cursorZ = this.centerChunkZ + this.radius;
                            this.cursorX = this.centerChunkX - this.radius + this.index;
                        }
                        case 2 -> {
                            this.cursorX = this.centerChunkX - this.radius;
                            this.cursorZ = this.centerChunkZ - this.radius + 1 + this.index;
                        }
                        default -> {
                            this.cursorX = this.centerChunkX + this.radius;
                            this.cursorZ = this.centerChunkZ - this.radius + 1 + this.index;
                        }
                    }
                    if (this.window.contains(this.cursorX, this.cursorZ)) {
                        return true;
                    }
                    this.index++;
                    continue;
                }
                this.index = 0;
                this.phase++;
                // Radius 0 is a single cell, so it has only one side: the "top" row of length 1 is
                // the centre itself, and the bottom/left/right rows would probe it again.
                if (this.phase > 3 || this.radius == 0) {
                    this.phase = 0;
                    this.radius++;
                    if (this.radius > this.maxRadius) {
                        return false;
                    }
                }
            }
        }

        /** Cells on one side of a Chebyshev ring; the left/right sides exclude the two corners. */
        private static int sideLength(int radius, int phase) {
            if (phase == 0 || phase == 1) {
                return radius * 2 + 1;
            }
            return radius * 2 - 1;
        }

        private void probe() {
            this.probes++;
            List<StructureOutline> loaded = this.reader.loadedStarts(this.cursorX, this.cursorZ);
            if (loaded == null) {
                // Not resident: nothing is proven here, so the disk scan keeps its say.
                return;
            }
            this.visited.add(ChunkPos.asLong(this.cursorX, this.cursorZ));
            this.outlines.addAll(loaded);
        }
    }
}
