package dimblend.spyglass.net;

import dimblend.spyglass.DimBlendSpyglass;
import dimblend.spyglass.structure.StructureKey;
import io.netty.buffer.ByteBuf;
import io.netty.handler.codec.DecoderException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.VarInt;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

/** Server → client marks by other players. A large union is sent in ordered chunks. */
public record SpyglassOtherMarksPayload(ResourceKey<Level> dimension, boolean append, List<StructureKey> keys)
        implements CustomPacketPayload {
    public static final int MAX_KEYS = 256;
    public static final Type<SpyglassOtherMarksPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(DimBlendSpyglass.MODID, "other_marks"));

    private static final StreamCodec<ByteBuf, List<StructureKey>> KEYS_CODEC = StreamCodec.of(
            (buf, keys) -> {
                VarInt.write(buf, keys.size());
                for (StructureKey key : keys) {
                    StructureKey.STREAM_CODEC.encode(buf, key);
                }
            },
            buf -> {
                int size = VarInt.read(buf);
                if (size < 0 || size > MAX_KEYS) {
                    throw new DecoderException("Invalid other mark count: " + size);
                }
                List<StructureKey> keys = new ArrayList<>(size);
                for (int i = 0; i < size; i++) {
                    keys.add(StructureKey.STREAM_CODEC.decode(buf));
                }
                return keys;
            });

    public static final StreamCodec<ByteBuf, SpyglassOtherMarksPayload> STREAM_CODEC = StreamCodec.composite(
            ResourceKey.streamCodec(Registries.DIMENSION), SpyglassOtherMarksPayload::dimension,
            ByteBufCodecs.BOOL, SpyglassOtherMarksPayload::append,
            KEYS_CODEC, SpyglassOtherMarksPayload::keys,
            SpyglassOtherMarksPayload::new);

    public SpyglassOtherMarksPayload {
        Objects.requireNonNull(dimension, "dimension");
        keys = List.copyOf(keys);
        if (keys.size() > MAX_KEYS) {
            throw new IllegalArgumentException("Too many other marks: " + keys.size());
        }
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
