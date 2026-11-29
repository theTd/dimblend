package dimblend.bandrift;

import dimblend.client.bandrift.ClientForceLoadedSables;
import io.netty.handler.codec.DecoderException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Server to client: the UUIDs of the Sable sub-levels the server is force-loading in the rotating
 * dimension.
 *
 * <p><b>Ids only, no geometry.</b> See {@link ClientForceLoadedSables} for the reasoning: the
 * client already has every sub-level's swept box (Sable maintains it per tick with the interpolated
 * pose), so the packet carries the identity and the client resolves the box. Sending boxes from the
 * server would be a tick stale and would need extrapolation to stay attached to the drawing train.</p>
 *
 * <p><b>Registration is the integrator's one line.</b> {@code DimBlend#onRegisterPayloads} must call
 * {@link #register} — it also flips {@link ForceLoadedSableSync}'s "registered" flag, which is what
 * keeps the sync from sending an unregistered payload (NeoForge throws on that) and warns once
 * instead.</p>
 *
 * <p><b>Empty list is meaningful.</b> It clears the client set, which is how a seam stops opening
 * for a train that just stopped being force-loaded (docked, removed, world closed).</p>
 */
public record ForceLoadedSablePayload(List<UUID> ids) implements CustomPacketPayload {

    /** Server-side bound: every train this pack can force-load at once, with slack. */
    public static final int MAX_IDS = 128;

    public static final CustomPacketPayload.Type<ForceLoadedSablePayload> TYPE =
            new CustomPacketPayload.Type<>(
                    ResourceLocation.fromNamespaceAndPath("dimblend", "force_loaded_sables"));

    public static final StreamCodec<FriendlyByteBuf, ForceLoadedSablePayload> STREAM_CODEC =
            new StreamCodec<FriendlyByteBuf, ForceLoadedSablePayload>() {
                @Override
                public ForceLoadedSablePayload decode(FriendlyByteBuf buffer) {
                    int count = buffer.readVarInt();
                    if (count < 0 || count > MAX_IDS) {
                        throw new DecoderException("ForceLoadedSablePayload count out of range: " + count);
                    }
                    List<UUID> ids = new ArrayList<>(count);
                    for (int i = 0; i < count; i++) {
                        ids.add(buffer.readUUID());
                    }
                    return new ForceLoadedSablePayload(ids);
                }

                @Override
                public void encode(FriendlyByteBuf buffer, ForceLoadedSablePayload payload) {
                    List<UUID> ids = payload.ids;
                    buffer.writeVarInt(ids.size());
                    for (UUID id : ids) {
                        buffer.writeUUID(id);
                    }
                }
            };

    public ForceLoadedSablePayload {
        ids = ids == null ? List.of() : List.copyOf(ids);
    }

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    /**
     * Registers the payload and tells the server-side sync it may start sending.
     *
     * <p>Call from {@code DimBlend#onRegisterPayloads}, after the {@code PayloadRegistrar} is
     * created. The registrar's protocol version must be bumped in the same edit (see the module
     * report): a client without this payload would otherwise be told to decode a packet it has no
     * handler for.</p>
     */
    public static void register(PayloadRegistrar registrar) {
        registrar.playToClient(TYPE, STREAM_CODEC, ForceLoadedSablePayload::handle);
        ForceLoadedSableSync.markPayloadRegistered();
    }

    public static void handle(ForceLoadedSablePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (FMLEnvironment.dist == Dist.CLIENT) {
                ClientForceLoadedSables.apply(payload.ids());
            }
        });
    }
}
