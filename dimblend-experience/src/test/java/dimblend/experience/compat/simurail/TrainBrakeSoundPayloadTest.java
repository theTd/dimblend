package dimblend.experience.compat.simurail;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

/** Pins the PLAY S2C wire contract: bounded action, finite coordinates, 48-source cap. */
class TrainBrakeSoundPayloadTest {

    private static final ResourceKey<Level> OVERWORLD = ResourceKey.create(
            net.minecraft.core.registries.Registries.DIMENSION,
            net.minecraft.resources.ResourceLocation.withDefaultNamespace("overworld"));

    private static TrainBrakeSoundPayload.Source source(long seed, double x) {
        return new TrainBrakeSoundPayload.Source(
                new UUID(seed, seed + 1L), new BlockPos((int) seed, 64, 0), new Vec3(x, 65.0D, -3.5D));
    }

    @Test
    void startRoundTripsEverySource() {
        List<TrainBrakeSoundPayload.Source> sources = List.of(source(1L, 12.25D), source(2L, -4000.0D));
        var original = new TrainBrakeSoundPayload(OVERWORLD, TrainBrakeSoundPayload.Action.START, 7L, sources);
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            TrainBrakeSoundPayload.STREAM_CODEC.encode(buffer, original);
            assertEquals(original, TrainBrakeSoundPayload.STREAM_CODEC.decode(buffer));
            assertFalse(buffer.isReadable());
        } finally {
            buffer.release();
        }
    }

    @Test
    void stopCarriesNoSourcesAndRoundTrips() {
        var original = new TrainBrakeSoundPayload(OVERWORLD, TrainBrakeSoundPayload.Action.STOP, 99L, List.of());
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            TrainBrakeSoundPayload.STREAM_CODEC.encode(buffer, original);
            assertEquals(original, TrainBrakeSoundPayload.STREAM_CODEC.decode(buffer));
        } finally {
            buffer.release();
        }
    }

    @Test
    void actionCodecIsABoundedEnum() {
        assertEquals(TrainBrakeSoundPayload.Action.START, decodeAction(0));
        assertEquals(TrainBrakeSoundPayload.Action.STOP, decodeAction(1));
        assertThrows(IllegalArgumentException.class, () -> decodeAction(2));
        assertThrows(IllegalArgumentException.class, () -> decodeAction(-1));
    }

    /** ACTION_CODEC reads a raw varint; Netty's ByteBuf has no writeVarInt, FriendlyByteBuf does. */
    private static TrainBrakeSoundPayload.Action decodeAction(int index) {
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer()).writeVarInt(index);
        try {
            return TrainBrakeSoundPayload.ACTION_CODEC.decode(buffer);
        } finally {
            buffer.release();
        }
    }

    @Test
    void constructorRejectsTooManySourcesZeroEpochAndNonFiniteCoordinates() {
        List<TrainBrakeSoundPayload.Source> tooMany = new ArrayList<>();
        for (int i = 0; i < TrainBrakeSoundPayload.MAX_SOURCES + 1; i++) {
            tooMany.add(source(i, i));
        }
        assertThrows(IllegalArgumentException.class, () -> new TrainBrakeSoundPayload(
                OVERWORLD, TrainBrakeSoundPayload.Action.START, 1L, tooMany));
        assertThrows(IllegalArgumentException.class, () -> new TrainBrakeSoundPayload(
                OVERWORLD, TrainBrakeSoundPayload.Action.START, 0L, List.of()));
        assertThrows(IllegalArgumentException.class, () -> new TrainBrakeSoundPayload.Source(
                UUID.randomUUID(), BlockPos.ZERO, new Vec3(Double.NaN, 0.0D, 0.0D)));
        assertThrows(IllegalArgumentException.class, () -> new TrainBrakeSoundPayload.Source(
                UUID.randomUUID(), BlockPos.ZERO, new Vec3(0.0D, Double.POSITIVE_INFINITY, 0.0D)));
    }

    @Test
    void decoderRejectsNonFiniteCoordinatesPokedIntoThePayload() {
        var payload = new TrainBrakeSoundPayload(OVERWORLD, TrainBrakeSoundPayload.Action.START, 5L,
                List.of(source(3L, 1.0D)));
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            TrainBrakeSoundPayload.STREAM_CODEC.encode(buffer, payload);
            int length = buffer.writerIndex();
            byte[] bytes = new byte[length];
            buffer.getBytes(0, bytes);
            // The last three doubles of the last source are x/y/z; poke NaN into z.
            long nanBits = Double.doubleToLongBits(Double.NaN);
            for (int i = 0; i < Long.BYTES; i++) {
                bytes[length - Long.BYTES + i] = (byte) (nanBits >>> (56 - 8 * i));
            }
            FriendlyByteBuf corrupted = new FriendlyByteBuf(Unpooled.wrappedBuffer(bytes));
            try {
                assertThrows(IllegalArgumentException.class,
                        () -> TrainBrakeSoundPayload.STREAM_CODEC.decode(corrupted));
            } finally {
                corrupted.release();
            }
        } finally {
            buffer.release();
        }
    }
}
