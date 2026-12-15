package dimblend.experience.compat.yat;

import static org.junit.jupiter.api.Assertions.*;

import io.netty.buffer.Unpooled;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

class WaterSourceOverridesTest {
    @Test
    void snapshotsAndWireRoundTrip() {
        int a = WaterSourceOverrides.key(-1, -64, 15);
        int b = WaterSourceOverrides.key(0, 319, 0);
        int c = WaterSourceOverrides.key(1, 0, 2);
        var original = WaterSourceOverrides.EMPTY.with(b, 1).with(a, 2).with(c, 0);
        assertSame(original, original.with(c, 0));
        var codec = WaterSourceOverrides.CODEC;
        var saved = assertInstanceOf(IntArrayTag.class, codec.encodeStart(NbtOps.INSTANCE, original).getOrThrow());
        var changed = original.with(a, 0).with(b, -1);
        assertEquals(0, changed.get(a));
        assertEquals(-1, changed.get(b));
        assertTrue(changed.with(a, -1).with(c, -1).isEmpty());
        var restored = codec.parse(NbtOps.INSTANCE, saved).getOrThrow();
        saved.getAsIntArray()[0] = 3;
        assertEquals(2, original.get(a));
        assertEquals(2, restored.get(a));
        assertTrue(codec.parse(NbtOps.INSTANCE, saved).error().isPresent());
        var buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            var wire = WaterSourceOverrides.STREAM_CODEC;
            wire.encode(buf, restored);
            wire.encode(buf, WaterSourceOverrides.EMPTY);
            var copy = wire.decode(buf);
            assertEquals(2, copy.get(a));
            assertEquals(1, copy.get(b));
            assertEquals(0, copy.get(c));
            assertTrue(wire.decode(buf).isEmpty());
            assertEquals(0, buf.readableBytes());
        } finally {
            buf.release();
        }
    }
}
