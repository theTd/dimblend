package dimblend.radio.net;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

class RadioHelloPayloadTest {
    @Test
    void roundTripsExistingWireFieldsAtTheStringAndDurationLimits() {
        var expected = new RadioHelloPayload(Map.of(
                1, Map.of("a".repeat(RadioHelloPayload.MAX_HASH_LENGTH), RadioHelloPayload.MAX_DURATION_SECONDS),
                14, Map.of("b", 0.0, "c", 23.5)));
        withBuffer(buf -> {
            RadioHelloPayload.STREAM_CODEC.encode(buf, expected);
            assertEquals(expected, RadioHelloPayload.STREAM_CODEC.decode(buf));
            assertEquals(0, buf.readableBytes());
        });
    }

    @Test
    void rejectsOutOfRangeCountsBeforeReadingEntries() {
        for (int count : new int[] {-1, RadioHelloPayload.MAX_STATIONS + 1}) {
            rejects(buf -> buf.writeVarInt(count));
        }
        for (int count : new int[] {-1, RadioHelloPayload.MAX_TRACKS_PER_STATION + 1}) {
            rejects(buf -> buf.writeVarInt(1).writeVarInt(1).writeVarInt(count));
        }
    }

    @Test
    void rejectsTooManyTracksAcrossStations() {
        rejects(buf -> {
            int stations = RadioHelloPayload.MAX_TOTAL_TRACKS / RadioHelloPayload.MAX_TRACKS_PER_STATION;
            buf.writeVarInt(stations + 1);
            for (int station = 0; station < stations; station++) {
                buf.writeVarInt(station).writeVarInt(RadioHelloPayload.MAX_TRACKS_PER_STATION);
                for (int track = 0; track < RadioHelloPayload.MAX_TRACKS_PER_STATION; track++) {
                    buf.writeUtf("track-" + track).writeDouble(1.0);
                }
            }
            buf.writeVarInt(stations).writeVarInt(1);
        });
    }

    @Test
    void rejectsOverlengthHashesAndInvalidDurations() {
        rejects(buf -> writeTrack(buf, "é".repeat(RadioHelloPayload.MAX_HASH_LENGTH + 1), 1.0));
        rejects(buf -> writeTrack(buf, "a".repeat(RadioHelloPayload.MAX_HASH_LENGTH * 4), 1.0));
        for (double duration : new double[] {-1, Double.NaN, Double.POSITIVE_INFINITY,
                RadioHelloPayload.MAX_DURATION_SECONDS + 1}) {
            rejects(buf -> writeTrack(buf, "hash", duration));
        }
    }

    @Test
    void rejectsDuplicateStationsAndHashes() {
        rejects(buf -> buf.writeVarInt(2).writeVarInt(1).writeVarInt(0).writeVarInt(1).writeVarInt(0));
        rejects(buf -> buf.writeVarInt(1).writeVarInt(1).writeVarInt(2)
                .writeUtf("same").writeDouble(5).writeUtf("same").writeDouble(6));
    }

    private static void writeTrack(FriendlyByteBuf buf, String hash, double duration) {
        buf.writeVarInt(1).writeVarInt(1).writeVarInt(1).writeUtf(hash).writeDouble(duration);
    }

    private static void rejects(Consumer<FriendlyByteBuf> writer) {
        withBuffer(buf -> {
            writer.accept(buf);
            assertThrows(DecoderException.class, () -> RadioHelloPayload.STREAM_CODEC.decode(buf));
        });
    }

    private static void withBuffer(Consumer<FriendlyByteBuf> action) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            action.accept(buf);
        } finally {
            buf.release();
        }
    }
}
