package dimblend.compat.starlight;

import dimblend.network.CoreClientReceivers;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Server → client: whether Eternal Starlight's meteor shower is active in {@code dimblend:rotating}.
 *
 * <p><b>Why a dimblend payload instead of ES's own packets.</b> ES's {@code UpdateWeatherPacket} /
 * {@code S2C_CLEAR_WEATHER} are only ever sent by ES's own sender, which runs for
 * {@code eternal_starlight:starlight}. Those packets also feed the process-wide
 * {@code ClientWeatherState}, whose {@code levelTarget} is ES's "sky occlusion": the third
 * {@code RenderSystem.setShaderColor} in {@code ESSkyRenderer#renderSky} derives the dead-star
 * alpha from {@code 1 - rainLevel}, so a stale "meteor shower" state both faded the moon out and
 * spawned meteors that nobody could stop. This payload carries the only thing the rotating client
 * needs — meteor on/off — and leaves ES's real dimension on its own packets and its own state.
 *
 * <p><b>False is a real value, not a missing packet.</b> The server sends an explicit
 * {@code false} when the shower ends, and a baseline on login / dimension change / respawn, so the
 * client never has to guess from silence.
 *
 * <p><b>Registration is optional.</b> {@code DimBlend#onRegisterPayloads} registers this on a
 * {@code registrar.optional()} copy: an older client without the channel is skipped by
 * {@code NetworkRegistry.hasChannel} in {@link StarlightWeatherController} and is not disconnected.
 * The core registrar version stays 4.
 */
public record StarlightWeatherPayload(boolean meteorActive) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<StarlightWeatherPayload> TYPE =
            new CustomPacketPayload.Type<>(
                    ResourceLocation.fromNamespaceAndPath("dimblend", "starlight_weather"));

    public static final StreamCodec<FriendlyByteBuf, StarlightWeatherPayload> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.BOOL, StarlightWeatherPayload::meteorActive,
                    StarlightWeatherPayload::new);

    public static void register(PayloadRegistrar registrar) {
        registrar.playToClient(TYPE, STREAM_CODEC, StarlightWeatherPayload::handle);
    }

    @Override
    public CustomPacketPayload.Type<StarlightWeatherPayload> type() {
        return TYPE;
    }

    private static void handle(StarlightWeatherPayload payload, IPayloadContext context) {
        // PayloadRegistrar already wraps handlers onto the main thread.
        CoreClientReceivers.STARLIGHT_WEATHER.accept(payload, context);
    }
}
