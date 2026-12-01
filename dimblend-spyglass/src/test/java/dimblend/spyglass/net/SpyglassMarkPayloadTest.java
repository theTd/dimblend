package dimblend.spyglass.net;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dimblend.spyglass.structure.StructureKey;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.VarInt;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.Test;

class SpyglassMarkPayloadTest {
    private static final ResourceLocation ID = ResourceLocation.withDefaultNamespace("village");

    @Test
    void roundTripsSetAndClear() {
        assertRoundTrip(SpyglassSetMarkPayload.STREAM_CODEC,
                new SpyglassSetMarkPayload(Level.OVERWORLD, Optional.of(new StructureKey(ID, -64, 5))));
        assertRoundTrip(SpyglassSetMarkPayload.STREAM_CODEC,
                new SpyglassSetMarkPayload(Level.NETHER, Optional.empty()));
    }

    @Test
    void roundTripsEmptyFullAndContinuationPackets() {
        List<StructureKey> keys = IntStream.range(0, SpyglassOtherMarksPayload.MAX_KEYS)
                .mapToObj(index -> new StructureKey(ID, index, -index))
                .toList();
        assertRoundTrip(SpyglassOtherMarksPayload.STREAM_CODEC,
                new SpyglassOtherMarksPayload(Level.END, false, List.of()));
        assertRoundTrip(SpyglassOtherMarksPayload.STREAM_CODEC,
                new SpyglassOtherMarksPayload(Level.OVERWORLD, false, keys));
        assertRoundTrip(SpyglassOtherMarksPayload.STREAM_CODEC,
                new SpyglassOtherMarksPayload(Level.OVERWORLD, true, keys.subList(0, 1)));
    }

    @Test
    void rejectsCountOutsideWireBoundsBeforeReadingKeys() {
        for (int count : new int[] {-1, SpyglassOtherMarksPayload.MAX_KEYS + 1}) {
            ByteBuf buffer = Unpooled.buffer();
            try {
                ResourceKey.streamCodec(Registries.DIMENSION).encode(buffer, Level.OVERWORLD);
                buffer.writeBoolean(false);
                VarInt.write(buffer, count);
                assertThrows(DecoderException.class, () -> SpyglassOtherMarksPayload.STREAM_CODEC.decode(buffer));
            } finally {
                buffer.release();
            }
        }
    }

    private static <T> void assertRoundTrip(StreamCodec<ByteBuf, T> codec, T payload) {
        ByteBuf buffer = Unpooled.buffer();
        try {
            codec.encode(buffer, payload);
            assertEquals(payload, codec.decode(buffer));
            assertEquals(0, buffer.readableBytes());
        } finally {
            buffer.release();
        }
    }
}
