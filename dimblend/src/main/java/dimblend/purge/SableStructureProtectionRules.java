package dimblend.purge;

import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/**
 * Pure policy for "a Sable structure with enough physics bogeys is permanent".
 *
 * <p>Three independent facts:
 * <ul>
 *   <li>the threshold itself — {@value #MIN_STRUCTURE_PHYSICS_BOGEYS} unremoved physics
 *       bogeys, enabled or not, counting both {@code W} and {@code I} plot blocks;</li>
 *   <li>counting those bogeys in a <b>stored</b> sub-level tag: {@code plot.chunks[*].block_entities}
 *       carries plain vanilla block-entity NBT including {@code id}, so an unloaded or legacy
 *       structure can be recognised without ever touching a chunk (<b>never</b> call
 *       {@code getChunk}/{@code getBlockState} for this);</li>
 *   <li>the regions one member covers: its {@code pose.position} region plus every region its
 *       horizontal {@code boundingBox()} intersects.</li>
 * </ul>
 *
 * <p>No world, level or registry access, so the whole policy is unit-testable.
 */
public final class SableStructureProtectionRules {
    /** Unremoved physics bogeys at or above this make a Sable structure a permanent protected root. */
    public static final int MIN_STRUCTURE_PHYSICS_BOGEYS = 4;

    /** Simurail's physics bogey block-entity id, as it appears in stored block-entity NBT. */
    public static final String PHYSICS_BOGEY_ID = "simurail:physics_bogey";

    /** Larger horizontal projections use a rectangle instead of one allocation per region. */
    static final int MAX_REGIONS_PER_MEMBER = 256;

    record RegionRectangle(int minX, int maxX, int minZ, int maxZ) {
        boolean contains(long key) {
            int x = RegionPurgePlanner.keyX(key);
            int z = RegionPurgePlanner.keyZ(key);
            return x >= minX && x <= maxX && z >= minZ && z <= maxZ;
        }
    }

    private static final String TAG_PLOT = "plot";
    private static final String TAG_CHUNKS = "chunks";
    private static final String TAG_BLOCK_ENTITIES = "block_entities";
    private static final String TAG_ID = "id";

    private SableStructureProtectionRules() {
    }

    /** True when a live (or stored) structure carries the protected bogey count. */
    public static boolean isProtectedRoot(int physicsBogeys) {
        return physicsBogeys >= MIN_STRUCTURE_PHYSICS_BOGEYS;
    }

    /**
     * Counts {@code simurail:physics_bogeys} block entities in one stored sub-level tag, stopping
     * at {@code cap}. Only {@code plot.chunks}/{@code block_entities}/{@code id} are read: the tag
     * is already in memory, no chunk is loaded and no block state is queried.
     */
    public static int countPhysicsBogeys(CompoundTag fullTag, int cap) {
        if (fullTag == null || cap <= 0 || !fullTag.contains(TAG_PLOT, Tag.TAG_COMPOUND)) {
            return 0;
        }
        CompoundTag plot = fullTag.getCompound(TAG_PLOT);
        if (!plot.contains(TAG_CHUNKS, Tag.TAG_COMPOUND)) {
            return 0;
        }
        CompoundTag chunks = plot.getCompound(TAG_CHUNKS);
        int count = 0;
        for (String key : chunks.getAllKeys()) {
            CompoundTag chunk = chunks.getCompound(key);
            ListTag blockEntities = chunk.getList(TAG_BLOCK_ENTITIES, Tag.TAG_COMPOUND);
            for (int i = 0; i < blockEntities.size(); i++) {
                if (PHYSICS_BOGEY_ID.equals(blockEntities.getCompound(i).getString(TAG_ID))) {
                    if (++count >= cap) {
                        return count;
                    }
                }
            }
        }
        return count;
    }

    /** UUIDs saved by the Simurail connection actors, excluding Sable's loading dependencies. */
    static Set<UUID> storedConnections(CompoundTag fullTag) {
        Set<UUID> connections = new LinkedHashSet<>();
        CompoundTag chunks = fullTag.getCompound(TAG_PLOT).getCompound(TAG_CHUNKS);
        for (String key : chunks.getAllKeys()) {
            ListTag entities = chunks.getCompound(key).getList(TAG_BLOCK_ENTITIES, Tag.TAG_COMPOUND);
            for (int i = 0; i < entities.size(); i++) {
                addStoredConnections(connections, entities.getCompound(i));
            }
        }
        return connections;
    }

    static void addStoredConnections(Set<UUID> connections, CompoundTag entity) {
        switch (entity.getString(TAG_ID)) {
            case "simurail:coupler" -> addConnection(connections, entity, "partner_id");
            case PHYSICS_BOGEY_ID -> {
                addConnection(connections, entity, "connection_front_id");
                addConnection(connections, entity, "connection_back_id");
            }
            default -> { }
        }
    }

    private static void addConnection(Set<UUID> connections, CompoundTag entity, String key) {
        if (entity.hasUUID(key)) {
            connections.add(entity.getUUID(key));
        }
    }

    /** True when a stored sub-level tag already holds the protected bogey count. */
    public static boolean isProtectedStructure(CompoundTag fullTag) {
        return countPhysicsBogeys(fullTag, MIN_STRUCTURE_PHYSICS_BOGEYS) >= MIN_STRUCTURE_PHYSICS_BOGEYS;
    }

    /**
     * Component-atomic keep decision. A whole coupled component is kept when any member is already
     * recorded, any member's pose region is already recorded, or any stored member tag still holds
     * the protected bogey count (that last case also records the structure on the spot).
     */
    public static boolean keepWholeComponent(
            boolean anyMemberProtected,
            boolean anyPoseRegionProtected,
            boolean anyStoredStructure) {
        return anyMemberProtected || anyPoseRegionProtected || anyStoredStructure;
    }

    /**
     * Adds the region holding {@code (poseX, poseZ)} and every region the horizontal box
     * {@code [minX..maxX] x [minZ..maxZ]} intersects to {@code out}.
     *
     * @return true when at least one region was added
     */
    static boolean addCoveredRegions(LongSet out, Collection<RegionRectangle> rectangles, double poseX, double poseZ,
            double minX, double minZ, double maxX, double maxZ) {
        if (out == null || !isFinite(poseX) || !isFinite(poseZ)
                || Math.abs(poseX) > Integer.MAX_VALUE || Math.abs(poseZ) > Integer.MAX_VALUE) {
            return false;
        }
        boolean added = out.add(SableRegionPurgeMath.poseRegionKey(poseX, poseZ));
        if (!isFinite(minX) || !isFinite(minZ) || !isFinite(maxX) || !isFinite(maxZ)
                || Math.abs(minX) > Integer.MAX_VALUE || Math.abs(maxX) > Integer.MAX_VALUE
                || Math.abs(minZ) > Integer.MAX_VALUE || Math.abs(maxZ) > Integer.MAX_VALUE) {
            return added;
        }
        int minRegionX = SableRegionPurgeMath.regionCoordOfBlock(Math.min(minX, maxX));
        int maxRegionX = SableRegionPurgeMath.regionCoordOfBlock(Math.max(minX, maxX));
        int minRegionZ = SableRegionPurgeMath.regionCoordOfBlock(Math.min(minZ, maxZ));
        int maxRegionZ = SableRegionPurgeMath.regionCoordOfBlock(Math.max(minZ, maxZ));
        long regionCount = ((long) maxRegionX - minRegionX + 1L) * ((long) maxRegionZ - minRegionZ + 1L);
        if (regionCount > MAX_REGIONS_PER_MEMBER) {
            return rectangles.add(new RegionRectangle(minRegionX, maxRegionX, minRegionZ, maxRegionZ)) || added;
        }
        for (int regionX = minRegionX; regionX <= maxRegionX; regionX++) {
            for (int regionZ = minRegionZ; regionZ <= maxRegionZ; regionZ++) {
                added |= out.add(RegionPurgePlanner.key(regionX, regionZ));
            }
        }
        return added;
    }

    private static boolean isFinite(double value) {
        return Double.isFinite(value);
    }
}
