package dimblend.dragonchase.entity;

import dimblend.dragonchase.DimBlendDragonChase;
import dimblend.dragonchase.DragonChaseClientReceivers;
import io.netty.handler.codec.DecoderException;
import java.util.Objects;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Server to client: the entity ids of the live fireball-spawned world crystals.
 *
 * <p>The client draws an End Gateway purple beam over each of these crystals while it is alive.
 * A separate payload from {@link CrystalBeams} because world crystals are a distinct set from the
 * crystals mounted on crystal cars, and every player in the dimension gets the list. The
 * dimension id lets the renderer never draw ghost beams from another level during a transition.
 */
public record WorldCrystalPillars(ResourceLocation dimension, int[] entityIds) implements CustomPacketPayload {
    /** 50 % of the vanilla End Gateway beam radii ({@code TheEndGatewayRenderer}: 0.15F / 0.175F). */
    public static final float BEAM_RADIUS = 0.075F;
    public static final float BEAM_GLOW_RADIUS = 0.0875F;

    public static final CustomPacketPayload.Type<WorldCrystalPillars> TYPE =
            new CustomPacketPayload.Type<>(DimBlendDragonChase.id("world_crystal_pillars"));

    public static final StreamCodec<RegistryFriendlyByteBuf, WorldCrystalPillars> STREAM_CODEC =
            new StreamCodec<RegistryFriendlyByteBuf, WorldCrystalPillars>() {
                @Override
                public WorldCrystalPillars decode(RegistryFriendlyByteBuf buffer) {
                    ResourceLocation dimension = buffer.readResourceLocation();
                    int count = buffer.readVarInt();
                    if (count < 0 || count > buffer.readableBytes()) {
                        throw new DecoderException("WorldCrystalPillars count out of range: " + count);
                    }
                    int[] ids = new int[count];
                    for (int i = 0; i < count; i++) {
                        ids[i] = buffer.readVarInt();
                    }
                    return new WorldCrystalPillars(dimension, ids);
                }

                @Override
                public void encode(RegistryFriendlyByteBuf buffer, WorldCrystalPillars payload) {
                    buffer.writeResourceLocation(payload.dimension);
                    int[] ids = payload.entityIds;
                    buffer.writeVarInt(ids.length);
                    for (int id : ids) {
                        buffer.writeVarInt(id);
                    }
                }
            };

    public WorldCrystalPillars {
        Objects.requireNonNull(dimension, "dimension");
        entityIds = entityIds.clone();
    }

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    /** Registration hook; the module's payload registrar calls this once. */
    public static void register(PayloadRegistrar registrar) {
        registrar.playToClient(TYPE, STREAM_CODEC, WorldCrystalPillars::handle);
    }

    public static void handle(WorldCrystalPillars payload, IPayloadContext context) {
        context.enqueueWork(() -> DragonChaseClientReceivers.receive(payload));
    }
}
