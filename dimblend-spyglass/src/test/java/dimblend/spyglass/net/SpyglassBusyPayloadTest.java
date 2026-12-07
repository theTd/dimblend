package dimblend.spyglass.net;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

/**
 * The busy payload is the only thing the client shows while a scan runs, so its wire shape and its
 * value domain are pinned here: one boolean then three VAR_INTs (percentage, batch index, total
 * batches), the percentage clamped to 0..100, the batch numbers to {@code 1 <= index <= total}, and
 * everything forced to {@code 0, 1, 1} whenever the flag is down.
 */
class SpyglassBusyPayloadTest {
    @Test
    void roundTripsAllFourFields() {
        for (boolean busy : new boolean[] {true, false}) {
            for (int percent : new int[] {0, 1, 37, 59, 60, 89, 90, 100}) {
                for (int[] batch : new int[][] {{1, 1}, {1, 14}, {2, 14}, {14, 14}, {7, 9}}) {
                    SpyglassBusyPayload original =
                            new SpyglassBusyPayload(busy, percent, batch[0], batch[1]);
                    ByteBuf buffer = Unpooled.buffer();
                    try {
                        SpyglassBusyPayload.STREAM_CODEC.encode(buffer, original);
                        SpyglassBusyPayload decoded = SpyglassBusyPayload.STREAM_CODEC.decode(buffer);
                        assertEquals(original, decoded);
                        assertEquals(busy, decoded.busy());
                        assertEquals(busy ? percent : 0, decoded.percent());
                        assertEquals(busy ? batch[0] : 1, decoded.batchIndex());
                        assertEquals(busy ? batch[1] : 1, decoded.totalBatches());
                        assertEquals(0, buffer.readableBytes(), "the codec must consume exactly its own bytes");
                    } finally {
                        buffer.release();
                    }
                }
            }
        }
    }

    @Test
    void writesOneBooleanThenThreeVarInts() {
        ByteBuf buffer = Unpooled.buffer();
        try {
            SpyglassBusyPayload.STREAM_CODEC.encode(buffer, new SpyglassBusyPayload(true, 100, 1, 1));
            // 100, 1 and 1 are one VAR_INT byte each, so the whole payload is exactly four bytes.
            assertEquals(4, buffer.readableBytes());
            assertEquals(1, buffer.readUnsignedByte(), "the flag must stay the first byte");
            assertEquals(100, buffer.readUnsignedByte(), "the percentage must be the first varint");
            assertEquals(1, buffer.readUnsignedByte(), "the batch index follows the percentage");
            assertEquals(1, buffer.readUnsignedByte(), "the total batches close the payload");
            assertFalse(buffer.isReadable());
        } finally {
            buffer.release();
        }
    }

    @Test
    void decodesAHandWrittenPayload() {
        ByteBuf buffer = Unpooled.buffer();
        try {
            new FriendlyByteBuf(buffer).writeBoolean(true);
            new FriendlyByteBuf(buffer).writeVarInt(37);
            new FriendlyByteBuf(buffer).writeVarInt(2);
            new FriendlyByteBuf(buffer).writeVarInt(14);
            SpyglassBusyPayload decoded = SpyglassBusyPayload.STREAM_CODEC.decode(buffer);
            assertTrue(decoded.busy());
            assertEquals(37, decoded.percent());
            assertEquals(2, decoded.batchIndex());
            assertEquals(14, decoded.totalBatches());
        } finally {
            buffer.release();
        }
    }

    @Test
    void clampsDecodedPercentagesIntoTheCacheRange() {
        for (int wire : new int[] {101, 300, 65_535, -1}) {
            ByteBuf buffer = Unpooled.buffer();
            try {
                new FriendlyByteBuf(buffer).writeBoolean(true);
                new FriendlyByteBuf(buffer).writeVarInt(wire);
                new FriendlyByteBuf(buffer).writeVarInt(1);
                new FriendlyByteBuf(buffer).writeVarInt(1);
                int percent = SpyglassBusyPayload.STREAM_CODEC.decode(buffer).percent();
                assertTrue(percent >= SpyglassBusyPayload.MIN_PERCENT, "decoded below the range: " + percent);
                assertTrue(percent <= SpyglassBusyPayload.MAX_PERCENT, "decoded above the range: " + percent);
            } finally {
                buffer.release();
            }
        }
    }

    @Test
    void clampsThePercentageAndForcesZeroWhenNotBusy() {
        assertEquals(100, new SpyglassBusyPayload(true, 250, 1, 1).percent());
        assertEquals(0, new SpyglassBusyPayload(true, -7, 1, 1).percent());
        assertEquals(0, new SpyglassBusyPayload(true, 0, 1, 1).percent());
        assertEquals(100, new SpyglassBusyPayload(true, 100, 1, 1).percent());
        // A down flag is the client's clear signal: it never carries a stale number.
        assertEquals(0, new SpyglassBusyPayload(false, 73, 2, 14).percent());
        assertEquals(0, new SpyglassBusyPayload(false, -73, -4, 99).percent());
        assertEquals(1, new SpyglassBusyPayload(false, 73, 2, 14).batchIndex());
        assertEquals(1, new SpyglassBusyPayload(false, 73, 2, 14).totalBatches());
    }

    @Test
    void keepsTheBatchNumbersInTheirOneBasedDomain() {
        assertEquals(1, new SpyglassBusyPayload(true, 10, 0, 0).batchIndex());
        assertEquals(1, new SpyglassBusyPayload(true, 10, -3, 5).batchIndex());
        assertEquals(1, new SpyglassBusyPayload(true, 10, 1, 1).totalBatches());
        // A total below the current batch would read as "batch 3 of 2".
        assertEquals(3, new SpyglassBusyPayload(true, 10, 3, 2).totalBatches());
        assertEquals(3, new SpyglassBusyPayload(true, 10, 3, -9).totalBatches());
        assertEquals(14, new SpyglassBusyPayload(true, 10, 2, 14).totalBatches());
    }

    @Test
    void clampPercentKeepsTheEndpoints() {
        assertEquals(0, SpyglassBusyPayload.clampPercent(0));
        assertEquals(0, SpyglassBusyPayload.clampPercent(-1));
        assertEquals(0, SpyglassBusyPayload.clampPercent(Integer.MIN_VALUE));
        assertEquals(100, SpyglassBusyPayload.clampPercent(100));
        assertEquals(100, SpyglassBusyPayload.clampPercent(101));
        assertEquals(100, SpyglassBusyPayload.clampPercent(Integer.MAX_VALUE));
        assertEquals(64, SpyglassBusyPayload.clampPercent(64));
    }

    @Test
    void theRangeMatchesTheHudCache() {
        assertEquals(0, SpyglassBusyPayload.MIN_PERCENT);
        assertEquals(100, SpyglassBusyPayload.MAX_PERCENT);
        assertEquals(1, SpyglassBusyPayload.MIN_BATCH_INDEX);
    }

    @Test
    void theHandlerStoresTheWholeStateAndResetsCleanly() {
        SpyglassBusyHandlers.handle(new SpyglassBusyPayload(true, 50, 2, 14));
        assertTrue(SpyglassBusyHandlers.isBusy());
        assertEquals(50, SpyglassBusyHandlers.percent());
        assertEquals(2, SpyglassBusyHandlers.batchIndex());
        assertEquals(14, SpyglassBusyHandlers.totalBatches());

        // A down payload is the clear: no stale percentage or batch number survives it.
        SpyglassBusyHandlers.handle(new SpyglassBusyPayload(false, 50, 2, 14));
        assertFalse(SpyglassBusyHandlers.isBusy());
        assertEquals(0, SpyglassBusyHandlers.percent());
        assertEquals(1, SpyglassBusyHandlers.batchIndex());
        assertEquals(1, SpyglassBusyHandlers.totalBatches());

        SpyglassBusyHandlers.handle(new SpyglassBusyPayload(true, 90, 6, 9));
        assertEquals(6, SpyglassBusyHandlers.batchIndex());
        SpyglassBusyHandlers.reset();
        assertFalse(SpyglassBusyHandlers.isBusy());
        assertEquals(0, SpyglassBusyHandlers.percent());
        assertEquals(1, SpyglassBusyHandlers.batchIndex());
        assertEquals(1, SpyglassBusyHandlers.totalBatches());
    }
}
