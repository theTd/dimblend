package dimblend.mirage;

import java.util.BitSet;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/** Optional incremental request. Bits identify already received columns of the requested cap. */
public record MirageGapRequestPayload(MirageRequestPayload request, byte[] received) implements CustomPacketPayload {
    public static final Type<MirageGapRequestPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath("dimblend", "mirage_gap_request"));
    private static final int STRIDE = 2 * MirageCapGeometry.MAX_HALF_WIDTH_Z + 1;
    private static final int MAX_BYTES = (STRIDE * MirageCapGeometry.MAX_DEPTH_X + 7) / 8;
    private static final StreamCodec<RegistryFriendlyByteBuf, MirageGapRequestPayload> CODEC = StreamCodec.composite(
            MirageRequestPayload.STREAM_CODEC, MirageGapRequestPayload::request,
            ByteBufCodecs.byteArray(MAX_BYTES), MirageGapRequestPayload::received, MirageGapRequestPayload::new);

    public static int bitIndex(int row, int dz) {
        return row * STRIDE + dz + MirageCapGeometry.MAX_HALF_WIDTH_Z;
    }

    @Override
    public Type<MirageGapRequestPayload> type() {
        return TYPE;
    }

    public static void register(PayloadRegistrar registrar) {
        registrar.playToServer(TYPE, CODEC, (payload, context) -> {
            if (context.player() instanceof ServerPlayer player) {
                MirageServerManager.get().onRequest(player, payload.request(), BitSet.valueOf(payload.received()));
            }
        });
    }
}
