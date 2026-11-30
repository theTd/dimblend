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
 * Server → client push telling one client which lane (see
 * {@link dimblend.worldgen.BandLayout#laneName}) the band it currently stands
 * in belongs to, plus the scripted outward neighbor's lane ("" = random draw,
 * displayed as "未知"). Drives client-only cosmetic features: the Biome
 * Notifier "地下" suffix (see dimblend.mixin.BiomeNotifierMixin) and the
 * current/next region names above the band progress HUD. Both sides register
 * the same payload, with a receiver installed only on the physical client.
 */
public record BandLanePayload(String lane, String nextLane) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<BandLanePayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath("dimblend", "band_lane"));

    public static final StreamCodec<FriendlyByteBuf, BandLanePayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8, BandLanePayload::lane,
            ByteBufCodecs.STRING_UTF8, BandLanePayload::nextLane,
            BandLanePayload::new);

    public static void register(PayloadRegistrar registrar) {
        registrar.playToClient(TYPE, STREAM_CODEC, BandLanePayload::handle);
    }

    @Override
    public CustomPacketPayload.Type<BandLanePayload> type() {
        return TYPE;
    }

    private static void handle(BandLanePayload payload, IPayloadContext context) {
        // PayloadRegistrar already wraps handlers onto the main thread.
        CoreClientReceivers.BAND_LANE.accept(payload, context);
    }
}
