package dimblend.spyglass.structure;

import io.netty.buffer.ByteBuf;
import io.netty.handler.codec.DecoderException;
import java.util.Objects;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;

/**
 * Stable identity of one saved structure start: the structure id plus the chunk the start was saved
 * in.
 *
 * <p>Structure type alone is not unique: the same structure can be saved many times in one world,
 * and per-structure data (bounds, predicted flag) must not mix two villages up. The start chunk is
 * unique per structure type in a chunk: {@code structures.starts} is a map keyed by structure id
 * inside each chunk ({@code ChunkSerializer.java:442-452}), and a chunk only holds the start of a
 * structure whose placement put it there. The key is carried in {@link StructureOutline}, so both
 * sides can refer to one identified structure.
 *
 * <p>Both coordinates are bounded like outline coordinates: a chunk coordinate beyond
 * {@link OutlineBox#MAX_COORDINATE} {@code >> 4} cannot come from a saved structure start and is
 * rejected instead of letting later arithmetic overflow.
 */
public record StructureKey(ResourceLocation id, int startChunkX, int startChunkZ) {
    /** Largest supported chunk coordinate; keeps block coordinates inside an {@code int}. */
    public static final int MAX_CHUNK_COORDINATE = OutlineBox.MAX_COORDINATE >> 4;
    public static final StreamCodec<ByteBuf, StructureKey> STREAM_CODEC = StreamCodec.composite(
            ResourceLocation.STREAM_CODEC, StructureKey::id,
            ByteBufCodecs.INT, StructureKey::startChunkX,
            ByteBufCodecs.INT, StructureKey::startChunkZ,
            StructureKey::decode);

    public StructureKey {
        Objects.requireNonNull(id, "id");
        requireChunkCoordinate(startChunkX);
        requireChunkCoordinate(startChunkZ);
    }

    private static StructureKey decode(ResourceLocation id, int startChunkX, int startChunkZ) {
        try {
            return new StructureKey(id, startChunkX, startChunkZ);
        } catch (IllegalArgumentException exception) {
            throw new DecoderException("Invalid structure key: " + exception.getMessage(), exception);
        }
    }

    private static void requireChunkCoordinate(int chunk) {
        if (chunk < -MAX_CHUNK_COORDINATE || chunk > MAX_CHUNK_COORDINATE) {
            throw new IllegalArgumentException("Structure start chunk outside the world: " + chunk);
        }
    }
}
