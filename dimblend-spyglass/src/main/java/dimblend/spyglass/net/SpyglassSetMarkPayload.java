package dimblend.spyglass.net;

import dimblend.spyglass.DimBlendSpyglass;
import dimblend.spyglass.structure.StructureKey;
import io.netty.buffer.ByteBuf;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

/** Client → server selection update. An empty key clears the sender's current mark. */
public record SpyglassSetMarkPayload(ResourceKey<Level> dimension, Optional<StructureKey> key)
        implements CustomPacketPayload {
    public static final Type<SpyglassSetMarkPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(DimBlendSpyglass.MODID, "set_mark"));

    public static final StreamCodec<ByteBuf, SpyglassSetMarkPayload> STREAM_CODEC = StreamCodec.composite(
            ResourceKey.streamCodec(Registries.DIMENSION), SpyglassSetMarkPayload::dimension,
            ByteBufCodecs.optional(StructureKey.STREAM_CODEC), SpyglassSetMarkPayload::key,
            SpyglassSetMarkPayload::new);

    public SpyglassSetMarkPayload {
        Objects.requireNonNull(dimension, "dimension");
        Objects.requireNonNull(key, "key");
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
