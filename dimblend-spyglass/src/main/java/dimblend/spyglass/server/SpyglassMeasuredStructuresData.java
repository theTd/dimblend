package dimblend.spyglass.server;

import dimblend.api.SpyglassMapMarks;
import dimblend.spyglass.structure.StructureKey;
import dimblend.spyglass.structure.StructureOutline;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * Per-dimension persistent record of every structure outline the spyglass has delivered to any
 * player in this world. Shared by all players and by the magic map (through
 * {@link SpyglassMapMarks}): a structure measured by one player shows up as a white banner on
 * everyone's magic map of that dimension.
 *
 * <p>Entries are keyed by {@link StructureKey} (structure id + start chunk). A predicted outline
 * ({@code ?}) may be upgraded in place by a real one ({@code !}) at the same key; a real outline
 * is never downgraded by a later prediction.
 */
public final class SpyglassMeasuredStructuresData extends SavedData {

    public static final String FILE_ID = "dimblend_spyglass_measured";

    private static final String TAG_STRUCTURES = "structures";
    private static final String TAG_ID = "id";
    private static final String TAG_CHUNK_X = "chunkX";
    private static final String TAG_CHUNK_Z = "chunkZ";
    private static final String TAG_CENTER_X = "centerX";
    private static final String TAG_CENTER_Z = "centerZ";
    private static final String TAG_PREDICTED = "predicted";

    private static final SavedData.Factory<SpyglassMeasuredStructuresData> FACTORY =
            new SavedData.Factory<>(SpyglassMeasuredStructuresData::new, SpyglassMeasuredStructuresData::load, null);

    /** One measured structure: identity, outline-center coordinates and whether it was predicted. */
    public record MeasuredStructure(StructureKey key, double centerX, double centerZ, boolean predicted) {
        public MeasuredStructure {
            Objects.requireNonNull(key, "key");
            if (!Double.isFinite(centerX) || !Double.isFinite(centerZ)) {
                throw new IllegalArgumentException("Non-finite structure center");
            }
        }

        public int blockX() {
            return (int) Math.floor(centerX);
        }

        public int blockZ() {
            return (int) Math.floor(centerZ);
        }
    }

    private final Map<StructureKey, MeasuredStructure> structures = new LinkedHashMap<>();

    SpyglassMeasuredStructuresData() {
    }

    public static SpyglassMeasuredStructuresData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(FACTORY, FILE_ID);
    }

    /** Records every outline delivered in one accepted snapshot; marks dirty only on change. */
    public int record(List<StructureOutline> outlines) {
        if (outlines == null || outlines.isEmpty()) {
            return 0;
        }
        int changed = 0;
        for (StructureOutline outline : outlines) {
            if (outline == null) {
                continue;
            }
            MeasuredStructure incoming = new MeasuredStructure(
                    outline.key(),
                    outline.bounds().centerX(),
                    outline.bounds().centerZ(),
                    outline.predicted());
            if (upsert(incoming)) {
                changed++;
            }
        }
        return changed;
    }

    /**
     * Adds or updates one entry. Returns {@code true} when the stored state changed (and marks
     * this SavedData dirty). A real entry is kept against a predicted one for the same key.
     */
    public boolean upsert(MeasuredStructure incoming) {
        if (incoming == null) {
            return false;
        }
        MeasuredStructure existing = structures.get(incoming.key());
        if (existing == null) {
            structures.put(incoming.key(), incoming);
            setDirty();
            return true;
        }
        if (!existing.predicted() && incoming.predicted()) {
            return false;
        }
        if (existing.equals(incoming)) {
            return false;
        }
        structures.put(incoming.key(), incoming);
        setDirty();
        return true;
    }

    public int size() {
        return structures.size();
    }

    public List<MeasuredStructure> entries() {
        return List.copyOf(structures.values());
    }

    /**
     * Markers whose outline-center block lies inside the inclusive block box. The marker id is
     * derived only from the structure key, so it stays stable across reloads and upgrades.
     */
    public List<SpyglassMapMarks.Marker> queryMarkers(int minX, int maxX, int minZ, int maxZ) {
        if (minX > maxX || minZ > maxZ || structures.isEmpty()) {
            return List.of();
        }
        List<SpyglassMapMarks.Marker> markers = new ArrayList<>();
        for (MeasuredStructure entry : structures.values()) {
            int blockX = entry.blockX();
            int blockZ = entry.blockZ();
            if (blockX < minX || blockX > maxX || blockZ < minZ || blockZ > maxZ) {
                continue;
            }
            markers.add(new SpyglassMapMarks.Marker(markerId(entry.key()), blockX, blockZ, entry.predicted()));
        }
        return markers;
    }

    public static String markerId(StructureKey key) {
        return key.id() + "@" + key.startChunkX() + "," + key.startChunkZ();
    }

    // ------------------------------------------------------------------ serialization

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (MeasuredStructure entry : structures.values()) {
            CompoundTag item = new CompoundTag();
            item.putString(TAG_ID, entry.key().id().toString());
            item.putInt(TAG_CHUNK_X, entry.key().startChunkX());
            item.putInt(TAG_CHUNK_Z, entry.key().startChunkZ());
            item.putDouble(TAG_CENTER_X, entry.centerX());
            item.putDouble(TAG_CENTER_Z, entry.centerZ());
            item.putBoolean(TAG_PREDICTED, entry.predicted());
            list.add(item);
        }
        tag.put(TAG_STRUCTURES, list);
        return tag;
    }

    public static SpyglassMeasuredStructuresData load(CompoundTag tag, HolderLookup.Provider registries) {
        SpyglassMeasuredStructuresData data = new SpyglassMeasuredStructuresData();
        if (tag == null) {
            return data;
        }
        ListTag list = tag.getList(TAG_STRUCTURES, Tag.TAG_COMPOUND);
        for (int index = 0; index < list.size(); index++) {
            CompoundTag item = list.getCompound(index);
            ResourceLocation id = ResourceLocation.tryParse(item.getString(TAG_ID));
            if (id == null) {
                continue;
            }
            double centerX = item.getDouble(TAG_CENTER_X);
            double centerZ = item.getDouble(TAG_CENTER_Z);
            if (!Double.isFinite(centerX) || !Double.isFinite(centerZ)) {
                continue;
            }
            try {
                StructureKey key = new StructureKey(id, item.getInt(TAG_CHUNK_X), item.getInt(TAG_CHUNK_Z));
                data.structures.put(key, new MeasuredStructure(key, centerX, centerZ, item.getBoolean(TAG_PREDICTED)));
            } catch (IllegalArgumentException malformed) {
                // Out-of-range chunk coordinates cannot come from a real start; skip the entry.
            }
        }
        return data;
    }
}