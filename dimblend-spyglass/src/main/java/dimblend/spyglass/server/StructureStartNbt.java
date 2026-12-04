package dimblend.spyglass.server;

import dimblend.spyglass.structure.OutlineBox;
import dimblend.spyglass.structure.StructureKey;
import dimblend.spyglass.structure.StructureOutline;
import java.io.DataInput;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import javax.annotation.Nullable;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.visitors.CollectFields;
import net.minecraft.nbt.visitors.FieldSelector;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.chunk.storage.ChunkStorage;

/**
 * Streams only the fields needed to outline a chunk's saved structure starts, and rejects data that
 * cannot belong to the requested chunk.
 *
 * <p>Only chunks saved by the running game version are understood. A chunk with any other
 * {@code DataVersion} is not interpreted and is reported as
 * {@link SkipReason#UNSUPPORTED_DATA_VERSION}; this read path never upgrades saved data.
 *
 * <p>Streaming matters: {@link CollectFields} skips everything that is not selected, so region reads
 * never inflate block data or entities.
 */
final class StructureStartNbt {
    private StructureStartNbt() {
    }

    /** Why a chunk produced no outlines. {@link #NONE} means the chunk was read successfully. */
    enum SkipReason {
        NONE,
        UNSUPPORTED_DATA_VERSION,
        IDENTITY_MISMATCH
    }

    /**
     * How far the saved chunk got through generation, as far as this read path can tell.
     *
     * <p>{@link #AT_OR_AFTER_STRUCTURE_STARTS} means the chunk's {@code structures.starts} map is
     * the world's real answer: every structure whose placement put a start in this chunk either
     * assembled (it is in the map) or produced nothing (it is not). A requested structure missing
     * from that map is therefore a <b>generated negative</b>, not "no data", and must not be
     * predicted. {@link #BEFORE_STRUCTURE_STARTS} is a chunk saved earlier in the pipeline — its
     * start map is not filled in yet, so absence proves nothing. {@link #UNKNOWN} covers a missing
     * or unrecognised {@code Status} (older layouts, modded statuses): also "proves nothing".
     */
    enum GenerationStage {
        BEFORE_STRUCTURE_STARTS,
        AT_OR_AFTER_STRUCTURE_STARTS,
        UNKNOWN
    }

    /**
     * Vanilla chunk statuses from {@code ChunkStatus.java:20-31}, ordered. {@code empty} is the only
     * one before structure placement; everything else has already run it. The names are compared as
     * strings instead of going through {@code ChunkStatus.byName} so this pure read path needs no
     * registry (and stays testable without bootstrapping the game). Any other name, including a
     * modded status, is {@link GenerationStage#UNKNOWN}.
     */
    private static final Set<String> AFTER_STRUCTURE_STARTS = Set.of(
            "structure_starts",
            "structure_references",
            "biomes",
            "noise",
            "surface",
            "carvers",
            "features",
            "initialize_light",
            "light",
            "spawn",
            "full");

    record StartsRead(List<StructureOutline> outlines, SkipReason skipReason, GenerationStage stage) {
        StartsRead {
            outlines = List.copyOf(outlines);
        }

        /** True when a missing start in this chunk is a real, generated negative. */
        boolean structureStartsReached() {
            return this.stage == GenerationStage.AT_OR_AFTER_STRUCTURE_STARTS;
        }
    }

    @Nullable
    static CompoundTag readPartial(DataInput input) throws IOException {
        CollectFields fields = new CollectFields(
                new FieldSelector(IntTag.TYPE, "DataVersion"),
                // Identity of the chunk that was actually read. Selecting them lets the scanner
                // reject NBT from a different chunk after a concurrent region rewrite.
                new FieldSelector(IntTag.TYPE, "xPos"),
                new FieldSelector(IntTag.TYPE, "zPos"),
                // Generation progress: decides whether "no start here" is a real negative or just
                // "not generated yet". Saved as a string by ChunkSerializer.java:289.
                new FieldSelector(StringTag.TYPE, "Status"),
                new FieldSelector("structures", CompoundTag.TYPE, "starts"));
        NbtIo.parse(input, fields, NbtAccounter.unlimitedHeap());
        return fields.getResult() instanceof CompoundTag tag ? tag : null;
    }

    static StartsRead readOutlines(
            DataInput input,
            int targetDataVersion,
            int chunkX,
            int chunkZ) throws IOException {
        CompoundTag partial = readPartial(input);
        if (partial == null) {
            // Not a named compound tag: the stream is corrupt or belongs to something else. The
            // scanner counts this instead of silently reporting "no structures".
            throw new IOException("Chunk data is not a compound NBT tag");
        }
        if (ChunkStorage.getVersion(partial) != targetDataVersion) {
            // Only the running game version's layout is understood; an older or newer chunk would
            // need datafixing, which this read path does not do. Counted, not silently empty.
            return new StartsRead(List.of(), SkipReason.UNSUPPORTED_DATA_VERSION, GenerationStage.UNKNOWN);
        }
        if (!matchesChunk(partial, chunkX, chunkZ)) {
            return new StartsRead(List.of(), SkipReason.IDENTITY_MISMATCH, GenerationStage.UNKNOWN);
        }
        return new StartsRead(
                parseStarts(partial, chunkX, chunkZ), SkipReason.NONE, generationStage(partial));
    }

    /** Reads the saved {@code Status}; see {@link GenerationStage} for why it is not a boolean. */
    static GenerationStage generationStage(CompoundTag chunkTag) {
        // NBT string tag id is 8; the same numeric style as matchesChunk's 3 (int) / 10 (compound).
        if (!chunkTag.contains("Status", 8)) {
            return GenerationStage.UNKNOWN;
        }
        String status = chunkTag.getString("Status");
        if (status.isEmpty()) {
            return GenerationStage.UNKNOWN;
        }
        ResourceLocation id = ResourceLocation.tryParse(status);
        if (id == null || !ResourceLocation.DEFAULT_NAMESPACE.equals(id.getNamespace())) {
            return GenerationStage.UNKNOWN;
        }
        if ("empty".equals(id.getPath())) {
            return GenerationStage.BEFORE_STRUCTURE_STARTS;
        }
        return AFTER_STRUCTURE_STARTS.contains(id.getPath())
                ? GenerationStage.AT_OR_AFTER_STRUCTURE_STARTS
                : GenerationStage.UNKNOWN;
    }

    /**
     * True when the chunk's root {@code xPos}/{@code zPos} match the requested chunk. Both
     * coordinates are mandatory: a chunk without them cannot be trusted to be the requested one.
     */
    static boolean matchesChunk(CompoundTag chunkTag, int chunkX, int chunkZ) {
        return chunkTag.contains("xPos", 3)
                && chunkTag.contains("zPos", 3)
                && chunkTag.getInt("xPos") == chunkX
                && chunkTag.getInt("zPos") == chunkZ;
    }

    /**
     * Reads root {@code structures.starts}, the current chunk format's only location. The saved start
     * is keyed by the chunk it lives in, which is the chunk this tag was read for.
     */
    static List<StructureOutline> parseStarts(CompoundTag chunkTag, int chunkX, int chunkZ) {
        CompoundTag starts = null;
        if (chunkTag.contains("structures", 10)) {
            CompoundTag structures = chunkTag.getCompound("structures");
            if (structures.contains("starts", 10)) {
                starts = structures.getCompound("starts");
            }
        }
        if (starts == null) {
            return List.of();
        }

        List<StructureOutline> outlines = new ArrayList<>();
        for (String key : starts.getAllKeys()) {
            ResourceLocation id = ResourceLocation.tryParse(key);
            if (id == null || !starts.contains(key, 10)) {
                continue;
            }
            CompoundTag start = starts.getCompound(key);
            if (start.isEmpty() || "INVALID".equals(start.getString("id"))) {
                continue;
            }
            List<OutlineBox> pieces = readPieces(start);
            if (!pieces.isEmpty()) {
                outlines.add(StructureOutline.of(new StructureKey(id, chunkX, chunkZ), pieces));
            }
        }
        return List.copyOf(outlines);
    }

    private static List<OutlineBox> readPieces(CompoundTag start) {
        ListTag children = start.getList("Children", 10);
        List<OutlineBox> pieces = new ArrayList<>();
        for (int i = 0; i < children.size(); i++) {
            int[] bounds = children.getCompound(i).getIntArray("BB");
            if (bounds.length != 6
                    || bounds[0] > bounds[3]
                    || bounds[1] > bounds[4]
                    || bounds[2] > bounds[5]) {
                continue;
            }
            try {
                pieces.add(new OutlineBox(
                        bounds[0], bounds[1], bounds[2],
                        bounds[3], bounds[4], bounds[5]));
            } catch (IllegalArgumentException outsideWorld) {
                // A piece outside the world border cannot come from a saved start; skip it instead
                // of failing the whole chunk.
            }
        }
        return pieces;
    }
}
