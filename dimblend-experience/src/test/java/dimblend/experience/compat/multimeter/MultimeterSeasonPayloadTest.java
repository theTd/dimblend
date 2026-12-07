package dimblend.experience.compat.multimeter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.netty.buffer.Unpooled;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.Test;

/**
 * Pins the MULTIMETER_SEASON PLAY S2C v2 contract: dimension + tropical flag + frame,
 * {@code NO_FRAME} as the shared clear sentinel, and decode degradation instead of clamping.
 */
class MultimeterSeasonPayloadTest {

    private static final ResourceKey<Level> OVERWORLD = key("minecraft", "overworld");
    private static final ResourceKey<Level> ROTATING = key("dimblend", "rotating");

    private static ResourceKey<Level> key(String namespace, String path) {
        return ResourceKey.create(Registries.DIMENSION, ResourceLocation.fromNamespaceAndPath(namespace, path));
    }

    @Test
    void temperateFramesRoundTrip() {
        for (int frame = 0; frame < MultimeterCalendarRules.TEMPERATE_FRAME_COUNT; frame++) {
            MultimeterSeasonPayload original = new MultimeterSeasonPayload(OVERWORLD, false, frame);
            FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
            try {
                MultimeterSeasonPayload.STREAM_CODEC.encode(buffer, original);
                assertEquals(original, MultimeterSeasonPayload.STREAM_CODEC.decode(buffer));
                assertFalse(buffer.isReadable(), "decoder must consume the whole frame " + frame);
            } finally {
                buffer.release();
            }
        }
    }

    @Test
    void tropicalFramesRoundTrip() {
        for (int frame = 0; frame < MultimeterCalendarRules.TROPICAL_FRAME_COUNT; frame++) {
            MultimeterSeasonPayload original = new MultimeterSeasonPayload(ROTATING, true, frame);
            FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
            try {
                MultimeterSeasonPayload.STREAM_CODEC.encode(buffer, original);
                MultimeterSeasonPayload decoded = MultimeterSeasonPayload.STREAM_CODEC.decode(buffer);
                assertEquals(original, decoded);
                assertTrue(decoded.tropical());
                assertFalse(buffer.isReadable());
            } finally {
                buffer.release();
            }
        }
    }

    @Test
    void clearSentinelRoundTrips() {
        MultimeterSeasonPayload clear = new MultimeterSeasonPayload(ROTATING, false,
                MultimeterSeasonPayload.NO_FRAME);
        assertFalse(clear.hasFrame());
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            MultimeterSeasonPayload.STREAM_CODEC.encode(buffer, clear);
            assertEquals(clear, MultimeterSeasonPayload.STREAM_CODEC.decode(buffer));
        } finally {
            buffer.release();
        }
    }

    @Test
    void constructorDegradesInvalidFramesInsteadOfClamping() {
        assertEquals(MultimeterSeasonPayload.NO_FRAME,
                new MultimeterSeasonPayload(OVERWORLD, false, 12).frame());
        assertEquals(MultimeterSeasonPayload.NO_FRAME,
                new MultimeterSeasonPayload(OVERWORLD, false, -3).frame());
        assertEquals(MultimeterSeasonPayload.NO_FRAME,
                new MultimeterSeasonPayload(OVERWORLD, true, 6).frame());
        assertEquals(5, new MultimeterSeasonPayload(OVERWORLD, true, 5).frame());
        assertEquals(11, new MultimeterSeasonPayload(OVERWORLD, false, 11).frame());
    }

    @Test
    void tropicalFramesAreNotTemperateFrames() {
        // 合法温带号 9..11 在热带族里必须降级（热带只有 0..5，且映射不是恒等）
        MultimeterSeasonPayload tropical = new MultimeterSeasonPayload(OVERWORLD, true,
                MultimeterCalendarRules.tropicalFrame(9));
        assertEquals(0, tropical.frame());
        assertTrue(MultimeterCalendarRules.isValidFrame(true, tropical.frame()));
    }

    /** 一个坏包塞进来的越界帧必须在解码期降为 NO_FRAME。 */
    @Test
    void decoderDegradesOutOfRangeFrames() {
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            MultimeterSeasonPayload.STREAM_CODEC.encode(buffer,
                    new MultimeterSeasonPayload(OVERWORLD, false, 11));
            // 末字节是 frame 的单字节 varint（0..11 都是单字节）。
            buffer.setByte(buffer.writerIndex() - 1, 12);
            MultimeterSeasonPayload decoded = MultimeterSeasonPayload.STREAM_CODEC.decode(buffer);
            assertEquals(MultimeterSeasonPayload.NO_FRAME, decoded.frame(),
                    "an out-of-range temperate frame must degrade to NO_FRAME");
            assertFalse(decoded.hasFrame());
        } finally {
            buffer.release();
        }
    }

    @Test
    void decoderDegradesOutOfRangeTropicalFrames() {
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            MultimeterSeasonPayload.STREAM_CODEC.encode(buffer,
                    new MultimeterSeasonPayload(OVERWORLD, true, 5));
            buffer.setByte(buffer.writerIndex() - 1, 6);
            MultimeterSeasonPayload decoded = MultimeterSeasonPayload.STREAM_CODEC.decode(buffer);
            assertEquals(MultimeterSeasonPayload.NO_FRAME, decoded.frame(),
                    "an out-of-range tropical frame must degrade to NO_FRAME");
        } finally {
            buffer.release();
        }
    }

    @Test
    void payloadTypeStaysStable() {
        assertEquals(ResourceLocation.fromNamespaceAndPath("dimblend_experience", "multimeter_season"),
                MultimeterSeasonPayload.TYPE.id());
    }
}
