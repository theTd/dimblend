package dimblend.band;

import dimblend.network.CoreClientReceivers;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Server → client push carrying the rotating dimension's band size so the
 * client can derive band index and within-band progress from its own X
 * coordinate for the HUD. Both sides register the same payload, with a
 * receiver installed only on the physical client.
 */
public record BandInfoPayload(int bandSize) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<BandInfoPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath("dimblend", "band_info"));

    public static final StreamCodec<FriendlyByteBuf, BandInfoPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.INT, BandInfoPayload::bandSize,
            BandInfoPayload::new);

    public static void register(PayloadRegistrar registrar) {
        registrar.playToClient(TYPE, STREAM_CODEC, BandInfoPayload::handle);
    }

    @Override
    public CustomPacketPayload.Type<BandInfoPayload> type() {
        return TYPE;
    }

    private static void handle(BandInfoPayload payload, IPayloadContext context) {
        // PayloadRegistrar already wraps handlers onto the main thread.
        CoreClientReceivers.BAND_INFO.accept(payload, context);
    }
}
