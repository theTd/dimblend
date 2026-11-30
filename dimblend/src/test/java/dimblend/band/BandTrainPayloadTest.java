package dimblend.band;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.netty.buffer.Unpooled;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

/**
 * {@link BandTrainPayload} codec: the wire carries the two ends of the train (head / tail) plus the
 * alert bit. The chase rewrites the alert bit every sync (red line to the nest, requirements §3.3),
 * and the HUD needs both ends to draw the {@code >} and {@code [} glyphs (A16).
 */
class BandTrainPayloadTest {
    @Test
    void roundTripsBothEndsAndAlert() {
        for (boolean alert : new boolean[] {false, true}) {
            for (double[] ends : new double[][] {{12345.5, 12345.5}, {4180.0, 3910.0}, {-80.0, 80.0}}) {
                BandTrainPayload original = new BandTrainPayload(ends[0], ends[1], alert);
                FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
                try {
                    BandTrainPayload.STREAM_CODEC.encode(buffer, original);
                    BandTrainPayload decoded = BandTrainPayload.STREAM_CODEC.decode(buffer);
                    assertEquals(original, decoded);
                    assertEquals(ends[0], decoded.headX(), "head survives the wire");
                    assertEquals(ends[1], decoded.tailX(), "tail survives the wire");
                    assertEquals(alert, decoded.alert(), "the alert bit must survive the wire");
                    assertFalse(buffer.isReadable(), "the codec must consume exactly one payload");
                } finally {
                    buffer.release();
                }
            }
        }
    }

    @Test
    void emptyBaselineRoundTripsInTheExistingFields() {
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            BandTrainPayload.STREAM_CODEC.encode(buffer, BandTrainPayload.EMPTY);
            BandTrainPayload decoded = BandTrainPayload.STREAM_CODEC.decode(buffer);
            assertEquals(BandTrainPayload.EMPTY, decoded);
            assertTrue(BandTrainMath.keepLast(java.util.Optional.empty(), decoded.headX(), decoded.tailX()).isEmpty());
            assertFalse(decoded.alert());
        } finally {
            buffer.release();
        }
    }

    @Test
    void atIsTheSinglePointFormUsedForAlerts() {
        assertEquals(new BandTrainPayload(700.0, 700.0, true), BandTrainPayload.at(700.0, true),
                "警戒目标只有一个点，两端相等");
        assertEquals(700.0, BandTrainPayload.at(700.0, false).headX());
        assertEquals(700.0, BandTrainPayload.at(700.0, false).tailX());
    }

    @Test
    void alertIsPartOfPayloadIdentitySoTheSyncResendsOnColourChange() {
        // BandTrainSync's dedupe stores whole payloads: a colour flip at the same x must count as
        // a change, otherwise the line stays white while the nest is alarmed.
        assertNotEquals(new BandTrainPayload(1000.0, 1020.0, false), new BandTrainPayload(1000.0, 1020.0, true));
        assertEquals(new BandTrainPayload(1000.0, 1020.0, true), new BandTrainPayload(1000.0, 1020.0, true));
    }

    @Test
    void eitherEndMovingCountsAsAChange() {
        assertNotEquals(new BandTrainPayload(1000.0, 1020.0, false), new BandTrainPayload(1010.0, 1020.0, false),
                "车头动了就要重发");
        assertNotEquals(new BandTrainPayload(1000.0, 1020.0, false), new BandTrainPayload(1000.0, 1040.0, false),
                "车尾动了也要重发，否则 HUD 的 [ 停在旧位置");
    }

    @Test
    void overridePushesAreDistinctFromOrdinaryPushes() {
        Set<BandTrainPayload> distinct = new HashSet<>();
        assertTrue(distinct.add(new BandTrainPayload(0.0, 0.0, false)));
        assertTrue(distinct.add(new BandTrainPayload(0.0, 0.0, true)));
        assertTrue(distinct.add(new BandTrainPayload(1.0, 2.0, false)));
        assertEquals(3, distinct.size());
    }
}
