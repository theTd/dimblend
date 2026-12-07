package dimblend.experience.compat.simurail;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

/**
 * Pins the batch-1207 item-16 wire contract of the whole-server, non-attenuated sound payload:
 * the sound id, volume and pitch survive a round trip, the canonical constructor rejects
 * non-finite / out-of-range values (so a malformed packet can never reach {@code AL_GAIN}),
 * and the ender brake's 2.60 fits inside the declared bound.
 */
class GlobalTrainSoundPayloadTest {

    private static final ResourceLocation ENDER = ResourceLocation.fromNamespaceAndPath(
            "dimblend_experience", "ender_brake");

    private static FriendlyByteBuf buffer() {
        return new FriendlyByteBuf(Unpooled.buffer());
    }

    @Test
    void roundTripsTheEnderBrakeAnnouncement() {
        var original = new GlobalTrainSoundPayload(
                ENDER, GlobalTrainSoundSender.ENDER_VOLUME, TrainSpeedGateMath.EMERGENCY_BRAKE_PITCH);
        FriendlyByteBuf buffer = buffer();
        try {
            GlobalTrainSoundPayload.STREAM_CODEC.encode(buffer, original);
            assertEquals(original, GlobalTrainSoundPayload.STREAM_CODEC.decode(buffer));
            assertFalse(buffer.isReadable());
        } finally {
            buffer.release();
        }
    }

    @Test
    void roundTripsNamespaceSlashPathsAndPlainResourceLocations() {
        var plain = new GlobalTrainSoundPayload(
                ResourceLocation.withDefaultNamespace("ender_brake"), 1.0F, 1.0F);
        FriendlyByteBuf buffer = buffer();
        try {
            GlobalTrainSoundPayload.STREAM_CODEC.encode(buffer, plain);
            assertEquals(plain, GlobalTrainSoundPayload.STREAM_CODEC.decode(buffer));
        } finally {
            buffer.release();
        }
    }

    @Test
    void constructorAcceptsTheDeclaredVolumeAndPitchBounds() {
        assertEquals(2.60F, GlobalTrainSoundSender.ENDER_VOLUME,
                "the ender brake announcement volume is a fixed constant, not a tunable");
        assertTrue(GlobalTrainSoundPayload.MAX_VOLUME >= GlobalTrainSoundSender.ENDER_VOLUME,
                "the 2.60 announcement must fit inside the payload bound");

        new GlobalTrainSoundPayload(ENDER, GlobalTrainSoundPayload.MAX_VOLUME, GlobalTrainSoundPayload.MIN_PITCH);
        new GlobalTrainSoundPayload(ENDER, Float.MIN_VALUE, GlobalTrainSoundPayload.MAX_PITCH);
    }

    @Test
    void constructorRejectsOutOfRangeVolumeAndPitch() {
        assertThrows(IllegalArgumentException.class,
                () -> new GlobalTrainSoundPayload(ENDER, 0.0F, 1.0F));
        assertThrows(IllegalArgumentException.class,
                () -> new GlobalTrainSoundPayload(ENDER, -2.6F, 1.0F));
        assertThrows(IllegalArgumentException.class,
                () -> new GlobalTrainSoundPayload(ENDER, GlobalTrainSoundPayload.MAX_VOLUME + 0.01F, 1.0F));
        assertThrows(IllegalArgumentException.class,
                () -> new GlobalTrainSoundPayload(ENDER, Float.NaN, 1.0F));
        assertThrows(IllegalArgumentException.class,
                () -> new GlobalTrainSoundPayload(ENDER, Float.POSITIVE_INFINITY, 1.0F));
        assertThrows(IllegalArgumentException.class,
                () -> new GlobalTrainSoundPayload(ENDER, 2.60F, 0.0F));
        assertThrows(IllegalArgumentException.class,
                () -> new GlobalTrainSoundPayload(ENDER, 2.60F, Float.NaN));
        assertThrows(IllegalArgumentException.class,
                () -> new GlobalTrainSoundPayload(ENDER, 2.60F, 1.0F + GlobalTrainSoundPayload.MAX_PITCH));
        assertThrows(NullPointerException.class,
                () -> new GlobalTrainSoundPayload(null, 2.60F, 1.0F));
    }

    @Test
    void decoderRejectsAPokedOutOfRangeVolume() {
        var payload = new GlobalTrainSoundPayload(ENDER, 2.60F, 1.0F);
        FriendlyByteBuf buffer = buffer();
        try {
            GlobalTrainSoundPayload.STREAM_CODEC.encode(buffer, payload);
            int length = buffer.writerIndex();
            byte[] bytes = new byte[length];
            buffer.getBytes(0, bytes);
            // Layout: ResourceLocation string (varint length + UTF-8), then float volume, float pitch.
            int volumeOffset = length - 2 * Float.BYTES;
            int badVolume = Float.floatToRawIntBits(99.0F);
            for (int i = 0; i < Float.BYTES; i++) {
                bytes[volumeOffset + i] = (byte) (badVolume >>> (24 - 8 * i));
            }
            FriendlyByteBuf corrupted = new FriendlyByteBuf(Unpooled.wrappedBuffer(bytes));
            try {
                assertThrows(IllegalArgumentException.class,
                        () -> GlobalTrainSoundPayload.STREAM_CODEC.decode(corrupted));
            } finally {
                corrupted.release();
            }
        } finally {
            buffer.release();
        }
    }

    @Test
    void typeIdIsStableAndNamespacedUnderTheMod() {
        assertEquals(ResourceLocation.fromNamespaceAndPath("dimblend_experience", "global_train_sound"),
                GlobalTrainSoundPayload.TYPE.id());
    }
}
