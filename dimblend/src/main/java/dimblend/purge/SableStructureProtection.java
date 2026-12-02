package dimblend.purge;

import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.LongPredicate;
import javax.annotation.Nullable;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;

/**
 * Read/write facade over {@link SableStructureProtectionData} for the purge path.
 *
 * <p>A {@link View} is one scan's immutable copy of the protected members and regions: the
 * purge decision asks it up to a few hundred times and must never touch the data storage per
 * question. {@code View#storedStructure} memoises the stored-tag bogey count within one sweep, since
 * a sweep inspects many entries of the same component.
 *
 * <p>Deliberately free of Sable implementation types, so {@code RegionPurgeController} can take a
 * region snapshot on every scan even when only the Sable companion is loaded.
 */
public final class SableStructureProtection {
    private SableStructureProtection() {
    }

    public static SableStructureProtectionData data(ServerLevel level) {
        return SableStructureProtectionData.get(level);
    }

    /** Snapshot for one purge action or holding sweep. */
    public static View view(ServerLevel level) {
        SableStructureProtectionData data = data(level);
        return new View(regionsSnapshot(level), data.membersSnapshot());
    }

    /** Region coverage snapshot shared by live and disk records, outside the plot grid. */
    static LongPredicate regionsSnapshot(ServerLevel level) {
        LongPredicate coverage = data(level).regionsSnapshot();
        return key -> coverage.test(key) && !RegionPurgeController.inSablePlotGrid(level, key);
    }

    /** True when this UUID belongs to a protected structure; used by the unticket guard. */
    public static boolean protectsMember(ServerLevel level, @Nullable UUID id) {
        return id != null && data(level).protectsMember(id);
    }

    /**
     * Removes region keys that belong to Sable's plot grid: those regions hold sub-level plot
     * chunks, not terrain, and the purge already protects them unconditionally.
     */
    static void prunePlotGridRegions(LongSet regions, LongPredicate inPlotGrid) {
        LongIterator iterator = regions.iterator();
        while (iterator.hasNext()) {
            if (inPlotGrid.test(iterator.nextLong())) {
                iterator.remove();
            }
        }
    }

    /** One purge action's or sweep's snapshot of the protection set. */
    public static final class View {
        private final LongPredicate regions;
        private final Set<UUID> members;
        private final Map<UUID, Boolean> storedStructureCache = new HashMap<>();

        View(LongPredicate regions, Set<UUID> members) {
            this.regions = regions;
            this.members = members;
        }

        public boolean protectsMember(@Nullable UUID id) {
            return id != null && this.members.contains(id);
        }

        public boolean protectsRegion(long key) {
            return this.regions.test(key);
        }

        /** Stored-tag check with a per-view memo; {@code fullTag} is already in memory. */
        public boolean storedStructure(UUID id, CompoundTag fullTag) {
            Boolean cached = this.storedStructureCache.get(id);
            if (cached != null) {
                return cached;
            }
            boolean protectedStructure = SableStructureProtectionRules.isProtectedStructure(fullTag);
            this.storedStructureCache.put(id, protectedStructure);
            return protectedStructure;
        }
    }
}
