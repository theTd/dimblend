package dimblend.blocks.compat.create.pullswitch;

import dimblend.blocks.DimBlendBlocks;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Zero-byte C2S release: the client says "the use key is up", once per hold.
 *
 * <p>The payload deliberately carries nothing. It is not a position but a statement about the sender, so one packet
 * covers every ring that player is holding, including rings inside a Sable moving train where a world
 * {@code BlockPos} would not even identify the block. The server resolves the actual switches through
 * {@link PullRingSwitchActiveHolds}.</p>
 *
 * <p>Releasing is player-local and cannot shorten anyone else's hold, and the tail it installs is
 * {@link PullRingSwitchTiming#RELEASE_TAIL_TICKS} ticks: never shorter than the one-second floor of a tap, never longer
 * than the deadline already set.</p>
 */
public record PullRingSwitchReleasePayload() implements CustomPacketPayload {

    public static final PullRingSwitchReleasePayload INSTANCE = new PullRingSwitchReleasePayload();

    public static final Type<PullRingSwitchReleasePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(DimBlendBlocks.MODID, "pull_ring_switch_release"));

    public static final StreamCodec<ByteBuf, PullRingSwitchReleasePayload> STREAM_CODEC = StreamCodec.unit(INSTANCE);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    private static void handle(PullRingSwitchReleasePayload payload, IPayloadContext context) {
        // Holding state lives on the server thread, so the release has to be applied there.
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                PullRingSwitchActiveHolds.releaseAll(player.getUUID());
            }
        });
    }

    public static void register(IEventBus modEventBus) {
        modEventBus.addListener(PullRingSwitchReleasePayload::onRegisterPayloads);
    }

    private static void onRegisterPayloads(RegisterPayloadHandlersEvent event) {
        // Optional: a peer without this payload must still be able to join. The client already gates the send on
        // NetworkRegistry#hasChannel, and the server keeps the 10-tick repeat tail as a fallback when no release
        // arrives. PayloadRegistrar#optional() hands back a modified *copy*, so the required TrainTubeLinksPayload
        // channel registered from its own registrar is untouched.
        PayloadRegistrar registrar = event.registrar(DimBlendBlocks.MODID).optional();
        registrar.playToServer(TYPE, STREAM_CODEC, PullRingSwitchReleasePayload::handle);
    }
}
