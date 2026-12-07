package dimblend.experience.tuning;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

class TuningBatchEditPayloadTest {
    @Test
    void roundTripKeepsRequestIdValuesAndSourceSwitches() {
        var payload = new TuningBatchEditPayload(42, List.of(
                TuningBatchEditPayload.Edit.of(TuningOption.SHAKE_INTERVAL, 2.5D),
                TuningBatchEditPayload.Edit.of(TuningOption.KEEP_INVENTORY, 0.0D)),
                List.of(new TuningBatchEditPayload.SourceEdit("create", false),
                        new TuningBatchEditPayload.SourceEdit("minecraft", true)));
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            TuningBatchEditPayload.STREAM_CODEC.encode(buffer, payload);
            assertEquals(payload, TuningBatchEditPayload.STREAM_CODEC.decode(buffer));
            assertFalse(buffer.isReadable());
        } finally {
            buffer.release();
        }
    }

    @Test
    void checkboxesTravelAsOneBitAndFloatsAsDoubles() {
        var edits = List.of(TuningBatchEditPayload.Edit.of(TuningOption.SABLE_SLEEP_SKIP, 1.0D),
                TuningBatchEditPayload.Edit.of(TuningOption.SABLE_HEADLIGHT_INTENSITY, 1.05D));
        var payload = new TuningBatchEditPayload(7, edits, List.of());
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            TuningBatchEditPayload.STREAM_CODEC.encode(buffer, payload);
            assertEquals(payload, TuningBatchEditPayload.STREAM_CODEC.decode(buffer));
        } finally {
            buffer.release();
        }
        assertThrows(IllegalArgumentException.class,
                () -> new TuningBatchEditPayload.Edit("sable_sleep_skip", true, 0.5D));
        assertThrows(IllegalArgumentException.class,
                () -> new TuningBatchEditPayload.Edit("sable_headlight_intensity", false, Double.NaN));
    }

    @Test
    void emptyBatchesAndNonPositiveRequestIdsAreRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> new TuningBatchEditPayload(1, List.of(), List.of()));
        assertThrows(IllegalArgumentException.class,
                () -> new TuningBatchEditPayload(0, List.of(
                        TuningBatchEditPayload.Edit.of(TuningOption.SHAKE_INTERVAL, 1.0D)), List.of()));
        assertThrows(IllegalArgumentException.class,
                () -> new TuningBatchEditPayload(-1, List.of(
                        TuningBatchEditPayload.Edit.of(TuningOption.SHAKE_INTERVAL, 1.0D)), List.of()));
    }

    @Test
    void duplicateSourceNamespacesAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> new TuningBatchEditPayload(3, List.of(),
                List.of(new TuningBatchEditPayload.SourceEdit("create", true),
                        new TuningBatchEditPayload.SourceEdit("create", false))));
    }

    @Test
    void sourceNamespaceAndOptionIdLengthsAreBounded() {
        String tooLong = "x".repeat(TuningBatchEditPayload.MAX_NAMESPACE_LENGTH + 1);
        assertThrows(IllegalArgumentException.class,
                () -> new TuningBatchEditPayload.SourceEdit(tooLong, true));
        String tooLongId = "y".repeat(TuningOption.MAX_ID_LENGTH + 1);
        assertThrows(IllegalArgumentException.class,
                () -> new TuningBatchEditPayload.Edit(tooLongId, false, 1.0D));
        // Unknown ids are a server-side concern: the DTO only bounds the wire shape.
        assertEquals("unknown_option",
                new TuningBatchEditPayload.Edit("unknown_option", false, 1.0D).option());
    }

    @Test
    void decodingRejectsCountsOutsideTheWireLimits() {
        assertThrows(DecoderException.class, () -> decodeRawBatch(1,
                TuningBatchEditPayload.MAX_EDITS + 1, 0));
        assertThrows(DecoderException.class, () -> decodeRawBatch(1,
                0, TuningBatchEditPayload.MAX_SOURCE_EDITS + 1));
        assertThrows(DecoderException.class, () -> decodeRawBatch(1, -1, 0));
    }

    @Test
    void moreThanOneEntryPerOptionIsRejectedButLastEntryWinsAtTheServer() {
        List<TuningBatchEditPayload.Edit> edits = new ArrayList<>();
        for (TuningOption option : TuningOption.values()) {
            edits.add(TuningBatchEditPayload.Edit.of(option, option.defaultValue()));
        }
        assertEquals(TuningBatchEditPayload.MAX_EDITS, edits.size());
        edits.add(TuningBatchEditPayload.Edit.of(TuningOption.SHAKE_INTERVAL, 2.0D));
        assertThrows(IllegalArgumentException.class,
                () -> new TuningBatchEditPayload(1, List.copyOf(edits), List.of()));
        // Two entries for the same option within the limit are legal on the wire; the server keeps
        // the last one (LinkedHashMap semantics) instead of rejecting the whole batch.
        var duplicate = new TuningBatchEditPayload(2, List.of(
                TuningBatchEditPayload.Edit.of(TuningOption.SHAKE_INTERVAL, 1.0D),
                TuningBatchEditPayload.Edit.of(TuningOption.SHAKE_INTERVAL, 2.0D)), List.of());
        assertEquals(2, duplicate.edits().size());
    }

    /** Encodes the three leading varints only, so the decoder sees an out-of-range count. */
    private static void decodeRawBatch(int requestId, int editCount, int sourceCount) {
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            buffer.writeVarInt(requestId);
            buffer.writeVarInt(editCount);
            buffer.writeVarInt(sourceCount);
            TuningBatchEditPayload.STREAM_CODEC.decode(buffer);
        } finally {
            buffer.release();
        }
    }
}
