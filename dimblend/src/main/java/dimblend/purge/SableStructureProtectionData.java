package dimblend.purge;

import dimblend.purge.SableStructureProtectionRules.RegionRectangle;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.longs.LongSets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.LongPredicate;
import javax.annotation.Nullable;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * The persistent record of "this Sable structure must never be purged", stored in the
 * <b>rotating</b> level's own data storage as {@value #DATA_ID}.
 *
 * <p>One {@link ProtectedConsist} per protected root: the root UUID, the whole coupled closure
 * (coupler + bogey connections, never the bbox-only loading chain), the union of the regions every
 * member covers, the bogey count that triggered protection, and the game time of the last
 * verification. Region lookups use an indexed set of discrete regions and compact rectangles
 * for larger bounds.
 *
 * <p>Also holds the progressive {@code .slvlr} backfill cursor, so a legacy save converges to a
 * complete protection set over several scans instead of blocking one scan on a full storage walk.
 */
public final class SableStructureProtectionData extends SavedData {
    public static final String DATA_ID = "dimblend_sable_structure_protection";

    private static final int VERSION = 2;
    private static final String TAG_VERSION = "version";
    private static final String TAG_BACKFILL_CURSOR = "backfillCursor";
    private static final String TAG_CONSISTS = "consists";
    private static final String TAG_ROOT = "root";
    private static final String TAG_MEMBERS = "members";
    private static final String TAG_REGIONS = "regions";
    private static final String TAG_BOGEYS = "bogeys";
    private static final String TAG_VERIFIED = "lastVerifiedGameTime";

    private static final SavedData.Factory<SableStructureProtectionData> FACTORY =
            new SavedData.Factory<>(SableStructureProtectionData::new, SableStructureProtectionData::read);

    /** One protected structure: its root, the coupled closure and the regions they cover. */
    public record ProtectedConsist(
            UUID root,
            Set<UUID> members,
            LongSet regions,
            Set<RegionRectangle> rectangles,
            int bogeys,
            long lastVerifiedGameTime) {

        public ProtectedConsist {
            LinkedHashSet<UUID> allMembers = new LinkedHashSet<>(members);
            allMembers.add(root);
            members = Collections.unmodifiableSet(allMembers);
            regions = LongSets.unmodifiable(new LongOpenHashSet(regions));
            rectangles = Set.copyOf(rectangles);
        }

        /** Content equality, ignoring {@link #lastVerifiedGameTime()}: a re-verification is not a change. */
        public boolean sameContent(@Nullable ProtectedConsist other) {
            return other != null
                    && this.root.equals(other.root)
                    && this.members.equals(other.members)
                    && this.regions.equals(other.regions)
                    && this.rectangles.equals(other.rectangles)
                    && this.bogeys == other.bogeys;
        }
    }

    private final Map<UUID, ProtectedConsist> consists = new LinkedHashMap<>();
    private LongOpenHashSet regionIndex = new LongOpenHashSet();
    private Set<UUID> memberIndex = new LinkedHashSet<>();
    private Set<RegionRectangle> rectangleIndex = Set.of();
    private int backfillCursor;
    private boolean backfillComplete;
    private String backfillFiles = "";
    private final Map<UUID, StoredMember> backfillMembers = new LinkedHashMap<>();

    record StoredMember(UUID id, Set<UUID> links, LongSet regions, Set<RegionRectangle> rectangles, int bogeys) {
    }

    public static SavedData.Factory<SableStructureProtectionData> factory() {
        return FACTORY;
    }

    public static SableStructureProtectionData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(FACTORY, DATA_ID);
    }

    // ------------------------------------------------------------------------------------------
    // Queries
    // ------------------------------------------------------------------------------------------

    /** True when this UUID is a recorded protected root. */
    public boolean protectsRoot(@Nullable UUID id) {
        return id != null && this.consists.containsKey(id);
    }

    /** True when this UUID belongs to any protected structure (root included). */
    public boolean protectsMember(@Nullable UUID id) {
        return id != null && this.memberIndex.contains(id);
    }

    /** True when this terrain region must never be purged. */
    public boolean protectsRegion(long key) {
        return this.regionIndex.contains(key) || this.rectangleIndex.stream().anyMatch(box -> box.contains(key));
    }

    LongPredicate regionsSnapshot() {
        // Reindex replaces both collections instead of mutating a captured snapshot.
        LongSet regions = this.regionIndex;
        Set<RegionRectangle> rectangles = this.rectangleIndex;
        return key -> regions.contains(key) || rectangles.stream().anyMatch(box -> box.contains(key));
    }

    /** Copy of every protected member UUID, taken once per scan. */
    public Set<UUID> membersSnapshot() {
        return new LinkedHashSet<>(this.memberIndex);
    }

    /** Copy of every protected root UUID. */
    public Set<UUID> rootsSnapshot() {
        return new LinkedHashSet<>(this.consists.keySet());
    }

    @Nullable
    public ProtectedConsist consist(@Nullable UUID root) {
        return root == null ? null : this.consists.get(root);
    }

    public Collection<ProtectedConsist> consists() {
        return List.copyOf(this.consists.values());
    }

    public int consistCount() {
        return this.consists.size();
    }

    public int regionCount() {
        return this.regionIndex.size();
    }

    public int backfillCursor() {
        return this.backfillCursor;
    }

    boolean backfillComplete() {
        return this.backfillComplete;
    }

    void startBackfill(String files) {
        if (!this.backfillFiles.equals(files)) {
            this.backfillFiles = files;
            this.backfillMembers.clear();
            this.backfillCursor = 0;
            this.setDirty();
        }
    }

    void stageBackfill(Collection<StoredMember> members, int cursor) {
        for (StoredMember member : members) {
            this.backfillMembers.put(member.id(), member);
        }
        this.setBackfillCursor(cursor);
    }

    Collection<StoredMember> backfillMembers() {
        return this.backfillMembers.values();
    }

    void finishBackfill() {
        this.backfillComplete = true;
        this.backfillFiles = "";
        this.backfillMembers.clear();
        this.setBackfillCursor(0);
        this.setDirty();
    }

    // ------------------------------------------------------------------------------------------
    // Mutations
    // ------------------------------------------------------------------------------------------

    /**
     * Records (or refreshes) one protected structure.
     *
     * @return true when the stored content changed; only then is the data marked dirty, so a
     *         structure that is re-verified every 20 ticks does not dirty the save file
     */
    public boolean upsert(UUID root, Collection<UUID> members, LongSet regions, int bogeys, long gameTime) {
        return this.upsert(root, members, regions, Set.of(), bogeys, gameTime);
    }

    boolean upsert(UUID root, Collection<UUID> members, LongSet regions,
            Set<RegionRectangle> rectangles, int bogeys, long gameTime) {
        if (root == null || regions == null || (regions.isEmpty() && rectangles.isEmpty())) {
            return false;
        }
        ProtectedConsist next = new ProtectedConsist(root, members == null ? Set.of() : Set.copyOf(members),
                regions, rectangles, bogeys, gameTime);
        if (next.sameContent(this.consists.get(root))) {
            return false;
        }
        this.consists.put(root, next);
        this.reindex();
        this.setDirty();
        return true;
    }

    /** Drops one root's record (structure dismantled, removed, or fell below the threshold). */
    public boolean removeRoot(@Nullable UUID root) {
        if (root == null || this.consists.remove(root) == null) {
            return false;
        }
        this.reindex();
        this.setDirty();
        return true;
    }

    void removeStructure(UUID id) {
        if (this.backfillMembers.remove(id) != null) {
            this.setDirty();
        }
        this.removeRoot(id);
    }

    /** Advances the persisted backfill cursor; marks dirty only when it actually moved. */
    public boolean setBackfillCursor(int cursor) {
        if (this.backfillCursor == cursor) {
            return false;
        }
        this.backfillCursor = cursor;
        this.setDirty();
        return true;
    }

    // ------------------------------------------------------------------------------------------
    // Persistence
    // ------------------------------------------------------------------------------------------

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt(TAG_VERSION, VERSION);
        tag.putInt(TAG_BACKFILL_CURSOR, this.backfillCursor);
        tag.putBoolean("backfillComplete", this.backfillComplete);
        tag.putString("backfillFiles", this.backfillFiles);
        ListTag staged = new ListTag();
        for (StoredMember member : this.backfillMembers.values()) {
            staged.add(writeMember(member.id(), member.links(), member.regions(), member.rectangles(), member.bogeys()));
        }
        tag.put("backfillMembers", staged);
        ListTag saved = new ListTag();
        for (ProtectedConsist consist : this.consists.values()) {
            CompoundTag entry = writeMember(consist.root(), consist.members(), consist.regions(),
                    consist.rectangles(), consist.bogeys());
            entry.putLong(TAG_VERIFIED, consist.lastVerifiedGameTime());
            saved.add(entry);
        }
        tag.put(TAG_CONSISTS, saved);
        return tag;
    }

    private static CompoundTag writeMember(UUID root, Set<UUID> members, LongSet regions,
            Set<RegionRectangle> rectangles, int bogeys) {
        CompoundTag tag = new CompoundTag();
        tag.putUUID(TAG_ROOT, root);
        ListTag ids = new ListTag();
        for (UUID member : members) {
            ids.add(NbtUtils.createUUID(member));
        }
        tag.put(TAG_MEMBERS, ids);
        tag.putLongArray(TAG_REGIONS, regions.toLongArray());
        ListTag boxes = new ListTag();
        for (RegionRectangle box : rectangles) {
            boxes.add(new IntArrayTag(new int[]{box.minX(), box.maxX(), box.minZ(), box.maxZ()}));
        }
        tag.put("rectangles", boxes);
        tag.putInt(TAG_BOGEYS, bogeys);
        return tag;
    }

    private static StoredMember readMember(CompoundTag entry) {
        Set<UUID> members = new LinkedHashSet<>();
        for (Tag member : entry.getList(TAG_MEMBERS, Tag.TAG_INT_ARRAY)) {
            if (((IntArrayTag) member).getAsIntArray().length == 4) {
                members.add(NbtUtils.loadUUID(member));
            }
        }
        Set<RegionRectangle> rectangles = new LinkedHashSet<>();
        for (Tag rectangle : entry.getList("rectangles", Tag.TAG_INT_ARRAY)) {
            int[] bounds = ((IntArrayTag) rectangle).getAsIntArray();
            if (bounds.length == 4 && bounds[0] <= bounds[1] && bounds[2] <= bounds[3]) {
                rectangles.add(new RegionRectangle(bounds[0], bounds[1], bounds[2], bounds[3]));
            }
        }
        return new StoredMember(entry.getUUID(TAG_ROOT), members, new LongOpenHashSet(entry.getLongArray(TAG_REGIONS)),
                rectangles, entry.getInt(TAG_BOGEYS));
    }

    static SableStructureProtectionData read(CompoundTag tag, HolderLookup.Provider registries) {
        SableStructureProtectionData data = new SableStructureProtectionData();
        data.backfillCursor = tag.getInt(TAG_BACKFILL_CURSOR);
        data.backfillComplete = tag.getBoolean("backfillComplete");
        data.backfillFiles = tag.getString("backfillFiles");
        ListTag staged = tag.getList("backfillMembers", Tag.TAG_COMPOUND);
        for (int i = 0; i < staged.size(); i++) {
            CompoundTag entry = staged.getCompound(i);
            if (entry.hasUUID(TAG_ROOT)) {
                StoredMember member = readMember(entry);
                data.backfillMembers.put(member.id(), member);
            }
        }
        ListTag saved = tag.getList(TAG_CONSISTS, Tag.TAG_COMPOUND);
        for (int i = 0; i < saved.size(); i++) {
            CompoundTag entry = saved.getCompound(i);
            if (entry.hasUUID(TAG_ROOT)) {
                StoredMember member = readMember(entry);
                data.consists.put(member.id(), new ProtectedConsist(member.id(), member.links(), member.regions(),
                        member.rectangles(), member.bogeys(), entry.getLong(TAG_VERIFIED)));
            }
        }
        data.reindex();
        return data;
    }

    /** Rebuilds the flattened member/region indexes from the per-consist records. */
    private void reindex() {
        LongOpenHashSet regions = new LongOpenHashSet();
        Set<UUID> members = new LinkedHashSet<>();
        Set<RegionRectangle> rectangles = new LinkedHashSet<>();
        for (ProtectedConsist consist : this.consists.values()) {
            rectangles.addAll(consist.rectangles());
            regions.addAll(consist.regions());
            members.addAll(consist.members());
        }
        this.regionIndex = regions;
        this.rectangleIndex = rectangles;
        this.memberIndex = members;
    }

    /** Records in insertion order, for diagnostics and tests. */
    public List<UUID> rootList() {
        return new ArrayList<>(this.consists.keySet());
    }
}
