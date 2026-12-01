package dimblend.experience.compat.create;

import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TrainHornBroadcastPayloadTest {
    @Test
    void scopeAndFadeInRoundTrip() {
        BlockPos pos = new BlockPos(-8, 72, 19);
        for (TrainHornPayload original : new TrainHornPayload[]{
                new TrainHornPayload(pos, (byte) 2, 1.25F, true, true, 40),
                new TrainHornPayload(pos, (byte) 2, 1.25F, false, true, 0),
                new TrainHornPayload(pos, (byte) 0, 1.0F, true, false, 40)}) {
            var buffer = Unpooled.buffer();
            try {
                TrainHornPayload.STREAM_CODEC.encode(buffer, original);
                assertEquals(original, TrainHornPayload.STREAM_CODEC.decode(buffer));
                assertEquals(0, buffer.readableBytes());
            } finally {
                buffer.release();
            }
        }
    }

    @Test
    void negativeFadeInIsClampedOnDecode() {
        var buffer = Unpooled.buffer();
        try {
            TrainHornPayload.STREAM_CODEC.encode(buffer,
                    new TrainHornPayload(BlockPos.ZERO, (byte) 0, 1.0F, true, false, 0));
            buffer.writerIndex(buffer.writerIndex() - 1);
            ByteBufCodecs.VAR_INT.encode(buffer, -40);
            assertEquals(0, TrainHornPayload.STREAM_CODEC.decode(buffer).fadeInTicks());
            assertEquals(0, buffer.readableBytes());
        } finally {
            buffer.release();
        }
    }
}
