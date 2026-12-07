package dimblend.client.mirage;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertNull;

import dimblend.mirage.MirageCapGeometry;
import dimblend.mirage.MirageChunkKey;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Request planning: the two bugs the CASTAWAYL capture measured were a seam 2030 blocks outside
 * the request window being rebuilt every tick, and a complete rectangle being re-requested every
 * five seconds. A third one showed up in the streaming pass: the stale retry kept firing while
 * the server was still generating mini-batches, and each retry made the server restart its queue.
 * All three are decided by pure functions, so they are pinned here.
 */
class ClientMirageRequestTest {
    private static final int BAND = 2048;

    @Test
    void farSeamOutsideTheRequestRadiusIsNotACandidate() {
        // floorDiv(cameraX - radius, bandSize) = 1 at cameraX 4078, but slabX 2048 is 2030 blocks
        // away: requesting it costs a packet per tick and is evicted again immediately.
        assertArrayEquals(new int[]{4096}, MirageRequestPlanner.candidateSlabs(4078.0, BAND, 112));
        assertArrayEquals(new int[]{-4096}, MirageRequestPlanner.candidateSlabs(-4078.0, BAND, 112));
    }

    @Test
    void candidateWindowIsSymmetricAndInclusiveAtTheEdge() {
        // Radius 2100 from 2000 reaches 4096 (2096 away) and 0 (2000 away), not -2048 (4048 away).
        assertArrayEquals(new int[]{0, 2048, 4096},
                MirageRequestPlanner.candidateSlabs(2000.0, BAND, 2100));
        // Exactly on the radius: still a candidate (2048 ± 2048 touches both neighbours).
        assertArrayEquals(new int[]{0, 2048, 4096},
                MirageRequestPlanner.candidateSlabs(2048.0, BAND, 2048));
        // Camera exactly on a seam finds it without needing either neighbour.
        assertArrayEquals(new int[]{4096}, MirageRequestPlanner.candidateSlabs(4096.0, BAND, 112));
    }

    @Test
    void degenerateBandSizeYieldsNoCandidates() {
        assertEquals(0, MirageRequestPlanner.candidateSlabs(1000.0, 0, 112).length);
        assertEquals(0, MirageRequestPlanner.candidateSlabs(1000.0, -2048, 112).length);
    }

    @Test
    void rectangleMatchesTheServerLayout() {
        // side +1 (west band into east columns): seam chunk .. seam + depth - 1.
        assertEquals(256, MirageRequestPlanner.fromChunkX(4096, MirageChunkKey.WEST_BAND_INTO_EAST, 8));
        assertEquals(263, MirageRequestPlanner.toChunkX(4096, MirageChunkKey.WEST_BAND_INTO_EAST, 8));
        // side -1: seam - depth .. seam - 1.
        assertEquals(248, MirageRequestPlanner.fromChunkX(4096, MirageChunkKey.EAST_BAND_INTO_WEST, 8));
        assertEquals(255, MirageRequestPlanner.toChunkX(4096, MirageChunkKey.EAST_BAND_INTO_WEST, 8));
        assertEquals(128.0F, MirageRequestPlanner.depthBlocks(8), 1.0E-6F,
                "depth 8 is 128 blocks of tableau; the server cap is MAX_DEPTH_X = 12");
    }

    @Test
    void aWholeRectangleSuppressesTheResendButAMissingChunkDoesNot() {
        Set<Long> present = new HashSet<>();
        for (int chunkX = 256; chunkX <= 263; chunkX++) {
            for (int chunkZ = 1; chunkZ <= 9; chunkZ++) {
                present.add(key(chunkX, chunkZ));
            }
        }
        MirageRequestPlanner.Presence presence = (chunkX, chunkZ) -> present.contains(key(chunkX, chunkZ));
        assertTrue(MirageRequestPlanner.sideComplete(
                        4096, MirageChunkKey.WEST_BAND_INTO_EAST, 5, 8, 4, presence),
                "8 x 9 chunks all present");
        assertTrue(MirageRequestPlanner.suppressesResend(true, false, false, true),
                "a complete rectangle must swallow the stale resend");

        assertFalse(MirageRequestPlanner.suppressesResend(true, false, false, false),
                "a genuinely missing chunk keeps the retry alive");
        assertFalse(MirageRequestPlanner.suppressesResend(true, true, false, true),
                "a moved centre changes the rectangle, so it is re-requested");
        assertFalse(MirageRequestPlanner.suppressesResend(true, false, true, true),
                "a changed shape changes the rectangle, so it is re-requested");
        assertFalse(MirageRequestPlanner.suppressesResend(false, false, false, false),
                "the first request always goes out");

        present.remove(key(260, 5));
        assertFalse(MirageRequestPlanner.sideComplete(
                        4096, MirageChunkKey.WEST_BAND_INTO_EAST, 5, 8, 4, presence),
                "one missing chunk must not be mistaken for a complete rectangle");
    }

    /**
     * The completeness check must use the same elliptical predicate as the server, otherwise a
     * trimmed corner that was never requested keeps the resend timer alive forever.
     */
    @Test
    void trimmedCornersAreNotCountedAsMissingChunks() {
        Set<Long> inCap = new HashSet<>();
        for (int chunkX = 256; chunkX <= 263; chunkX++) {
            for (int chunkZ = 1; chunkZ <= 9; chunkZ++) {
                if (MirageCapGeometry.inCap(4096, MirageChunkKey.WEST_BAND_INTO_EAST, 5, 8, 4, chunkX, chunkZ)) {
                    inCap.add(key(chunkX, chunkZ));
                }
            }
        }
        MirageRequestPlanner.Presence presence = (chunkX, chunkZ) -> inCap.contains(key(chunkX, chunkZ));
        assertTrue(MirageRequestPlanner.sideComplete(
                        4096, MirageChunkKey.WEST_BAND_INTO_EAST, 5, 8, 4, presence),
                "every in-cap chunk is present: the cap is whole even without the corners");
        assertFalse(MirageCapGeometry.inCap(4096, MirageChunkKey.WEST_BAND_INTO_EAST, 5, 8, 4, 263, 9),
                "precondition: (263,9) is a trimmed corner");
        assertFalse(MirageRequestPlanner.sideComplete(
                        4096, MirageChunkKey.WEST_BAND_INTO_EAST, 5, 8, 4,
                        (chunkX, chunkZ) -> inCap.contains(key(chunkX, chunkZ))
                                && !(chunkX == 262 && chunkZ == 5)),
                "(262,5) is inside the ellipse: missing it is a genuine miss");

        // The old full-rectangle set is a strict superset, so it would still be "complete", but a
        // corner-only payload (the trimmed ones present, the centre missing) must not be.
        assertFalse(MirageRequestPlanner.sideComplete(
                        4096, MirageChunkKey.WEST_BAND_INTO_EAST, 5, 8, 4,
                        (chunkX, chunkZ) -> MirageCapGeometry.inCap(
                                4096, MirageChunkKey.WEST_BAND_INTO_EAST, 5, 8, 4, chunkX, chunkZ)
                                && chunkZ != 5),
                "the seam row is required: that is what the player actually looks through");
    }

    /**
     * The capture showed the client re-requesting every {@code RESEND_TICKS} while the server was
     * still streaming mini-batches, and every such request made the server restart its queue. A
     * stale timer must therefore stay quiet while chunks are arriving — and nothing else may.
     */
    @Test
    void activeStreamingSwallowsTheStaleRetryAndNothingElse() {
        assertTrue(MirageRequestPlanner.suppressesStale(true, false, false, true, true),
                "chunks are still arriving: the stale resend must not restart the server queue");
        assertFalse(MirageRequestPlanner.suppressesStale(true, false, false, true, false),
                "a silent server still gets its retry");
        assertFalse(MirageRequestPlanner.suppressesStale(true, false, false, false, true),
                "no stale timer, nothing to suppress");
        assertFalse(MirageRequestPlanner.suppressesStale(false, false, false, true, true),
                "the first request always goes out");
        assertFalse(MirageRequestPlanner.suppressesStale(true, true, false, true, true),
                "a moved centre always goes out");
        assertFalse(MirageRequestPlanner.suppressesStale(true, false, true, true, true),
                "a grown cap always goes out");
    }

    @Test
    void streamActiveExpiresThreeSecondsAfterTheLastChunk() {
        assertEquals(60, MirageRequestPlanner.STREAM_ACTIVE_TICKS);
        assertFalse(MirageRequestPlanner.streamActive(0L, 500L), "nothing received yet");
        assertTrue(MirageRequestPlanner.streamActive(100L, 159L), "59 ticks later: still streaming");
        assertFalse(MirageRequestPlanner.streamActive(100L, 160L), "60 ticks later: silent again");
    }

    /**
     * Item 9 gate: the tableau may only activate once the rows the player actually looks through
     * (depth 0, the seam wall, then depth 1) have their full in-cap chunk set baked. Rows past the
     * requested depth are not required — the server truncated the cap, so they will never arrive.
     */
    @Test
    void theReadyGateNeedsTheFrontRowsOfTheRequestedCapAndNothingBeyondIt() {
        int slabX = 4096;
        int centerChunkZ = 5;
        int depth = 4;
        int halfWidth = 3;
        byte west = MirageChunkKey.WEST_BAND_INTO_EAST;

        assertTrue(ClientMirageManager.rowsComplete(west, slabX, centerChunkZ, depth, halfWidth, 1,
                        inCapOfRows(west, slabX, centerChunkZ, depth, halfWidth, 1)),
                "row 0 alone is enough for a depth-0 gate");
        assertFalse(ClientMirageManager.rowsComplete(west, slabX, centerChunkZ, depth, halfWidth, 2,
                        inCapOfRows(west, slabX, centerChunkZ, depth, halfWidth, 1)),
                "the depth-1 gate must wait for row 1");
        assertTrue(ClientMirageManager.rowsComplete(west, slabX, centerChunkZ, depth, halfWidth, 2,
                        inCapOfRows(west, slabX, centerChunkZ, depth, halfWidth, 2)),
                "rows 0 and 1 complete: the depth-1 gate opens");

        // Asking for more rows than the cap holds must clamp to the cap, never look past it.
        assertTrue(ClientMirageManager.rowsComplete(west, slabX, centerChunkZ, depth, halfWidth, 99,
                        inCapOfRows(west, slabX, centerChunkZ, depth, halfWidth, depth)),
                "rows past the requested depth were never generated and cannot be required");
        assertFalse(ClientMirageManager.rowsComplete(west, slabX, centerChunkZ, depth, halfWidth, 99,
                        inCapOfRows(west, slabX, centerChunkZ, depth, halfWidth, depth - 1)),
                "the last requested row is still part of the gate");

        // The reverse side walks the other way: row 0 is the chunk just west of the seam.
        byte east = MirageChunkKey.EAST_BAND_INTO_WEST;
        assertTrue(ClientMirageManager.rowsComplete(east, slabX, centerChunkZ, depth, halfWidth, 1,
                        inCapOfRows(east, slabX, centerChunkZ, depth, halfWidth, 1)),
                "the reverse side uses seamChunkX - 1 - row");
        assertFalse(ClientMirageManager.rowsComplete(east, slabX, centerChunkZ, depth, halfWidth, 1,
                        inCapOfRows(west, slabX, centerChunkZ, depth, halfWidth, 1)),
                "west-side chunks must not satisfy the east-side gate");

        // Trimmed corners are never demanded: the server never generated them, so a presence
        // function that reports them (and only them) as missing must still open the gate.
        MirageRequestPlanner.Presence corners = (chunkX, chunkZ) -> MirageCapGeometry.inCap(
                slabX, west, centerChunkZ, depth, halfWidth, chunkX, chunkZ);
        assertTrue(ClientMirageManager.rowsComplete(west, slabX, centerChunkZ, depth, halfWidth, 1, corners),
                "a trimmed corner reported missing must not block the gate");
    }

    private static final byte WEST = MirageChunkKey.WEST_BAND_INTO_EAST;
    private static final byte EAST = MirageChunkKey.EAST_BAND_INTO_WEST;

    @Test
    void approachAndRetreatPreserveCertifiedWidthUntilBothNewWingsBake() {
        var before = inCapOfRows(WEST, 4096, 0, 2, 8, 2);
        var visible = MirageDisplayWindow.select(null, 4096, WEST, 0, 2, 8, 0, false, false, before);
        assertEquals(new MirageDisplayWindow(-8, 8), visible);
        var wider = inCapOfRows(WEST, 4096, 0, 4, 10, 2);
        for (double distance : new double[]{191.9, 192.1, 191.9}) {
            var shape = MirageCapGeometry.capShape(distance, 12);
            visible = MirageDisplayWindow.select(visible, 4096, WEST, 0, shape.depthX(), shape.halfWidthZ(),
                    0, false, false, (x,z) -> z != 10 && wider.has(x,z));
            assertEquals(new MirageDisplayWindow(-8, 8), visible);
            assertFalse(visible.contains(10), "the delayed wing keeps its ordinary wall");
        }
        visible = MirageDisplayWindow.select(visible, 4096, WEST, 0, 4, 10, 0, false, false, wider);
        assertEquals(new MirageDisplayWindow(-10, 10), visible);
    }

    @Test
    void zBoundaryRoundTripRetainsTheCertifiedStripAndProtectsTheUnbakedEdge() {
        var baked = inCapOfRows(WEST, 4096, 0, 12, 12, 2);
        MirageDisplayWindow visible = null;
        for (double z : new double[]{15.9, 16.1, 15.9, 16.1}) {
            int center = (int) Math.floor(z / 16);
            visible = MirageDisplayWindow.select(visible, 4096, WEST, center, 12, 12, center, false, false, baked);
            assertEquals(new MirageDisplayWindow(-12, 12), visible);
            assertTrue(visible.relativeStart(z) <= 0 && visible.relativeEnd(z) > 0);
            assertEquals((float) (208.0 - z), visible.relativeEnd(z), "chunk +13 is outside the mask");
        }
        assertNull(MirageDisplayWindow.select(visible, 4096, WEST, 40, 12, 12, 40, true, false, baked));
    }

    @Test
    void crossingRequiresTheNewSidesBakedCoreEvenWhenTheOldSideIsWarm() {
        var west = inCapOfRows(WEST, 4096, 0, 12, 12, 2);
        assertEquals(new MirageDisplayWindow(-12,12),
                MirageDisplayWindow.select(null, 4096, WEST, 0, 12, 12, 0, false, false, west));
        assertNull(MirageDisplayWindow.select(null, 4096, EAST, 0, 12, 12, 0, true, true, west));
        var prefetched = inCapOfRows(EAST, 4096, 0, 4, 5, 1);
        var east = MirageDisplayWindow.select(null, 4096, EAST, 0, 12, 12, 0, false, true, prefetched);
        assertEquals(new MirageDisplayWindow(-4, 4), east);
        assertEquals(east, MirageDisplayWindow.select(east, 4096, EAST, 0, 12, 12, 0, false, false, prefetched));
    }

    @Test
    void firstRowStaysVisibleAsThePassageClosesButAnEmptyOrSingleColumnCannotStartIt() {
        var row0 = inCapOfRows(WEST, 4096, 0, 12, 12, 1);
        assertNull(MirageDisplayWindow.select(null, 4096, WEST, 0, 12, 12, 0, true, false, (x,z) -> false));
        assertNull(MirageDisplayWindow.select(null, 4096, WEST, 0, 12, 12, 0, true, false, (x,z) -> z == 0));
        assertNull(MirageDisplayWindow.select(null, 4096, WEST, 0, 12, 12, 0, false, false, row0));
        MirageDisplayWindow visible = null;
        for (double open : new double[]{0.003, 0.002, 0.001, 0.0, 0.003}) {
            visible = MirageDisplayWindow.select(visible, 4096, WEST, 0, 12, 12, 0, open > 0.002, false, row0);
            assertEquals(new MirageDisplayWindow(-12, 12), visible);
        }
    }

    @Test
    void onlyThisSidesFrontProgressCanDeferItsMissingColumnRetry() {
        var seam = new ClientMirageManager.Seam(4096);
        var east = seam.request(EAST);
        east.depth = 4;
        east.halfWidth = 5;
        east.centerChunkZ = 0;
        var a = seam.request(WEST).retry;
        var b = east.retry;
        a.sent(1);
        b.sent(1);
        for (int now : new int[]{101, 201, 301}) {
            seam.noteReceived(new MirageChunkKey(4096, EAST, 255, now / 100), now - 1);
            assertEquals(now != 201, a.due(now), "A retries at 101 and 301 despite traffic on B");
            if (a.due(now)) a.retried(now);
        }
        assertTrue(b.due(301), "even this side's progress cannot pass the hard retry deadline");
        b.sent(301);
        seam.noteReceived(new MirageChunkKey(6144, EAST, 383, 0), 398);
        seam.noteReceived(new MirageChunkKey(4096, EAST, 252, 0), 398);
        assertTrue(b.due(401), "foreign seams and deep rows do not refresh this front");
        seam.noteReceived(new MirageChunkKey(4096, EAST, 255, -1), 399);
        assertFalse(b.due(401));
        assertTrue(b.due(459), "retry when this side's front has been quiet for 60 ticks");
    }

    @Test
    void firstFrontBakeBeatsEvenAnEntireScanOfLoadedNeighbourRebakes() {
        record Job(MirageChunkKey key, int section, boolean hasMesh, boolean loaded) {}
        var request = new ClientMirageManager.Request();
        request.centerChunkZ = 0;
        request.depth = 12;
        request.halfWidth = 12;
        var queue = new MirageBakeQueue<Job>(job -> request.bakePriority(job.key(), job.hasMesh()));
        var centerKey = new MirageChunkKey(4096, WEST, 256, 0);
        for (int i = 0; i < 40; i++) queue.add(new Job(centerKey, i, true, true));
        var row1 = new Job(new MirageChunkKey(4096, WEST, 257, 0), 0, false, false);
        var wing = new Job(new MirageChunkKey(4096, WEST, 256, 12), 0, false, false);
        var core = new Job(centerKey, 41, false, false);
        queue.add(row1);
        queue.add(wing);
        queue.add(core);
        assertEquals(core, queue.poll(Job::loaded));
        assertEquals(wing, queue.poll(Job::loaded));
        assertEquals(row1, queue.poll(Job::loaded));
        assertTrue(queue.poll(Job::loaded).loaded());
    }

    @Test
    void diagnosticsDescribeTheRequestedSideIncludingAMissingNegativeSectionY() {
        var baked = ClientMirageManager.ColumnProgress.BAKED;
        var missing = ClientMirageManager.ColumnProgress.MISSING;
        var section = new ClientMirageManager.ColumnProgress(true, -3);
        String ready = ClientMirageManager.describeRow(4096, WEST, 0, 4, 4, 0, z -> baked);
        assertTrue(ready.contains("9/9/9 firstMissing=none"));
        String cold = ClientMirageManager.describeRow(4096, EAST, 0, 4, 4, 0,
                z -> z == -4 ? missing : z == 0 ? section : baked);
        assertTrue(cold.contains("9/8/7 firstMissing=255,-4/payload"));
        String baking = ClientMirageManager.describeRow(4096, EAST, 0, 4, 4, 1,
                z -> z == 0 ? section : baked);
        assertTrue(baking.contains("9/9/8 firstMissing=254,0/sectionY=-3"));
        assertTrue(ClientMirageManager.describeRow(4096, EAST, 0, 4, 4, 0, z -> baked)
                .contains("9/9/9 firstMissing=none"));
    }

    /** Presence of rows {@code 0..rows-1} under the cap, trimmed corners implicitly absent. */
    private static MirageRequestPlanner.Presence inCapOfRows(byte side, int slabX, int centerChunkZ,
            int depth, int halfWidth, int rows) {
        Set<Long> present = new HashSet<>();
        int seamChunkX = slabX >> 4;
        for (int row = 0; row < rows; row++) {
            int chunkX = side == MirageChunkKey.WEST_BAND_INTO_EAST
                    ? seamChunkX + row : seamChunkX - 1 - row;
            for (int dz = -halfWidth; dz <= halfWidth; dz++) {
                int chunkZ = centerChunkZ + dz;
                if (MirageCapGeometry.inCap(slabX, side, centerChunkZ, depth, halfWidth, chunkX, chunkZ)) {
                    present.add(key(chunkX, chunkZ));
                }
            }
        }
        return (chunkX, chunkZ) -> present.contains(key(chunkX, chunkZ));
    }

    private static long key(int chunkX, int chunkZ) {
        return ((long) chunkX << 32) | (chunkZ & 0xFFFFFFFFL);
    }
}
