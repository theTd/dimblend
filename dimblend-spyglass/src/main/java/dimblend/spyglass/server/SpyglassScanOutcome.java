package dimblend.spyglass.server;

import dimblend.spyglass.structure.StructureKey;
import dimblend.spyglass.structure.StructureOutline;
import java.util.List;
import java.util.Set;

/**
 * Everything one scan produced, computed on the scan executor and handed to the tick thread.
 *
 * <p>The outlines are already region-filtered but <b>not</b> limited: the snapshot caps are applied
 * at send time to the whole accumulated chain (see {@link SpyglassBatchLifecycle#mergeBatch}), so a
 * continuation batch cannot replace a fuller earlier batch with a thinner later one.
 *
 * @param outlines        real and predicted structures this batch decided, pre-limiter
 * @param generatedAbsent {@link StructureKey}s this batch proved were never generated here (loaded
 *                        chunk or saved chunk past {@code STRUCTURE_STARTS}); a stale prediction
 *                        with the same key is dropped from the chain
 * @param readErrors      shared read-failure counts of the region scan
 * @param rawOutlines     number of outlines found before the region filter
 * @param prediction      how much seed-based prediction this scan did
 * @param counts          the DEBUG pipeline counters for this batch
 */
record SpyglassScanOutcome(
        List<StructureOutline> outlines,
        Set<StructureKey> generatedAbsent,
        RegionScanResult.Counts readErrors,
        int rawOutlines,
        StructurePredictor.Prediction prediction,
        Counts counts) {
    SpyglassScanOutcome {
        outlines = List.copyOf(outlines);
        generatedAbsent = Set.copyOf(generatedAbsent);
    }

    /**
     * @param targets       whitelisted structures this request could look for
     * @param loadedVisited chunks the in-memory sweep proved loaded
     * @param loadedStarts  marks read from those chunks
     * @param diskStarts    marks read from region files
     * @param absent        candidates with no answer yet (the predictor's input)
     * @param predicted     outlines the seed replay produced
     * @param afterRegion   outlines left after the rotating-region filter
     */
    record Counts(
            int targets,
            int loadedVisited,
            int loadedStarts,
            int diskStarts,
            int absent,
            int predicted,
            int afterRegion) {
    }
}
