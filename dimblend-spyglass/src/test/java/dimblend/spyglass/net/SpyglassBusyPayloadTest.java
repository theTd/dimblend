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
 * value domain are pinned here: one boolean then a VAR_INT percentage, clamped to 0..100, forced to
 * zero whenever the flag is down.
 */
class SpyglassBusyPayloadTest {
    @Test
    void roundTripsFlagAndPercent() {
        for (boolean busy : new boolean[] {true, false}) {
            for (int percent : new int[] {0, 1, 37, 59, 60, 89, 90, 100}) {
                SpyglassBusyPayload original = new SpyglassBusyPayload(busy, percent);
                ByteBuf buffer = Unpooled.buffer();
                try {
                    SpyglassBusyPayload.STREAM_CODEC.encode(buffer, original);
                    SpyglassBusyPayload decoded = SpyglassBusyPayload.STREAM_CODEC.decode(buffer);
                    assertEquals(original, decoded);
                    assertEquals(busy, decoded.busy());
                    assertEquals(busy ? percent : 0, decoded.percent());
                    assertEquals(0, buffer.readableBytes(), "the codec must consume exactly its own bytes");
                } finally {
                    buffer.release();
                }
            }
        }
    }

    @Test
    void writesOneBooleanThenAVarInt() {
        ByteBuf buffer = Unpooled.buffer();
        try {
            SpyglassBusyPayload.STREAM_CODEC.encode(buffer, new SpyglassBusyPayload(true, 100));
            // 100 is one VAR_INT byte, so the whole payload is exactly two bytes.
            assertEquals(2, buffer.readableBytes());
            assertEquals(1, buffer.readUnsignedByte(), "the flag must stay the first byte");
            assertEquals(100, buffer.readUnsignedByte(), "the percentage must be the varint that follows");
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
            SpyglassBusyPayload decoded = SpyglassBusyPayload.STREAM_CODEC.decode(buffer);
            assertTrue(decoded.busy());
            assertEquals(37, decoded.percent());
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
        assertEquals(100, new SpyglassBusyPayload(true, 250).percent());
        assertEquals(0, new SpyglassBusyPayload(true, -7).percent());
        assertEquals(0, new SpyglassBusyPayload(true, 0).percent());
        assertEquals(100, new SpyglassBusyPayload(true, 100).percent());
        // A down flag is the client's clear signal: it never carries a stale number.
        assertEquals(0, new SpyglassBusyPayload(false, 73).percent());
        assertEquals(0, new SpyglassBusyPayload(false, -73).percent());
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
    }
}
