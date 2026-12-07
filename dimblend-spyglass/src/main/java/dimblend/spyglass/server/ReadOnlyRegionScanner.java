package dimblend.spyglass.server;

import dimblend.spyglass.structure.StructureOutline;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.Set;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;

/**
 * Read-only scan of existing region files for saved structure starts.
 *
 * <p>The scan only ever opens files through {@link ReadOnlyRegionFile}, which uses
 * {@code StandardOpenOption.READ} and never goes through the vanilla {@code RegionFile} (it may write
 * or repair headers); it never asks the level for chunks and never creates directories.
 *
 * <p>The region header is snapshotted when the file is opened, but the sectors are read later. A
 * concurrent server write can therefore free/reuse a sector between the two, in which case the bytes
 * may belong to another chunk. Every chunk is checked against its own saved {@code xPos}/{@code zPos}
 * and a mismatch is dropped (and counted) instead of being reported as this structure.
 *
 * <p>Failures skip only the failing chunk and are counted per category for one throttled warning.
 */
final class ReadOnlyRegionScanner {
    private ReadOnlyRegionScanner() {
    }

    /**
     * What one region scan proved, split by what a missing start means.
     *
     * @param outlines       starts read from disk
     * @param unknownAbsent  candidates whose chunk holds no usable answer: no saved data at all, or
     *                       saved before {@code STRUCTURE_STARTS}. A prediction may fill these in.
     * @param generatedAbsent candidates in a current-version chunk that <b>has reached</b>
     *                       {@code STRUCTURE_STARTS} (or later) and holds no start for them: real,
     *                       generated negatives. Predicting one of these would invent a structure
     *                       the world decided not to build.
     * @param errors         shared per-category failure counts
     */
    record ScanOutcome(
            List<StructureOutline> outlines,
            List<StructureCandidate> unknownAbsent,
            List<StructureCandidate> generatedAbsent,
            RegionScanResult.Counts errors) {
        ScanOutcome {
            outlines = List.copyOf(outlines);
            unknownAbsent = List.copyOf(unknownAbsent);
            generatedAbsent = List.copyOf(generatedAbsent);
        }
    }

    /**
     * Convenience scan for tests and one-shot callers: both "no answer" categories are merged into
     * {@link RegionScanResult#absentCandidates()}.
     *
     * <p>Production scans use {@link #scanOutcome} instead, because a generated negative must never
     * be handed to the predictor.
     */
    static RegionScanResult scan(RegionReadContext context, List<StructureCandidate> candidates) {
        RegionReadErrors errors = new RegionReadErrors();
        ScanOutcome outcome = scanOutcome(context, candidates, errors, () -> false);
        List<StructureCandidate> absent = new ArrayList<>(outcome.unknownAbsent());
        absent.addAll(outcome.generatedAbsent());
        return new RegionScanResult(outcome.outlines(), absent, outcome.errors());
    }

    /**
     * Scan that accumulates read failures into a caller-owned counter and splits the candidates that
     * produced no outline into "no answer yet" and "generated negative".
     *
     * <p>A candidate is <b>unknown</b> when its chunk has no saved data at all, or was saved before
     * {@code STRUCTURE_STARTS}. It is a <b>generated negative</b> when the chunk was saved at
     * {@code STRUCTURE_STARTS} or later and holds no start for that structure: at that status the
     * start map is final, so the structure's placement decided this chunk is not one of its starts
     * (or its assembly failed, which stores nothing either —
     * {@code ChunkGenerator#tryGenerateStructure}).
     *
     * <p>A chunk that exists but could not be read or interpreted (corrupt payload, older data
     * version, identity mismatch) is neither: there the file disagrees with us, so the candidate stays
     * unshown and un-predicted.
     */
    static ScanOutcome scanOutcome(
            RegionReadContext context,
            List<StructureCandidate> candidates,
            RegionReadErrors errors,
            BooleanSupplier cancelled) {
        return scanOutcome(context, candidates, errors, cancelled, SpyglassScanProgress.PhaseProgress.NONE);
    }

    /**
     * Same scan, reporting the chunk progress of the second phase.
     *
     * <p>The denominator is the number of <b>distinct candidate chunks</b> of the request (a chunk
     * that groups several candidates counts once), and the numerator is the cumulative number of
     * chunks whose answer is <b>final</b>: a start was read, a real negative was proved, no saved
     * data exists, or the chunk/region could not be read. Skipped chunks of a failed region are
     * finalized as failures too, so the count always ends at the denominator instead of stalling
     * below it. Cancellation returns before the current chunk finishes, so it legitimately stops
     * short.
     */
    static ScanOutcome scanOutcome(
            RegionReadContext context,
            List<StructureCandidate> candidates,
            RegionReadErrors errors,
            BooleanSupplier cancelled,
            SpyglassScanProgress.PhaseProgress progress) {
        Map<Long, List<StructureCandidate>> byRegion = new LinkedHashMap<>();
        for (StructureCandidate candidate : candidates) {
            byRegion.computeIfAbsent(candidate.regionKey(), key -> new ArrayList<>()).add(candidate);
        }
        int totalChunks = distinctChunkCount(candidates);
        int finalized = 0;
        progress.phaseAdvanced(finalized, totalChunks);

        List<StructureOutline> outlines = new ArrayList<>();
        List<StructureCandidate> unknownAbsent = new ArrayList<>();
        List<StructureCandidate> generatedAbsent = new ArrayList<>();
        for (Map.Entry<Long, List<StructureCandidate>> regionEntry : byRegion.entrySet()) {
            if (cancelled.getAsBoolean()) {
                return new ScanOutcome(List.of(), List.of(), List.of(), errors.snapshot());
            }
            // Grouping only, no I/O: the region's chunk count is also the work this region owes the
            // progress line, including the chunks an early exit below never reaches.
            Map<Long, List<StructureCandidate>> byChunk = new LinkedHashMap<>();
            for (StructureCandidate candidate : regionEntry.getValue()) {
                byChunk.computeIfAbsent(candidate.chunkKey(), key -> new ArrayList<>()).add(candidate);
            }
            int regionX = ChunkPos.getX(regionEntry.getKey());
            int regionZ = ChunkPos.getZ(regionEntry.getKey());
            Path regionPath = context.regionDirectory().resolve("r." + regionX + "." + regionZ + ".mca");
            ReadOnlyRegionFile region;
            try {
                region = ReadOnlyRegionFile.open(regionPath);
            } catch (IOException | RuntimeException exception) {
                errors.regionFailure(exception);
                finalized += byChunk.size();
                progress.phaseAdvanced(finalized, totalChunks);
                continue;
            }
            if (region == null) {
                // No region file for this window at all: every candidate in it is ungenerated ground.
                unknownAbsent.addAll(regionEntry.getValue());
                finalized += byChunk.size();
                progress.phaseAdvanced(finalized, totalChunks);
                continue;
            }
            int processed = 0;
            try (ReadOnlyRegionFile open = region) {
                for (Map.Entry<Long, List<StructureCandidate>> chunkEntry : byChunk.entrySet()) {
                    if (cancelled.getAsBoolean()) {
                        return new ScanOutcome(List.of(), List.of(), List.of(), errors.snapshot());
                    }
                    readChunk(
                            open,
                            context,
                            ChunkPos.getX(chunkEntry.getKey()),
                            ChunkPos.getZ(chunkEntry.getKey()),
                            chunkEntry.getValue(),
                            outlines,
                            unknownAbsent,
                            generatedAbsent,
                            errors);
                    processed++;
                    finalized++;
                    progress.phaseAdvanced(finalized, totalChunks);
                }
            } catch (IOException | RuntimeException exception) {
                errors.regionFailure(exception);
            }
            // Chunks the region could not finish (a close or stream failure part way through) are
            // finalized as failures; a complete loop adds zero here, and reporting the same count
            // again would double one progress step.
            int remaining = byChunk.size() - processed;
            if (remaining > 0) {
                finalized += remaining;
                progress.phaseAdvanced(finalized, totalChunks);
            }
        }
        return new ScanOutcome(
                List.copyOf(outlines),
                List.copyOf(unknownAbsent),
                List.copyOf(generatedAbsent),
                errors.snapshot());
    }

    /** Distinct candidate chunks of the request: the denominator of the region-scan phase. */
    private static int distinctChunkCount(List<StructureCandidate> candidates) {
        Set<Long> chunks = new HashSet<>(Math.max(16, candidates.size()));
        for (StructureCandidate candidate : candidates) {
            chunks.add(candidate.chunkKey());
        }
        return chunks.size();
    }

    private static void readChunk(
            ReadOnlyRegionFile region,
            RegionReadContext context,
            int chunkX,
            int chunkZ,
            List<StructureCandidate> chunkCandidates,
            List<StructureOutline> outlines,
            List<StructureCandidate> unknownAbsent,
            List<StructureCandidate> generatedAbsent,
            RegionReadErrors errors) {
        Set<ResourceLocation> requestedIds = new HashSet<>();
        for (StructureCandidate candidate : chunkCandidates) {
            requestedIds.add(candidate.id());
        }

        InputStream stream;
        try {
            stream = region.openChunkData(chunkX, chunkZ);
        } catch (IOException | RuntimeException exception) {
            errors.chunkReadFailure(exception);
            return;
        }
        if (stream == null) {
            // No chunk data on disk at all: nothing has been generated here yet (or the chunk was
            // generated but never saved). Not an error, and exactly what a prediction is for.
            unknownAbsent.addAll(chunkCandidates);
            return;
        }
        try (InputStream open = stream) {
            StructureStartNbt.StartsRead read;
            try {
                read = StructureStartNbt.readOutlines(
                        new DataInputStream(open),
                        context.targetDataVersion(),
                        chunkX,
                        chunkZ);
            } catch (IOException | RuntimeException exception) {
                errors.parseFailure(exception);
                return;
            }
            switch (read.skipReason()) {
                case UNSUPPORTED_DATA_VERSION -> {
                    errors.unsupportedDataVersionSkip();
                    return;
                }
                case IDENTITY_MISMATCH -> {
                    errors.identityFailure(chunkX, chunkZ);
                    return;
                }
                case NONE -> {
                }
            }
            Set<ResourceLocation> found = new HashSet<>();
            for (StructureOutline outline : read.outlines()) {
                if (requestedIds.contains(outline.id())) {
                    outlines.add(outline);
                    found.add(outline.id());
                }
            }
            // The chunk is on disk but holds no start for these structures. What that means depends
            // on how far the chunk got: past STRUCTURE_STARTS the start map is final, so it is a real
            // negative; earlier (or unknown) it is only "not answered yet".
            List<StructureCandidate> target =
                    read.structureStartsReached() ? generatedAbsent : unknownAbsent;
            for (StructureCandidate candidate : chunkCandidates) {
                if (!found.contains(candidate.id())) {
                    target.add(candidate);
                }
            }
        } catch (IOException exception) {
            errors.chunkReadFailure(exception);
        }
    }
}
