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
 * Last known chunk X of players tied to the rotating dimension, saved with that dimension
 * ({@code data/dimblend_purge_anchors.dat}).
 *
 * <p>Anchors have two roles distinguished by {@code inRotating}:
 * <ul>
 *   <li><b>In-rotating / offline-logout anchors ({@code inRotating = true})</b>: live position
 *       while inside the rotating dimension and the pinned spot when a player logs out (or crashes)
 *       there. While the player stays offline, both terrain ({@code .mca}) and Sable holding
 *       entries within the keep window are permanently protected — even if
 *       {@code offlineAnchorExpiryDays > 0} and even if the player never returns — until they log
 *       back in and leave the region.</li>
 *   <li><b>Temporary departure anchors ({@code inRotating = false})</b>: recorded when an online
 *       player steps into another dimension through a portal or teleport, keeping their return spot
 *       safe while they remain online. Logging out or respawning in another dimension removes the
 *       anchor immediately; any leftover entry after an unclean crash remains subject to
 *       {@code offlineAnchorExpiryDays}.</li>
 * </ul>
 *
 * <p>Server thread only.
 */
public final class RegionPurgeAnchors extends SavedData {
    private static final String FILE_ID = "dimblend_purge_anchors";
    private static final String ANCHORS_TAG = "anchors";
    private static final String UUID_TAG = "id";
    private static final String CHUNK_X_TAG = "chunkX";
    private static final String LAST_SEEN_TAG = "lastSeenMillis";
    /**
     * Optional NBT flag recording whether the player's last known state was inside the rotating
     * dimension. Absent in legacy saves and defaults to {@code true} so offline players from before
     * this field existed remain protected.
     */
    private static final String IN_ROTATING_TAG = "inRotating";
    private static final long MILLIS_PER_DAY = 86_400_000L;
    private static final SavedData.Factory<RegionPurgeAnchors> FACTORY =
            new SavedData.Factory<>(RegionPurgeAnchors::new, RegionPurgeAnchors::load, null);

    private record Anchor(int chunkX, long lastSeenMillis, boolean inRotating) {
    }

    private final Map<UUID, Anchor> byPlayer = new HashMap<>();

    public static RegionPurgeAnchors get(ServerLevel rotating) {
        return rotating.getDataStorage().computeIfAbsent(FACTORY, FILE_ID);
    }

    public void record(UUID player, int chunkX) {
        this.record(player, chunkX, System.currentTimeMillis());
    }

    void record(UUID player, int chunkX, long nowMillis) {
        this.put(player, chunkX, nowMillis, true);
    }

    /** Pins a player's rotating-dimension logout spot with permanent offline protection. */
    void recordOfflineLogout(UUID player, int chunkX, long nowMillis) {
        this.put(player, chunkX, nowMillis, true);
    }

    /**
     * Fallback when logout projection temporarily cannot resolve a world chunk X: keeps the last
     * known world chunk X and ensures it stays marked as a protected in-rotating anchor.
     */
    void markOfflineProtectedIfPresent(UUID player, long nowMillis) {
        Anchor anchor = this.byPlayer.get(player);
        if (anchor != null) {
            this.put(player, anchor.chunkX(), nowMillis, true);
        }
    }

    /** Records a temporary departure anchor when an online player leaves for another dimension. */
    void recordDeparture(UUID player, int chunkX, long nowMillis) {
        this.put(player, chunkX, nowMillis, false);
    }

    /** Fallback when departure projection cannot resolve a world chunk X: demotes existing anchor. */
    void markDepartureIfPresent(UUID player, long nowMillis) {
        Anchor anchor = this.byPlayer.get(player);
        if (anchor != null) {
            this.put(player, anchor.chunkX(), nowMillis, false);
        }
    }

    boolean remove(UUID player) {
        if (this.byPlayer.remove(player) != null) {
            this.setDirty();
            return true;
        }
        return false;
    }

    void refreshExisting(UUID player, long nowMillis) {
        Anchor anchor = this.byPlayer.get(player);
        if (anchor != null) {
            this.put(player, anchor.chunkX(), nowMillis, anchor.inRotating());
        }
    }

    private void put(UUID player, int chunkX, long nowMillis, boolean inRotating) {
        Anchor anchor = new Anchor(chunkX, nowMillis, inRotating);
        if (!anchor.equals(this.byPlayer.put(player, anchor))) {
            this.setDirty();
        }
    }

    /**
     * Expires stale offline non-rotating departure anchors when {@code expiryDays > 0}. Anchors
     * with {@code inRotating == true} (players who logged out in the rotating dimension) never
     * expire regardless of {@code expiryDays}.
     */
    void expireOffline(int expiryDays, long nowMillis, Set<UUID> online) {
        if (expiryDays > 0) {
            long cutoff = nowMillis - expiryDays * MILLIS_PER_DAY;
            if (this.byPlayer.entrySet().removeIf(entry ->
                    !entry.getValue().inRotating()
                            && entry.getValue().lastSeenMillis() <= cutoff
                            && !online.contains(entry.getKey()))) {
                this.setDirty();
            }
        }
    }

    public int size() {
        return this.byPlayer.size();
    }

    boolean contains(UUID player) {
        return this.byPlayer.containsKey(player);
    }

    boolean isInRotating(UUID player) {
        Anchor anchor = this.byPlayer.get(player);
        return anchor != null && anchor.inRotating();
    }

    public int[] chunkXs() {
        return this.byPlayer.values().stream().mapToInt(Anchor::chunkX).toArray();
    }

    /** Offline players whose last known location was inside the rotating dimension (protected). */
    int[] offlineProtectedChunkXs(Set<UUID> online) {
        return this.byPlayer.entrySet().stream()
                .filter(entry -> !online.contains(entry.getKey()) && entry.getValue().inRotating())
                .mapToInt(entry -> entry.getValue().chunkX())
                .toArray();
    }

    /** Offline players with only a non-rotating departure anchor (not logout-protected). */
    int[] offlineAbandonableChunkXs(Set<UUID> online) {
        return this.byPlayer.entrySet().stream()
                .filter(entry -> !online.contains(entry.getKey()) && !entry.getValue().inRotating())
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
                boolean hasInRotating = entry.contains(IN_ROTATING_TAG, Tag.TAG_BYTE);
                boolean inRotating = !hasInRotating || entry.getBoolean(IN_ROTATING_TAG);
                anchors.byPlayer.put(entry.getUUID(UUID_TAG),
                        new Anchor(entry.getInt(CHUNK_X_TAG), lastSeen, inRotating));
                if (!timestamped || !hasInRotating) {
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
            entry.putBoolean(IN_ROTATING_TAG, anchor.getValue().inRotating());
            list.add(entry);
        }
        tag.put(ANCHORS_TAG, list);
        return tag;
    }
}
