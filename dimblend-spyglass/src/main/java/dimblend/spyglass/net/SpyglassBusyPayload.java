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
 * Server → client "a scan is in flight" state: the percentage of the batch that is done and the
 * batch's position in the player's scan cycle.
 *
 * <p>The snapshot only arrives when the scan has finished, so a scoping player would otherwise look
 * at an empty lens with no feedback while the server sweeps loaded chunks, reads region files and
 * replays world generation. The client shows the {@code 测算中 50%-2/14 / Measuring 50%-2/14} line
 * while this flag is set. Wire format: one boolean, then three {@code VAR_INT}s — percentage, 1-based
 * batch index, estimated total batches.
 *
 * <p><b>Range.</b> The percentage is clamped to {@code 0..100} on construction, the batch index to
 * {@code >= 1}, and the total to {@code >= batchIndex} (a total below the current batch would read as
 * "batch 3 of 2"). A {@code busy == false} payload always carries {@code 0, 1, 1}: "not busy" is the
 * client's clear signal, and keeping a stale batch number in it would only give the handler state to
 * forget twice.
 *
 * <p>Added in protocol version 8 as a one-boolean flag (the same version that removed the shape
 * payload); the percentage came with protocol 10 and the batch numbers with protocol 11, so a
 * protocol-10 client must not connect (it would read the two extra varints as the next packet's
 * prefix).
 */
public record SpyglassBusyPayload(boolean busy, int percent, int batchIndex, int totalBatches)
        implements CustomPacketPayload {
    /** Inclusive lower bound of the wire percentage. */
    public static final int MIN_PERCENT = 0;
    /** Inclusive upper bound of the wire percentage. */
    public static final int MAX_PERCENT = 100;
    /** Lower bound of the 1-based batch index (and of the total, which is never below it). */
    public static final int MIN_BATCH_INDEX = 1;

    public static final Type<SpyglassBusyPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(DimBlendSpyglass.MODID, "scan_busy"));

    public static final StreamCodec<ByteBuf, SpyglassBusyPayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public SpyglassBusyPayload decode(ByteBuf buf) {
            FriendlyByteBuf buffer = new FriendlyByteBuf(buf);
            boolean busy = buffer.readBoolean();
            int percent = buffer.readVarInt();
            int batchIndex = buffer.readVarInt();
            int totalBatches = buffer.readVarInt();
            return new SpyglassBusyPayload(busy, percent, batchIndex, totalBatches);
        }

        @Override
        public void encode(ByteBuf buf, SpyglassBusyPayload value) {
            FriendlyByteBuf buffer = new FriendlyByteBuf(buf);
            buffer.writeBoolean(value.busy());
            buffer.writeVarInt(value.percent());
            buffer.writeVarInt(value.batchIndex());
            buffer.writeVarInt(value.totalBatches());
        }
    };

    public SpyglassBusyPayload {
        // Canonical form: no busy line ever carries a percentage or batch numbers, and a busy line is
        // always in range (a damaged or hand-built payload decodes to the nearest valid numbers
        // instead of overflowing the client's cache slots).
        if (busy) {
            percent = clampPercent(percent);
            batchIndex = Math.max(MIN_BATCH_INDEX, batchIndex);
            totalBatches = Math.max(batchIndex, totalBatches);
        } else {
            percent = 0;
            batchIndex = MIN_BATCH_INDEX;
            totalBatches = MIN_BATCH_INDEX;
        }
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

    public static void sendTo(
            ServerPlayer player, boolean busy, int percent, int batchIndex, int totalBatches) {
        PacketDistributor.sendToPlayer(player, new SpyglassBusyPayload(busy, percent, batchIndex, totalBatches));
    }
}
