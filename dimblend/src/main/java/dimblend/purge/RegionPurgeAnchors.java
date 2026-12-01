package dimblend.purge;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * Last known chunk X of every player who has been in the rotating dimension, saved with that
 * dimension ({@code data/dimblend_purge_anchors.dat}). Region purge keeps a window around each
 * entry, so a player who logs out, dies elsewhere or walks through a portal finds their spot
 * intact when they come back, across server restarts. Expiry is opt-in. Server thread only.
 */
public final class RegionPurgeAnchors extends SavedData {
    private static final String FILE_ID = "dimblend_purge_anchors";
    private static final String ANCHORS_TAG = "anchors";
    private static final String UUID_TAG = "id";
    private static final String CHUNK_X_TAG = "chunkX";
    private static final String LAST_SEEN_TAG = "lastSeenMillis";
    private static final long MILLIS_PER_DAY = 86_400_000L;
    private static final SavedData.Factory<RegionPurgeAnchors> FACTORY =
            new SavedData.Factory<>(RegionPurgeAnchors::new, RegionPurgeAnchors::load, null);

    private record Anchor(int chunkX, long lastSeenMillis) {
    }

    private final Map<UUID, Anchor> byPlayer = new HashMap<>();

    public static RegionPurgeAnchors get(ServerLevel rotating) {
        return rotating.getDataStorage().computeIfAbsent(FACTORY, FILE_ID);
    }

    public void record(UUID player, int chunkX) {
        this.record(player, chunkX, System.currentTimeMillis());
    }

    void record(UUID player, int chunkX, long nowMillis) {
        Anchor anchor = new Anchor(chunkX, nowMillis);
        if (!anchor.equals(this.byPlayer.put(player, anchor))) {
            this.setDirty();
        }
    }

    void refreshExisting(UUID player, long nowMillis) {
        Anchor anchor = this.byPlayer.get(player);
        if (anchor != null) {
            this.record(player, anchor.chunkX(), nowMillis);
        }
    }

    void expireOffline(int expiryDays, long nowMillis, Set<UUID> online) {
        if (expiryDays > 0) {
            long cutoff = nowMillis - expiryDays * MILLIS_PER_DAY;
            if (this.byPlayer.entrySet().removeIf(entry ->
                    entry.getValue().lastSeenMillis() <= cutoff && !online.contains(entry.getKey()))) {
                this.setDirty();
            }
        }
    }

    public int size() {
        return this.byPlayer.size();
    }

    public int[] chunkXs() {
        return this.byPlayer.values().stream().mapToInt(Anchor::chunkX).toArray();
    }

    int[] offlineChunkXs(Set<UUID> online) {
        return this.byPlayer.entrySet().stream()
                .filter(entry -> !online.contains(entry.getKey()))
                .mapToInt(entry -> entry.getValue().chunkX())
                .toArray();
    }

    private static RegionPurgeAnchors load(CompoundTag tag, HolderLookup.Provider registries) {
        return load(tag, System.currentTimeMillis());
    }

    static RegionPurgeAnchors load(CompoundTag tag, long nowMillis) {
        RegionPurgeAnchors anchors = new RegionPurgeAnchors();
        ListTag list = tag.getList(ANCHORS_TAG, Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag entry = list.getCompound(i);
            if (entry.hasUUID(UUID_TAG)) {
                boolean timestamped = entry.contains(LAST_SEEN_TAG, Tag.TAG_LONG);
                long lastSeen = timestamped ? entry.getLong(LAST_SEEN_TAG) : nowMillis;
                anchors.byPlayer.put(entry.getUUID(UUID_TAG), new Anchor(entry.getInt(CHUNK_X_TAG), lastSeen));
                if (!timestamped) {
                    anchors.setDirty();
                }
            }
        }
        return anchors;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (Map.Entry<UUID, Anchor> anchor : this.byPlayer.entrySet()) {
            CompoundTag entry = new CompoundTag();
            entry.putUUID(UUID_TAG, anchor.getKey());
            entry.putInt(CHUNK_X_TAG, anchor.getValue().chunkX());
            entry.putLong(LAST_SEEN_TAG, anchor.getValue().lastSeenMillis());
            list.add(entry);
        }
        tag.put(ANCHORS_TAG, list);
        return tag;
    }
}
