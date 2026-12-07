package dimblend.spyglass.net;

import dimblend.spyglass.DimBlendSpyglass;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Server → client "a scan is in flight" state, with the percentage of this batch that is done.
 *
 * <p>The snapshot only arrives when the scan has finished, so a scoping player would otherwise look
 * at an empty lens with no feedback while the server sweeps loaded chunks, reads region files and
 * replays world generation. The client shows the {@code 测算中 / Measuring} line while this flag is
 * set. Wire format: one boolean, then a {@code VAR_INT} percentage.
 *
 * <p><b>Range.</b> The percentage is clamped to {@code 0..100} on construction, and a
 * {@code busy == false} payload always carries {@code 0}: "not busy" is the client's clear signal, and
 * keeping a stale number in it would only give the handler state to forget twice.
 *
 * <p>Added in protocol version 8 as a one-boolean flag (the same version that removed the shape
 * payload); the percentage is the protocol 10 shape, so a protocol-9 client must not connect.
 */
public record SpyglassBusyPayload(boolean busy, int percent) implements CustomPacketPayload {
    /** Inclusive lower bound of the wire percentage. */
    public static final int MIN_PERCENT = 0;
    /** Inclusive upper bound of the wire percentage. */
    public static final int MAX_PERCENT = 100;

    public static final Type<SpyglassBusyPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(DimBlendSpyglass.MODID, "scan_busy"));

    public static final StreamCodec<ByteBuf, SpyglassBusyPayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public SpyglassBusyPayload decode(ByteBuf buf) {
            FriendlyByteBuf buffer = new FriendlyByteBuf(buf);
            boolean busy = buffer.readBoolean();
            int percent = buffer.readVarInt();
            return new SpyglassBusyPayload(busy, percent);
        }

        @Override
        public void encode(ByteBuf buf, SpyglassBusyPayload value) {
            FriendlyByteBuf buffer = new FriendlyByteBuf(buf);
            buffer.writeBoolean(value.busy());
            buffer.writeVarInt(value.percent());
        }
    };

    public SpyglassBusyPayload {
        // Canonical form: no busy line ever carries a percentage, and a busy line is always in range
        // (a damaged or hand-built payload decodes to the nearest valid percentage instead of
        // overflowing the client's cache slot).
        percent = busy ? clampPercent(percent) : 0;
    }

    /** Clamps a percentage into {@link #MIN_PERCENT}..{@link #MAX_PERCENT}. */
    public static int clampPercent(int percent) {
        if (percent < MIN_PERCENT) {
            return MIN_PERCENT;
        }
        return Math.min(percent, MAX_PERCENT);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void sendTo(ServerPlayer player, boolean busy, int percent) {
        PacketDistributor.sendToPlayer(player, new SpyglassBusyPayload(busy, percent));
    }
}
