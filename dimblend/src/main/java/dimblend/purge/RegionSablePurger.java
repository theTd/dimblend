package dimblend.purge;

import com.mojang.logging.LogUtils;
import dev.ryanhcode.sable.api.SubLevelHelper;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelObserver;
import dev.ryanhcode.sable.api.sublevel.ticket.SubLevelLoadingTicket;
import dev.ryanhcode.sable.api.sublevel.ticket.SubLevelTicketInfo;
import dev.ryanhcode.sable.companion.SableCompanion;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.storage.HoldingSubLevel;
import dev.ryanhcode.sable.sublevel.storage.SubLevelOccupancySavedData;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import dev.ryanhcode.sable.sublevel.storage.SubLevelTicketsSavedData;
import dev.ryanhcode.sable.sublevel.storage.holding.GlobalSavedSubLevelPointer;
import dev.ryanhcode.sable.sublevel.storage.holding.SavedSubLevelPointer;
import dev.ryanhcode.sable.sublevel.storage.holding.SubLevelHoldingChunk;
import dev.ryanhcode.sable.sublevel.storage.holding.SubLevelHoldingChunkMap;
import dev.ryanhcode.sable.sublevel.storage.region.SubLevelRegionFile;
import dev.ryanhcode.sable.sublevel.storage.region.SubLevelStorageFile;
import dev.ryanhcode.sable.sublevel.storage.serialization.SubLevelData;
import dev.ryanhcode.sable.sublevel.storage.serialization.SubLevelSerializer;
import dev.ryanhcode.sable.sublevel.storage.serialization.SubLevelStorage;
import dev.ryanhcode.sable.sublevel.system.ticket.PhysicsChunkTicketManager;
import dev.ryanhcode.sable.sublevel.tracking_points.SubLevelTrackingPointSavedData;
import dev.ryanhcode.sable.sublevel.tracking_points.TrackingPoint;
import dimblend.api.NonCrewCarriages;
import dimblend.purge.SableStructureProtectionData.StoredMember;
import dimblend.purge.SableStructureProtectionRules.RegionRectangle;
import dimblend.api.purge.SableSubLevelsPurgedEvent;
import dimblend.mixin.DistanceManagerAccessor;
import dimblend.mixin.sable.ServerSubLevelContainerAccessor;
import dimblend.mixin.sable.SubLevelHoldingChunkAccessor;
import dimblend.mixin.sable.SubLevelHoldingChunkMapAccessor;
import dimblend.mixin.sable.SubLevelStorageAccessor;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import it.unimi.dsi.fastutil.objects.ObjectSet;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.Predicate;
import java.util.function.LongPredicate;
import javax.annotation.Nullable;
import net.minecraft.core.SectionPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.Ticket;
import net.minecraft.server.level.TicketType;
import net.minecraft.util.Mth;
import net.minecraft.util.SortedArraySet;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.storage.IOWorker;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.slf4j.Logger;

/**
 * Coordinates Sable sub-level lifecycle with rotating-dimension region purging.
 *
 * <p>Sable implementation types live here so {@link RegionPurgeController} remains loadable
 * with only the bundled Sable companion.
 */
final class RegionSablePurger implements SablePurgeBridge {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final double BOUNDING_BOX_MARGIN = 1.0D;
    private static final double PLAYER_SAFETY_MARGIN = 4.0D;
    /** Bound on Sable holding-region files opened per orphan sweep (each is a 32x32 chunk index). */
    private static final int MAX_ORPHAN_REGION_FILES_PER_SCAN = 4;
    /** Bound on sub-levels deleted by one orphan sweep; the rest wait for the next scan. */
    private static final int MAX_ORPHAN_PURGES_PER_SCAN = 16;
    /** Bound on live abandoned chains unticketed by one orphan sweep. */
    private static final int MAX_ORPHAN_UNTICKETS_PER_SCAN = 4;

    private final SableForceLoadIdleTracker idleTracker = new SableForceLoadIdleTracker();
    /** Rotates the bounded file scan so every eligible storage region is eventually inspected. */
    private int holdingRegionCursor;
    private static final Map<SubLevelContainer, Boolean> OBSERVED_CONTAINERS = new WeakHashMap<>();
    private static final int BACKFILL_HOLDING_CHUNKS_PER_SCAN = 32;

    private record HoldingCandidateChunk(SubLevelHoldingChunk chunk, boolean inMemory) {
    }

    record HoldingEntry(
            UUID uuid,
            SubLevelData data,
            @Nullable GlobalSavedSubLevelPointer pointer,
            SubLevelHoldingChunk chunk,
            boolean inMemory) {
        long poseRegionKey() {
            Vector3dc position = this.data.pose().position();
            return SableRegionPurgeMath.poseRegionKey(position.x(), position.z());
        }
    }

    record HoldingSweep(Set<HoldingEntry> entries, int abandonedCount) {
    }

    @Override
    public int releaseRemoteForceLoads(
            ServerLevel level,
            long nowTick,
            long idleTicks,
            SableTravelWindow travelWindow,
            LongPredicate inPlotGrid,
            PurgeAction action) {
        if (!(SubLevelContainer.getContainer(level) instanceof ServerSubLevelContainer container)) {
            this.idleTracker.clear();
            return 0;
        }
        ServerSubLevelContainerAccessor containerAcc = (ServerSubLevelContainerAccessor) container;
        Object2ObjectMap<ServerSubLevel, ObjectSet<SubLevelLoadingTicket<?>>> activeTickets =
                containerAcc.dimblend$getActiveTickets();
        if (activeTickets.isEmpty()) {
            this.idleTracker.clear();
            return 0;
        }

        Long2ObjectOpenHashMap<SortedArraySet<Ticket<?>>> vanillaTickets = vanillaTickets(level);
        Set<UUID> visitedIds = new HashSet<>();
        Map<UUID, Collection<ServerSubLevel>> chainsByRoot = new LinkedHashMap<>();
        List<UUID> eligibleRoots = new ArrayList<>();

        for (ServerSubLevel start : new ArrayList<>(activeTickets.keySet())) {
            if (!visitedIds.add(start.getUniqueId())) {
                continue;
            }
            Collection<ServerSubLevel> chain = SubLevelHelper.getLoadingDependencyChain(start);
            UUID root = canonicalRoot(chain, visitedIds);
            if (isChainEligibleForUnticket(level, chain, inPlotGrid, vanillaTickets, null, travelWindow)) {
                chainsByRoot.put(root, chain);
                eligibleRoots.add(root);
            }
        }

        List<UUID> readyRoots = this.idleTracker.update(eligibleRoots, nowTick, idleTicks);
        if (readyRoots.isEmpty()) {
            return 0;
        }

        int unticketedChains = 0;
        for (UUID root : readyRoots) {
            Collection<ServerSubLevel> chain = chainsByRoot.get(root);
            if (chain == null) {
                continue;
            }
            if (releaseChain(level, container, containerAcc, chain, inPlotGrid, null, travelWindow, action)) {
                unticketedChains++;
            }
        }
        return action.dryRun() ? 0 : unticketedChains;
    }

    @Override
    public boolean hasActiveSubLevel(ServerLevel level, int regionX, int regionZ) {
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) {
            return false;
        }
        long key = RegionPurgePlanner.key(regionX, regionZ);
        for (ServerSubLevel sub : container.getAllSubLevels()) {
            if (sub.isRemoved()) {
                continue;
            }
            Vector3dc pose = sub.logicalPose().position();
            var bounds = sub.boundingBox();
            if (SableRegionPurgeMath.poseRegionKey(pose.x(), pose.z()) == key
                    || (SableRegionPurgeMath.regionCoordOfBlock(bounds.minX()) <= regionX
                            && SableRegionPurgeMath.regionCoordOfBlock(bounds.maxX()) >= regionX
                            && SableRegionPurgeMath.regionCoordOfBlock(bounds.minZ()) <= regionZ
                            && SableRegionPurgeMath.regionCoordOfBlock(bounds.maxZ()) >= regionZ)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public int purgeRegion(
            ServerLevel level,
            int regionX,
            int regionZ,
            LongSet terrainRegionsRemaining,
            LongPredicate protectedRegion,
            PurgeAction action,
            @Nullable IOWorker entityWorker,
            @Nullable IOWorker poiWorker) {
        if (!(SubLevelContainer.getContainer(level) instanceof ServerSubLevelContainer container)) {
            return 0;
        }
        SubLevelHoldingChunkMap holdingMap = container.getHoldingChunkMap();
        if (holdingMap == null) {
            return 0;
        }
        ServerSubLevelContainerAccessor containerAcc = (ServerSubLevelContainerAccessor) container;
        SubLevelHoldingChunkMapAccessor mapAcc = (SubLevelHoldingChunkMapAccessor) holdingMap;
        SubLevelStorage storage = holdingMap.getStorage();
        SubLevelStorageAccessor storageAcc = (SubLevelStorageAccessor) storage;
        Path storageFolder = storage.getFolder();
        ensureStructureObserver(level, container);
        SableStructureProtection.View protection = SableStructureProtection.view(level);
        boolean recordProtection = !action.dryRun() && action.stillActive().getAsBoolean();

        Map<ChunkPos, HoldingCandidateChunk> candidateChunks = collectCandidateChunks(
                regionX, regionZ, mapAcc, storage, storageAcc, storageFolder);
        Set<HoldingCandidateChunk> modifiedChunks = new LinkedHashSet<>();
        Map<UUID, HoldingEntry> entriesByUuid = collectEntries(
                candidateChunks, storageAcc, storageFolder, regionX, regionZ, modifiedChunks, recordProtection);

        Set<HoldingEntry> toDelete = selectEntriesForPurge(
                entriesByUuid, id -> container.getSubLevel(id) != null || containerAcc.dimblend$getAllTickets().containsKey(id),
                regionX, regionZ, terrainRegionsRemaining, protectedRegion,
                protection);
        if (!action.permitsMutation(() -> {
            if (!toDelete.isEmpty()) {
                LOGGER.info("[purge][dry-run] would delete {} Sable sub-level(s) for r.{}.{}",
                        toDelete.size(), regionX, regionZ);
            }
        })) {
            return 0;
        }
        if (toDelete.isEmpty()) {
            if (modifiedChunks.isEmpty()) {
                pruneTargetEmptyFiles(storage, storageAcc, storageFolder, regionX, regionZ);
            } else {
                // 没有要删的 sable，只剪掉了目标 region 的悬挂指针：照样落盘，并清空随之变空的 .slvls。
                persistModifiedChunks(modifiedChunks, mapAcc, storage);
                LongOpenHashSet targetRegions = new LongOpenHashSet();
                targetRegions.add(RegionPurgePlanner.key(regionX, regionZ));
                flushAndPruneEmptyFiles(storage, storageAcc, storageFolder, targetRegions);
            }
            return 0;
        }

        Set<UUID> deletedUuids = deleteEntries(level, container, toDelete, entityWorker, poiWorker);
        // 目标 region 的 .slvlr/.slvls 可能因为删掉了邻区 holding chunk 里的最后一条而变空。
        pruneTargetEmptyFiles(storage, storageAcc, storageFolder, regionX, regionZ);
        if (!deletedUuids.isEmpty()) {
            NeoForge.EVENT_BUS.post(new SableSubLevelsPurgedEvent(level, regionX, regionZ, deletedUuids));
        }
        return deletedUuids.size();
    }

    /**
     * Deletes the given holding entries through the one safe path: drop the holding-map/pointer
     * entry, clear the plot occupancy bit and plot chunks, detarget tracking points, persist the
     * modified holding chunks and prune files that became empty. Shared by {@link #purgeRegion}
     * and {@link #sweepHoldingEntries}.
     */
    private static Set<UUID> deleteEntries(
            ServerLevel level,
            ServerSubLevelContainer container,
            Set<HoldingEntry> toDelete,
            @Nullable IOWorker entityWorker,
            @Nullable IOWorker poiWorker) {
        Set<UUID> deletedUuids = new LinkedHashSet<>();
        if (toDelete.isEmpty()) {
            return deletedUuids;
        }
        SubLevelHoldingChunkMap holdingMap = container.getHoldingChunkMap();
        if (holdingMap == null) {
            return deletedUuids;
        }
        ServerSubLevelContainerAccessor containerAcc = (ServerSubLevelContainerAccessor) container;
        SubLevelHoldingChunkMapAccessor mapAcc = (SubLevelHoldingChunkMapAccessor) holdingMap;
        SubLevelStorage storage = holdingMap.getStorage();
        SubLevelStorageAccessor storageAcc = (SubLevelStorageAccessor) storage;
        Path storageFolder = storage.getFolder();

        Set<HoldingCandidateChunk> modifiedChunks = new LinkedHashSet<>();
        LongOpenHashSet holdingRegions = new LongOpenHashSet();
        boolean occupancyDirty = false;
        boolean ticketsDirty = false;
        SubLevelTrackingPointSavedData tracking = SubLevelTrackingPointSavedData.getOrLoad(level);

        for (HoldingEntry entry : toDelete) {
            UUID uuid = entry.uuid();
            deletedUuids.add(uuid);
            ChunkPos holdingChunk = entry.chunk().getChunkPos();
            holdingRegions.add(RegionPurgePlanner.key(holdingChunk.getRegionX(), holdingChunk.getRegionZ()));

            mapAcc.dimblend$getAllHoldingSubLevels().remove(uuid);
            ((SubLevelHoldingChunkAccessor) entry.chunk()).dimblend$getLoadedHoldingSubLevelsMap().remove(uuid);

            GlobalSavedSubLevelPointer ptr = entry.pointer();
            if (ptr != null) {
                entry.chunk().getSubLevelPointers().remove(ptr.local());
                mapAcc.dimblend$getQueuedDeletion().remove(ptr);
                storage.attemptSaveSubLevel(ptr, null);
            }

            if (containerAcc.dimblend$getAllTickets().remove(uuid) != null) {
                ticketsDirty = true;
            }

            if (clearPlotStateAndChunks(level, container, entry.data(), entityWorker, poiWorker)) {
                occupancyDirty = true;
            }

            detargetTrackingPoints(tracking, entry, ptr);
            modifiedChunks.add(new HoldingCandidateChunk(entry.chunk(), entry.inMemory()));
        }

        persistModifiedChunks(modifiedChunks, mapAcc, storage);
        if (occupancyDirty) {
            SubLevelOccupancySavedData.getOrLoad(level).setDirty();
        }
        if (ticketsDirty) {
            SubLevelTicketsSavedData.getOrLoad(level).setDirty();
        }
        flushAndPruneEmptyFiles(storage, storageAcc, storageFolder, holdingRegions);
        return deletedUuids;
    }

    /**
     * Orphan sweep: sub-levels whose pose lies in a terrain region whose {@code r.X.Z.mca} is gone.
     *
     * <p>The ordinary {@link #purgeRegion} only runs for a region that is being deleted this scan,
     * so sub-levels left behind by purges from before this sweep existed (their {@code .mca} is
     * already gone, so they never enter the ready set) were unreachable. This pass finds them from
     * the other side: live abandoned chains first (unticket them so they unload), then the holding
     * map and, in a bounded rotation, the on-disk {@code .slvlr} files of holding regions whose
     * terrain is gone or which may hold abandoned chains. Selection is component-atomic and keeps
     * the unticket pass protections, then deletes through {@link #deleteEntries}.
     */
    @Override
    public int sweepHoldingEntries(
            ServerLevel level,
            LongSet terrainRegionsOnDisk,
            LongPredicate inPlotGrid,
            LongPredicate protectedRegion,
            SableAbandonment.Scan abandonment,
            PurgeAction action,
            @Nullable IOWorker entityWorker,
            @Nullable IOWorker poiWorker) {
        if (!(SubLevelContainer.getContainer(level) instanceof ServerSubLevelContainer container)) {
            return 0;
        }
        SubLevelHoldingChunkMap holdingMap = container.getHoldingChunkMap();
        if (holdingMap == null) {
            return 0;
        }
        ServerSubLevelContainerAccessor containerAcc = (ServerSubLevelContainerAccessor) container;
        SubLevelHoldingChunkMapAccessor mapAcc = (SubLevelHoldingChunkMapAccessor) holdingMap;
        SubLevelStorage storage = holdingMap.getStorage();
        SubLevelStorageAccessor storageAcc = (SubLevelStorageAccessor) storage;
        Path storageFolder = storage.getFolder();
        Map<UUID, SubLevelTicketInfo> allTickets = containerAcc.dimblend$getAllTickets();
        Long2ObjectOpenHashMap<SortedArraySet<Ticket<?>>> vanillaTickets = vanillaTickets(level);
        ensureStructureObserver(level, container);
        SableStructureProtection.View protection = SableStructureProtection.view(level);
        int unticketed = unticketOrphanChains(level, container, containerAcc, terrainRegionsOnDisk,
                inPlotGrid, vanillaTickets, action);

        Map<UUID, HoldingEntry> entriesByUuid = new LinkedHashMap<>();
        for (SubLevelHoldingChunk chunk : mapAcc.dimblend$getLoadedHoldingChunks().values()) {
            collectChunkEntries(chunk, true, storageAcc, storageFolder,
                    false, 0, 0, entriesByUuid);
        }
        boolean scanForAbandoned = abandonment.regionBudget() > 0 && !abandonment.readyRegions().isEmpty();
        collectDiskHoldingChunks(mapAcc, storage, storageAcc, storageFolder,
                terrainRegionsOnDisk, inPlotGrid, scanForAbandoned, entriesByUuid);

        // Refresh after opening the holding files. Selection and deletion run synchronously on
        // the server thread, with the plot, ticket, and player checks applied to every member.
        HoldingSweep sweep = selectHoldingEntries(level, entriesByUuid,
                id -> container.getSubLevel(id) != null || allTickets.containsKey(id),
                terrainRegionsOnDisk, vanillaTickets, inPlotGrid, protectedRegion, abandonment,
                scanForAbandoned ? abandonment.refresh().get() : null, MAX_ORPHAN_PURGES_PER_SCAN,
                protection);
        Set<HoldingEntry> toDelete = sweep.entries();
        if (toDelete.isEmpty() || !action.permitsMutation(() ->
                LOGGER.info("[purge][dry-run] would delete {} orphan and {} abandoned Sable sub-level(s)",
                        toDelete.size() - sweep.abandonedCount(), sweep.abandonedCount()))) {
            return 0;
        }

        Map<Long, Set<UUID>> deletedByRegion = new LinkedHashMap<>();
        for (HoldingEntry entry : toDelete) {
            ChunkPos holdingChunk = entry.chunk().getChunkPos();
            deletedByRegion.computeIfAbsent(
                    RegionPurgePlanner.key(holdingChunk.getRegionX(), holdingChunk.getRegionZ()),
                    ignored -> new LinkedHashSet<>()).add(entry.uuid());
        }
        Set<UUID> deleted = deleteEntries(level, container, toDelete, entityWorker, poiWorker);
        if (!deleted.isEmpty()) {
            for (Map.Entry<Long, Set<UUID>> region : deletedByRegion.entrySet()) {
                region.getValue().retainAll(deleted);
                if (!region.getValue().isEmpty()) {
                    long key = region.getKey();
                    NeoForge.EVENT_BUS.post(new SableSubLevelsPurgedEvent(
                            level, RegionPurgePlanner.keyX(key), RegionPurgePlanner.keyZ(key), region.getValue()));
                }
            }
            LOGGER.info("dimblend purge: swept {} Sable sub-level(s), including {} in abandoned chains"
                            + " ({} orphan chain(s) unticketed)",
                    deleted.size(), sweep.abandonedCount(), unticketed);
        }
        return deleted.size();
    }

    /** Untickets live chains whose entire pose already lies in deleted terrain (bounded per scan). */
    private static int unticketOrphanChains(
            ServerLevel level,
            ServerSubLevelContainer container,
            ServerSubLevelContainerAccessor containerAcc,
            LongSet terrainRegionsOnDisk,
            LongPredicate inPlotGrid,
            Long2ObjectOpenHashMap<SortedArraySet<Ticket<?>>> vanillaTickets,
            PurgeAction action) {
        Object2ObjectMap<ServerSubLevel, ObjectSet<SubLevelLoadingTicket<?>>> activeTickets =
                containerAcc.dimblend$getActiveTickets();
        if (activeTickets.isEmpty()) {
            return 0;
        }
        Set<UUID> visited = new HashSet<>();
        int unticketed = 0;
        for (ServerSubLevel start : new ArrayList<>(activeTickets.keySet())) {
            if (!visited.add(start.getUniqueId())) {
                continue;
            }
            Collection<ServerSubLevel> chain = SubLevelHelper.getLoadingDependencyChain(start);
            for (ServerSubLevel member : chain) {
                visited.add(member.getUniqueId());
            }
            if (!isChainEligibleForUnticket(level, chain, inPlotGrid, vanillaTickets, terrainRegionsOnDisk, null)) {
                continue;
            }
            if (releaseChain(level, container, containerAcc, chain, inPlotGrid, terrainRegionsOnDisk, null, action)) {
                unticketed++;
                if (unticketed >= MAX_ORPHAN_UNTICKETS_PER_SCAN) {
                    break;
                }
            }
        }
        return action.dryRun() ? 0 : unticketed;
    }

    /** Re-resolves the chain and its live protections immediately before removing any ticket. */
    private static boolean releaseChain(ServerLevel level, ServerSubLevelContainer container,
            ServerSubLevelContainerAccessor containerAcc, Collection<ServerSubLevel> expectedChain,
            LongPredicate inPlotGrid, @Nullable LongSet terrainRegionsOnDisk,
            @Nullable SableTravelWindow travelWindow, PurgeAction action) {
        if (expectedChain.isEmpty() || !action.stillActive().getAsBoolean()) {
            return false;
        }
        ServerSubLevel start = expectedChain.iterator().next();
        Collection<ServerSubLevel> chain = SubLevelHelper.getLoadingDependencyChain(start);
        if (!new HashSet<>(expectedChain).equals(new HashSet<>(chain))
                || chain.stream().anyMatch(member -> container.getSubLevel(member.getUniqueId()) != member)
                || !isChainEligibleForUnticket(
                        level, chain, inPlotGrid, vanillaTickets(level), terrainRegionsOnDisk, travelWindow)) {
            return false;
        }
        var activeTickets = containerAcc.dimblend$getActiveTickets();
        var allTickets = containerAcc.dimblend$getAllTickets();
        if (chain.stream().noneMatch(member ->
                activeTickets.containsKey(member) || allTickets.containsKey(member.getUniqueId()))) {
            return false;
        }
        UUID root = canonicalRoot(chain, new HashSet<>());
        if (!action.permitsMutation(() -> LOGGER.info("[purge][dry-run] would unticket Sable chain {} ({} member(s))",
                root, chain.size()))) {
            return action.dryRun();
        }
        boolean released = false;
        for (ServerSubLevel member : chain) {
            released |= revokeDirectTickets(level, containerAcc, member);
        }
        if (released) {
            LOGGER.info("dimblend purge: released force-load ticket(s) on unmanned Sable chain {} ({} member(s))",
                    root, chain.size());
        }
        return released;
    }

    static boolean revokeDirectTickets(
            ServerLevel level, ServerSubLevelContainerAccessor container, ServerSubLevel member) {
        // Sable stores only this member's direct tickets in these maps. Dependencies are
        // expanded separately by collectForceLoadedSubLevels().
        boolean wasActive = container.dimblend$getActiveTickets().remove(member) != null;
        boolean wasSaved = container.dimblend$getAllTickets().remove(member.getUniqueId()) != null;
        if (wasActive || wasSaved) {
            SubLevelTicketsSavedData.getOrLoad(level).setDirty();
        }
        return wasActive || wasSaved;
    }

    /**
     * Opens on-disk holding regions whose terrain is gone and collects their sub-levels. A
     * travel sweep also reads holding regions with terrain, since Sable saves a whole chain in
     * one holding chunk which can lie across a region boundary from the members' canonical poses.
     * Bounded to {@link #MAX_ORPHAN_REGION_FILES_PER_SCAN} regions per scan with a rotating cursor so one
     * region with surviving non-orphan entries cannot starve the others.
     */
    private void collectDiskHoldingChunks(
            SubLevelHoldingChunkMapAccessor mapAcc,
            SubLevelStorage storage,
            SubLevelStorageAccessor storageAcc,
            Path storageFolder,
            LongSet terrainRegionsOnDisk,
            LongPredicate inPlotGrid,
            boolean scanForAbandoned,
            Map<UUID, HoldingEntry> entriesByUuid) {
        List<Path> regionFiles = listStorageRegionFiles(storageFolder);
        if (regionFiles.isEmpty()) {
            return;
        }
        int size = regionFiles.size();
        int start = Math.floorMod(this.holdingRegionCursor, size);
        int examined = 0;
        int scanned = 0;
        for (int step = 0; step < size && scanned < MAX_ORPHAN_REGION_FILES_PER_SCAN; step++) {
            int index = (start + step) % size;
            examined = step + 1;
            int[] region = parseStorageRegionName(regionFiles.get(index).getFileName().toString());
            if (region == null) {
                continue;
            }
            long regionKey = RegionPurgePlanner.key(region[0], region[1]);
            if ((!scanForAbandoned && terrainRegionsOnDisk.contains(regionKey)) || inPlotGrid.test(regionKey)) {
                continue;
            }
            scanned++;
            for (int lx = 0; lx < SubLevelRegionFile.SIDE_LENGTH; lx++) {
                for (int lz = 0; lz < SubLevelRegionFile.SIDE_LENGTH; lz++) {
                    ChunkPos chunkPos = new ChunkPos(
                            (region[0] << SubLevelRegionFile.LOG_SIDE_LENGTH) + lx,
                            (region[1] << SubLevelRegionFile.LOG_SIDE_LENGTH) + lz);
                    if (mapAcc.dimblend$getLoadedHoldingChunks().containsKey(chunkPos.toLong())) {
                        continue;
                    }
                    SubLevelHoldingChunk chunk = storage.attemptLoadHoldingChunk(chunkPos);
                    if (chunk == null || chunk.isEmpty()) {
                        continue;
                    }
                    collectChunkEntries(chunk, false, storageAcc, storageFolder,
                            false, 0, 0, entriesByUuid);
                }
            }
        }
        this.holdingRegionCursor = (start + examined) % size;
    }

    /** Sorted storage files for the orphan sweep's rotating cursor. */
    private static List<Path> listStorageRegionFiles(Path storageFolder) {
        try {
            return readStorageRegionFiles(storageFolder);
        } catch (IOException e) {
            LOGGER.warn("dimblend purge: failed listing Sable storage files", e);
            return List.of();
        }
    }

    private static List<Path> readStorageRegionFiles(Path storageFolder) throws IOException {
        List<Path> regionFiles = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(
                storageFolder, "r.*.*" + SubLevelRegionFile.FILE_EXTENSION)) {
            for (Path path : stream) {
                if (parseStorageRegionName(path.getFileName().toString()) != null) {
                    regionFiles.add(path);
                }
            }
        } catch (NoSuchFileException e) {
            return List.of();
        }
        regionFiles.sort(Comparator.comparing(path -> path.getFileName().toString()));
        return regionFiles;
    }

    /** Reads a bounded slice of holding chunks and persists the graph needed to resume it. */
    @Override
    public void backfillStructureProtection(ServerLevel level, PurgeAction action) {
        if (action.dryRun() || !action.stillActive().getAsBoolean()
                || !(SubLevelContainer.getContainer(level) instanceof ServerSubLevelContainer container)) {
            return;
        }
        SubLevelHoldingChunkMap holdingMap = container.getHoldingChunkMap();
        if (holdingMap == null) {
            return;
        }
        ensureStructureObserver(level, container);
        SableStructureProtectionData protection = SableStructureProtection.data(level);
        if (protection.backfillComplete()) {
            return;
        }
        SubLevelStorage storage = holdingMap.getStorage();
        SubLevelStorageAccessor storageAcc = (SubLevelStorageAccessor) storage;
        SubLevelHoldingChunkMapAccessor mapAcc = (SubLevelHoldingChunkMapAccessor) holdingMap;
        Path folder = storage.getFolder();
        try {
            Set<Long> regionKeys = new HashSet<>();
            for (Path path : readStorageRegionFiles(folder)) {
                int[] region = parseStorageRegionName(path.getFileName().toString());
                regionKeys.add(RegionPurgePlanner.key(region[0], region[1]));
            }
            for (SubLevelHoldingChunk chunk : mapAcc.dimblend$getLoadedHoldingChunks().values()) {
                ChunkPos pos = chunk.getChunkPos();
                regionKeys.add(RegionPurgePlanner.key(pos.getRegionX(), pos.getRegionZ()));
            }
            List<Long> regions = regionKeys.stream().sorted().toList();
            protection.startBackfill(UUID.nameUUIDFromBytes(
                    regions.toString().getBytes(StandardCharsets.UTF_8)).toString());
            int chunksPerRegion = SubLevelRegionFile.SIDE_LENGTH * SubLevelRegionFile.SIDE_LENGTH;
            int cursor = protection.backfillCursor();
            int total = Math.multiplyExact(regions.size(), chunksPerRegion);
            Map<UUID, StoredMember> batch = new LinkedHashMap<>();
            if (cursor < total) {
                long region = regions.get(cursor / chunksPerRegion);
                int local = readProtectionRegion(level, mapAcc, storageAcc, folder, region,
                        cursor % chunksPerRegion, BACKFILL_HOLDING_CHUNKS_PER_SCAN, batch);
                cursor = (cursor / chunksPerRegion) * chunksPerRegion + local;
            }
            protection.stageBackfill(batch.values(), cursor);
            if (cursor == total) {
                // Sable only accepts a loaded ServerSubLevel for COMMAND_FORCED. Keep disk roots
                // protected here; the first plot-ready reconcile restores their force-load ticket.
                recordStoredStructures(protection, protection.backfillMembers(),
                        id -> container.getSubLevel(id) != null, true, level.getGameTime());
                protection.finishBackfill();
            }
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("dimblend purge: could not finish this Sable protection backfill slice", e);
        }
    }

    /**
     * Reads up to {@code chunkBudget} nonempty holding chunks. Empty slots are checked against
     * the file header already in memory. At most one holding-region file is opened per call.
     */
    private static int readProtectionRegion(ServerLevel level, SubLevelHoldingChunkMapAccessor mapAcc,
            SubLevelStorageAccessor storageAcc, Path folder, long region, int start, int chunkBudget,
            Map<UUID, StoredMember> members) throws IOException {
        int rx = RegionPurgePlanner.keyX(region);
        int rz = RegionPurgePlanner.keyZ(region);
        SubLevelRegionFile cached = storageAcc.dimblend$getRegionCache().get(ChunkPos.asLong(rx, rz));
        Path path = folder.resolve("r." + rx + "." + rz + SubLevelRegionFile.FILE_EXTENSION);
        int side = SubLevelRegionFile.SIDE_LENGTH;
        LongPredicate inPlotGrid = key -> RegionPurgeController.inSablePlotGrid(level, key);
        int local = start;
        try (SubLevelRegionFile opened = cached == null && !Files.notExists(path)
                ? new SubLevelRegionFile(path, externalDirectory(folder, rx, rz)) : null) {
            SubLevelRegionFile file = cached != null ? cached : opened;
            int visited = 0;
            for (; local < side * side && visited < chunkBudget; local++) {
                ChunkPos pos = new ChunkPos(rx * side + local % side, rz * side + local / side);
                SubLevelHoldingChunk chunk = mapAcc.dimblend$getLoadedHoldingChunks().get(pos.toLong());
                if (chunk == null && file != null) {
                    CompoundTag tag = file.read(file.getIndex(pos.getRegionLocalX(), pos.getRegionLocalZ()));
                    if (tag != null) {
                        chunk = SubLevelHoldingChunk.from(pos, tag);
                    }
                }
                if (chunk == null || chunk.isEmpty()) {
                    continue;
                }
                visited++;
                for (SavedSubLevelPointer pointer : chunk.getSubLevelPointers()) {
                    SubLevelData data = readStoredSubLevel(storageAcc, folder, pos, pointer);
                    if (data != null) {
                        members.put(data.uuid(), storedMember(data, inPlotGrid));
                    }
                }
                for (HoldingSubLevel holding : chunk.getLoadedHoldingSubLevels()) {
                    SubLevelData data = holding.data();
                    members.put(data.uuid(), storedMember(data, inPlotGrid));
                }
            }
        }
        return local;
    }

    /** Read-only storage preflight, before terrain memory or files can be modified. */
    @Override
    public boolean protectTerrainBeforePurge(ServerLevel level, int regionX, int regionZ, PurgeAction action) {
        if (!(SubLevelContainer.getContainer(level) instanceof ServerSubLevelContainer container)
                || container.getHoldingChunkMap() == null) {
            return true;
        }
        SubLevelHoldingChunkMap holding = container.getHoldingChunkMap();
        SubLevelHoldingChunkMapAccessor mapAcc = (SubLevelHoldingChunkMapAccessor) holding;
        SubLevelStorage storage = holding.getStorage();
        SubLevelStorageAccessor storageAcc = (SubLevelStorageAccessor) storage;
        Path folder = storage.getFolder();
        Map<UUID, StoredMember> members = new LinkedHashMap<>();
        try {
            for (int x = regionX - 1; x <= regionX + 1; x++) {
                for (int z = regionZ - 1; z <= regionZ + 1; z++) {
                    readProtectionRegion(level, mapAcc, storageAcc, folder, RegionPurgePlanner.key(x, z),
                            0, Integer.MAX_VALUE, members);
                }
            }
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("dimblend purge: could not verify Sable protection near r.{}.{}", regionX, regionZ, e);
            return true;
        }
        return protectStoredTerrain(SableStructureProtection.data(level), members.values(),
                id -> container.getSubLevel(id) != null, RegionPurgePlanner.key(regionX, regionZ),
                action, level.getGameTime());
    }

    static boolean protectStoredTerrain(SableStructureProtectionData protection, Collection<StoredMember> members,
            Predicate<UUID> loaded, long key, PurgeAction action, long gameTime) {
        boolean discovered = members.stream().anyMatch(member ->
                SableStructureProtectionRules.isProtectedRoot(member.bogeys()) && !protection.protectsRoot(member.id()));
        if (!action.dryRun() && action.stillActive().getAsBoolean()) {
            recordStoredStructures(protection, members, loaded, false, gameTime);
        }
        return discovered || protection.protectsRegion(key);
    }

    static StoredMember storedMember(SubLevelData data, LongPredicate inPlotGrid) {
        LongSet regions = new LongOpenHashSet();
        Set<RegionRectangle> rectangles = new LinkedHashSet<>();
        Vector3dc pose = data.pose().position();
        BoundingBox3d bounds = data.bounds();
        SableStructureProtectionRules.addCoveredRegions(regions, rectangles, pose.x(), pose.z(),
                bounds.minX(), bounds.minZ(), bounds.maxX(), bounds.maxZ());
        SableStructureProtection.prunePlotGridRegions(regions, inPlotGrid);
        return new StoredMember(data.uuid(), SableStructureProtectionRules.storedConnections(data.fullTag()),
                regions, rectangles, SableStructureProtectionRules.countPhysicsBogeys(
                        data.fullTag(), SableStructureProtectionRules.MIN_STRUCTURE_PHYSICS_BOGEYS));
    }

    static void recordStoredStructures(SableStructureProtectionData protection, Collection<StoredMember> members,
            Predicate<UUID> loaded, boolean fullScan, long gameTime) {
        Map<UUID, StoredMember> byId = new HashMap<>();
        Map<UUID, Set<UUID>> edges = new HashMap<>();
        for (StoredMember member : members) {
            byId.put(member.id(), member);
            Set<UUID> neighbors = edges.computeIfAbsent(member.id(), ignored -> new LinkedHashSet<>());
            for (UUID link : member.links()) {
                neighbors.add(link);
                edges.computeIfAbsent(link, ignored -> new LinkedHashSet<>()).add(member.id());
            }
        }
        Set<UUID> visited = new HashSet<>();
        for (StoredMember candidate : members) {
            if (!SableStructureProtectionRules.isProtectedRoot(candidate.bogeys()) || !visited.add(candidate.id())) {
                continue;
            }
            Set<UUID> component = new LinkedHashSet<>();
            List<StoredMember> roots = new ArrayList<>();
            LongSet regions = new LongOpenHashSet();
            Set<RegionRectangle> rectangles = new LinkedHashSet<>();
            boolean missingMember = false;
            ArrayDeque<UUID> queue = new ArrayDeque<>();
            queue.add(candidate.id());
            while (!queue.isEmpty()) {
                UUID id = queue.remove();
                component.add(id);
                StoredMember member = byId.get(id);
                if (member == null) {
                    missingMember = true;
                } else {
                    regions.addAll(member.regions());
                    rectangles.addAll(member.rectangles());
                    if (SableStructureProtectionRules.isProtectedRoot(member.bogeys())) {
                        roots.add(member);
                    }
                }
                for (UUID next : edges.getOrDefault(id, Set.of())) {
                    if (visited.add(next)) {
                        queue.add(next);
                    }
                }
            }
            for (StoredMember root : roots) {
                var previous = protection.consist(root.id());
                if (previous != null && (!fullScan || missingMember || loaded.test(root.id()))) {
                    Set<UUID> mergedMembers = new LinkedHashSet<>(component);
                    mergedMembers.addAll(previous.members());
                    LongSet mergedRegions = new LongOpenHashSet(regions);
                    mergedRegions.addAll(previous.regions());
                    Set<RegionRectangle> mergedRectangles = new LinkedHashSet<>(rectangles);
                    mergedRectangles.addAll(previous.rectangles());
                    protection.upsert(root.id(), mergedMembers, mergedRegions, mergedRectangles, root.bogeys(), gameTime);
                } else {
                    protection.upsert(root.id(), component, regions, rectangles, root.bogeys(), gameTime);
                }
            }
        }
    }

    /** The container owns its listener. Weak keys keep the deduplication map from retaining worlds. */
    static void ensureStructureObserver(ServerLevel level, ServerSubLevelContainer container) {
        synchronized (OBSERVED_CONTAINERS) {
            if (OBSERVED_CONTAINERS.putIfAbsent(container, Boolean.TRUE) == null) {
                container.addObserver(new StructureObserver(level));
            }
        }
    }

    static void logProtectedStructure(UUID root, int members, int regions, int bogeys) {
        LOGGER.info("dimblend purge: Sable structure {} is protected ({} bogey(s), {} member(s), {} region(s))",
                root, bogeys, members, regions);
    }

    /**
     * Structure lifecycle listener. An {@code UNLOADED} sub-level keeps its record — that is the
     * point of the feature. A {@code REMOVED} root drops its record so a dismantled structure no
     * longer pins terrain; a removed member is simply refreshed by the next reconcile.
     */
    private static final class StructureObserver implements SubLevelObserver {
        private final ServerLevel level;
        StructureObserver(ServerLevel level) {
            this.level = level;
        }

        @Override
        public void onSubLevelRemoved(SubLevel subLevel, SubLevelRemovalReason reason) {
            if (reason != SubLevelRemovalReason.REMOVED || subLevel.getUniqueId() == null) {
                return;
            }
            try {
                SableStructureProtection.data(this.level).removeStructure(subLevel.getUniqueId());
            } catch (RuntimeException e) {
                // The level's data storage may already be closing during a shutdown unload; keeping
                // the record is harmless and the next load reconciles it.
                LOGGER.debug("dimblend purge: could not drop a structure record during removal", e);
            }
        }
    }

    private static Map<UUID, Set<UUID>> holdingAdjacency(Collection<HoldingEntry> entries) {
        Map<UUID, Set<UUID>> adjacency = new HashMap<>();
        for (HoldingEntry entry : entries) {
            Set<UUID> dependencies = new LinkedHashSet<>(entry.data().dependencies());
            dependencies.addAll(SableStructureProtectionRules.storedConnections(entry.data().fullTag()));
            Set<UUID> neighbors = adjacency.computeIfAbsent(entry.uuid(), ignored -> new LinkedHashSet<>());
            for (UUID dependency : dependencies) {
                neighbors.add(dependency);
                adjacency.computeIfAbsent(dependency, ignored -> new LinkedHashSet<>()).add(entry.uuid());
            }
        }
        return adjacency;
    }

    /**
     * Picks whole dependency components that are orphaned and unprotected, capped by
     * {@code budget}. Component-atomic matches {@link #selectEntriesForPurge}: a car and its
     * loading dependencies disappear together or not at all.
     */
    static HoldingSweep selectHoldingEntries(
            ServerLevel level,
            Map<UUID, HoldingEntry> entriesByUuid,
            Predicate<UUID> loadedOrTicketed,
            LongSet terrainRegionsOnDisk,
            Long2ObjectOpenHashMap<SortedArraySet<Ticket<?>>> vanillaTickets,
            LongPredicate inPlotGrid,
            LongPredicate protectedRegion,
            SableAbandonment.Scan abandonment,
            @Nullable SableAbandonment liveProtection,
            int budget,
            SableStructureProtection.View protection) {
        if (entriesByUuid.isEmpty() || budget <= 0) {
            return new HoldingSweep(Set.of(), 0);
        }
        Map<UUID, Set<UUID>> adjacency = holdingAdjacency(entriesByUuid.values());

        Set<UUID> visited = new HashSet<>();
        Set<HoldingEntry> selected = new LinkedHashSet<>();
        LongSet selectedAbandonedRegions = new LongOpenHashSet();
        LongPredicate orphanRegion = key -> SableRegionPurgeMath.isTerrainRegionGone(key, terrainRegionsOnDisk)
                && !protectedRegion.test(key);
        int abandonedCount = 0;
        for (UUID start : entriesByUuid.keySet()) {
            if (!visited.add(start)) {
                continue;
            }
            List<HoldingEntry> component = new ArrayList<>();
            boolean blocked = false;
            boolean missingMember = false;
            ArrayDeque<UUID> queue = new ArrayDeque<>();
            queue.add(start);
            while (!queue.isEmpty()) {
                UUID cur = queue.poll();
                if (loadedOrTicketed.test(cur) || protection.protectsMember(cur)) {
                    blocked = true;
                }
                HoldingEntry entry = entriesByUuid.get(cur);
                if (entry != null) {
                    component.add(entry);
                } else {
                    missingMember = true;
                }
                Set<UUID> neighbors = adjacency.get(cur);
                if (neighbors != null) {
                    for (UUID next : neighbors) {
                        if (visited.add(next)) {
                            queue.add(next);
                        }
                    }
                }
            }
            if (missingMember || blocked || component.isEmpty() || selected.size() + component.size() > budget) {
                continue;
            }
            // Structure protection is component-atomic: a 4+ bogey root plus every coupled member
            // survives as one unit, in the abandoned and the orphan branch alike.
            if (isProtectedComponent(protection, component)) {
                continue;
            }

            LongSet abandonedRegions = LongSet.of();
            if (liveProtection != null) {
                LongSet poses = new LongOpenHashSet();
                for (HoldingEntry entry : component) {
                    poses.add(entry.poseRegionKey());
                }
                abandonedRegions = abandonment.abandonedPoseRegions(poses, liveProtection, orphanRegion);
            }
            boolean abandoning = !abandonedRegions.isEmpty();
            // A region spends one slot to start a deletion; a complete chain can extend beyond it.
            OptionalLong chargedRegion = abandonedRegions.longStream()
                    .filter(selectedAbandonedRegions::contains).findFirst();
            if (abandoning && chargedRegion.isEmpty() && selectedAbandonedRegions.size() >= abandonment.regionBudget()) {
                continue;
            }
            if (!abandoning && component.stream().anyMatch(entry -> !orphanRegion.test(entry.poseRegionKey()))) {
                continue;
            }
            if (component.stream().anyMatch(entry -> !isUnprotectedHoldingEntry(
                    level, entry, vanillaTickets, inPlotGrid, protectedRegion,
                    abandoning ? liveProtection : null, protection))) {
                continue;
            }
            if (abandoning) {
                selectedAbandonedRegions.add(chargedRegion.orElse(abandonedRegions.iterator().nextLong()));
                abandonedCount += component.size();
            }
            selected.addAll(component);
            if (selected.size() >= budget) {
                break;
            }
        }
        return new HoldingSweep(selected, abandonedCount);
    }

    /** The common protections for an unloaded holding entry. */
    private static boolean isUnprotectedHoldingEntry(
            ServerLevel level,
            HoldingEntry entry,
            Long2ObjectOpenHashMap<SortedArraySet<Ticket<?>>> vanillaTickets,
            LongPredicate inPlotGrid,
            LongPredicate protectedRegion,
            @Nullable SableAbandonment liveProtection,
            SableStructureProtection.View protection) {
        long poseKey = entry.poseRegionKey();
        if (protection.protectsMember(entry.uuid()) || protection.protectsRegion(poseKey)) {
            return false;
        }
        if (inPlotGrid.test(poseKey)
                || (liveProtection != null ? liveProtection.isProtected(poseKey) : protectedRegion.test(poseKey))
                || NonCrewCarriages.isForceLoadProtected(level, entry.uuid())) {
            return false;
        }
        BoundingBox3d expanded = new BoundingBox3d(entry.data().bounds()).expand(BOUNDING_BOX_MARGIN);
        int minChunkX = Mth.floor(expanded.minX()) >> 4;
        int maxChunkX = Mth.floor(expanded.maxX()) >> 4;
        int minChunkZ = Mth.floor(expanded.minZ()) >> 4;
        int maxChunkZ = Mth.floor(expanded.maxZ()) >> 4;
        for (int cx = minChunkX; cx <= maxChunkX; cx++) {
            for (int cz = minChunkZ; cz <= maxChunkZ; cz++) {
                long chunkRegion = RegionPurgePlanner.key(
                        RegionPurgePlanner.regionOfChunk(cx), RegionPurgePlanner.regionOfChunk(cz));
                if (liveProtection != null ? liveProtection.isProtected(chunkRegion)
                        : protectedRegion.test(chunkRegion)) {
                    return false;
                }
                SortedArraySet<Ticket<?>> chunkTickets = vanillaTickets.get(ChunkPos.asLong(cx, cz));
                if (chunkTickets != null) {
                    for (Ticket<?> ticket : chunkTickets) {
                        if (!isTransientOrSableChunkTicket(ticket.getType())) {
                            return false;
                        }
                    }
                }
            }
        }
        BoundingBox3d playerSafetyBox = new BoundingBox3d(entry.data().bounds()).expand(PLAYER_SAFETY_MARGIN);
        for (ServerPlayer player : level.players()) {
            Vec3 center = player.getBoundingBox().getCenter();
            if (liveProtection != null) {
                if (SableCompanion.INSTANCE.getTrackingOrVehicleSubLevel(player) instanceof ServerSubLevel attached
                        && entry.uuid().equals(attached.getUniqueId())) {
                    return false;
                }
                center = SableCompanion.INSTANCE.projectOutOfSubLevel(level, center);
            }
            if (playerSafetyBox.contains(center.x, center.y, center.z)) {
                return false;
            }
        }
        return true;
    }

    /** A stored root or protected pose keeps its whole holding component. */
    private static boolean isProtectedComponent(SableStructureProtection.View protection,
            Collection<HoldingEntry> component) {
        return component.stream().anyMatch(entry -> protection.protectsRegion(entry.poseRegionKey())
                || protection.storedStructure(entry.uuid(), entry.data().fullTag()));
    }

    /** Parses {@code r.<regionX>.<regionZ>.slvlr}; null for any other file. */
    @Nullable
    private static int[] parseStorageRegionName(String name) {
        String suffix = SubLevelRegionFile.FILE_EXTENSION;
        if (!name.startsWith("r.") || !name.endsWith(suffix)) {
            return null;
        }
        String body = name.substring(2, name.length() - suffix.length());
        int dot = body.indexOf('.');
        if (dot <= 0 || dot == body.length() - 1 || body.indexOf('.', dot + 1) >= 0) {
            return null;
        }
        try {
            return new int[]{
                    Integer.parseInt(body.substring(0, dot)),
                    Integer.parseInt(body.substring(dot + 1))
            };
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Long2ObjectOpenHashMap<SortedArraySet<Ticket<?>>> vanillaTickets(ServerLevel level) {
        return ((DistanceManagerAccessor) level.getChunkSource().chunkMap.getDistanceManager())
                .dimblend$getTickets();
    }

    @Override
    public void clear() {
        this.idleTracker.clear();
        this.holdingRegionCursor = 0;
    }

    private static UUID canonicalRoot(Collection<ServerSubLevel> chain, Set<UUID> visitedIds) {
        UUID min = null;
        for (ServerSubLevel subLevel : chain) {
            UUID id = subLevel.getUniqueId();
            visitedIds.add(id);
            if (min == null || id.compareTo(min) < 0) {
                min = id;
            }
        }
        return min;
    }

    /**
     * Whether every member of a loading-dependency chain may lose its force-load tickets.
     *
     * <p>The ordinary pass uses the online X window. The orphan sweep supplies the remaining
     * terrain regions and allows unticketing only if every member's pose region is gone.
     */
    private static boolean isChainEligibleForUnticket(
            ServerLevel level,
            Collection<ServerSubLevel> chain,
            LongPredicate inPlotGrid,
            Long2ObjectOpenHashMap<SortedArraySet<Ticket<?>>> vanillaTickets,
            @Nullable LongSet terrainRegionsToKeep,
            @Nullable SableTravelWindow travelWindow) {
        SableStructureProtectionData protection = SableStructureProtection.data(level);
        for (ServerSubLevel subLevel : chain) {
            if (subLevel.isRemoved()) {
                return false;
            }
            // A car whose owning mod says it must stay loaded (the chase's WAITING/ACTIVE nest) is
            // not "unmanned": unticketing it would unload the car, make the director abandon the
            // chase and burn that End region. WON nests answer false and stay purgeable.
            // A member of a 4+ bogey structure is likewise never unticketed: the structure keeps
            // its force-load ticket forever, and one protected member protects the whole chain.
            boolean forceLoadProtected = NonCrewCarriages.isForceLoadProtected(level, subLevel.getUniqueId())
                    || protection.protectsMember(subLevel.getUniqueId());
            Vector3dc posePos = subLevel.logicalPose().position();
            int poseRx = SableRegionPurgeMath.regionCoordOfBlock(posePos.x());
            int poseRz = SableRegionPurgeMath.regionCoordOfBlock(posePos.z());
            long poseKey = RegionPurgePlanner.key(poseRx, poseRz);
            if (terrainRegionsToKeep != null && terrainRegionsToKeep.contains(poseKey)) {
                return false;
            }
            boolean inPlotGridRegion = inPlotGrid.test(poseKey);

            BoundingBox3d expanded = new BoundingBox3d(subLevel.boundingBox()).expand(BOUNDING_BOX_MARGIN);
            int minChunkX = Mth.floor(expanded.minX()) >> 4;
            int maxChunkX = Mth.floor(expanded.maxX()) >> 4;
            int minChunkZ = Mth.floor(expanded.minZ()) >> 4;
            int maxChunkZ = Mth.floor(expanded.maxZ()) >> 4;

            boolean persistentTicket = false;
            for (int cx = minChunkX; cx <= maxChunkX; cx++) {
                int rx = RegionPurgePlanner.regionOfChunk(cx);
                for (int cz = minChunkZ; cz <= maxChunkZ; cz++) {
                    int rz = RegionPurgePlanner.regionOfChunk(cz);
                    if (inPlotGrid.test(RegionPurgePlanner.key(rx, rz))) {
                        inPlotGridRegion = true;
                    }
                    SortedArraySet<Ticket<?>> chunkTickets = vanillaTickets.get(ChunkPos.asLong(cx, cz));
                    if (chunkTickets != null) {
                        for (Ticket<?> ticket : chunkTickets) {
                            if (!isTransientOrSableChunkTicket(ticket.getType())) {
                                persistentTicket = true;
                            }
                        }
                    } else if (level.getChunkSource().getChunkNow(cx, cz) != null) {
                        // A still-loaded chunk without a ticket may be between unload stages.
                        persistentTicket = true;
                    }
                }
            }

            var rawBox = subLevel.boundingBox();
            BoundingBox3d playerSafetyBox = new BoundingBox3d(rawBox).expand(PLAYER_SAFETY_MARGIN);
            boolean playerNearby = false;
            boolean playerTracking = false;
            for (ServerPlayer player : level.players()) {
                Vec3 center = player.getBoundingBox().getCenter();
                if (player.serverLevel() == level && player.isAlive()
                        && SableCompanion.INSTANCE.getTrackingOrVehicleSubLevel(player) == subLevel) {
                    playerTracking = true;
                }
                if (playerSafetyBox.contains(center.x, center.y, center.z)) {
                    playerNearby = true;
                }
            }

            boolean withinTravelKeepWindow = terrainRegionsToKeep == null && travelWindow != null
                    && isWithinTravelWindow(subLevel, travelWindow);
            if (!SableUnticketRules.eligible(forceLoadProtected, inPlotGridRegion, persistentTicket,
                    playerNearby, playerTracking, withinTravelKeepWindow)) {
                return false;
            }
        }
        return true;
    }

    static boolean isWithinTravelWindow(ServerSubLevel subLevel, SableTravelWindow travelWindow) {
        var bounds = subLevel.boundingBox();
        return travelWindow.intersects(Mth.floor(subLevel.logicalPose().position().x()) >> 4,
                Mth.floor(bounds.minX()) >> 4, Mth.floor(bounds.maxX()) >> 4);
    }

    private static boolean isTransientOrSableChunkTicket(TicketType<?> type) {
        return type == PhysicsChunkTicketManager.SUB_LEVEL_LOADED_TICKET_TYPE
                || type == TicketType.UNKNOWN
                || type == TicketType.POST_TELEPORT;
    }

    /**
     * Scans the 3x3 region neighborhood around {@code (regionX, regionZ)} so dependency chains or
     * holding chunks near a boundary are never missed. Never opens a missing {@code .slvlr} on disk
     * because {@link SubLevelStorage#attemptLoadHoldingChunk} creates empty 4 KiB files on miss.
     */
    private static Map<ChunkPos, HoldingCandidateChunk> collectCandidateChunks(
            int regionX,
            int regionZ,
            SubLevelHoldingChunkMapAccessor mapAcc,
            SubLevelStorage storage,
            SubLevelStorageAccessor storageAcc,
            Path storageFolder) {
        Map<ChunkPos, HoldingCandidateChunk> candidates = new LinkedHashMap<>();
        Long2ObjectMap<SubLevelHoldingChunk> loadedChunks = mapAcc.dimblend$getLoadedHoldingChunks();

        for (SubLevelHoldingChunk chunk : loadedChunks.values()) {
            ChunkPos cp = chunk.getChunkPos();
            if (Math.abs(cp.getRegionX() - regionX) <= 1 && Math.abs(cp.getRegionZ() - regionZ) <= 1) {
                candidates.put(cp, new HoldingCandidateChunk(chunk, true));
            }
        }

        for (int drx = -1; drx <= 1; drx++) {
            for (int drz = -1; drz <= 1; drz++) {
                int rx = regionX + drx;
                int rz = regionZ + drz;
                if (!regionFileExists(storageAcc, storageFolder, rx, rz)) {
                    continue;
                }
                for (int lx = 0; lx < 32; lx++) {
                    for (int lz = 0; lz < 32; lz++) {
                        ChunkPos cp = new ChunkPos((rx << 5) + lx, (rz << 5) + lz);
                        if (loadedChunks.containsKey(cp.toLong())) {
                            continue;
                        }
                        SubLevelHoldingChunk diskChunk = storage.attemptLoadHoldingChunk(cp);
                        if (diskChunk != null) {
                            candidates.put(cp, new HoldingCandidateChunk(diskChunk, false));
                        }
                    }
                }
            }
        }
        return candidates;
    }

    private static boolean regionFileExists(
            SubLevelStorageAccessor storageAcc, Path storageFolder, int regionX, int regionZ) {
        if (storageAcc.dimblend$getRegionCache().containsKey(ChunkPos.asLong(regionX, regionZ))) {
            return true;
        }
        return Files.exists(storageFolder.resolve("r." + regionX + "." + regionZ + SubLevelRegionFile.FILE_EXTENSION));
    }

    private static Map<UUID, HoldingEntry> collectEntries(
            Map<ChunkPos, HoldingCandidateChunk> candidateChunks,
            SubLevelStorageAccessor storageAcc,
            Path storageFolder,
            int targetRegionX,
            int targetRegionZ,
            Set<HoldingCandidateChunk> modifiedChunks,
            boolean scrubDangling) {
        Map<UUID, HoldingEntry> entriesByUuid = new LinkedHashMap<>();
        for (HoldingCandidateChunk candidate : candidateChunks.values()) {
            boolean scrubbed = collectChunkEntries(candidate.chunk(), candidate.inMemory(), storageAcc,
                    storageFolder, scrubDangling, targetRegionX, targetRegionZ, entriesByUuid);
            if (scrubbed) {
                modifiedChunks.add(candidate);
            }
        }
        return entriesByUuid;
    }

    /**
     * Adds one holding chunk's sub-levels to {@code entriesByUuid}. Loaded in-memory entries come
     * from the chunk map; the rest are read from the storage file through
     * {@link #readStoredSubLevelQuietly} (never through {@code attemptLoadSubLevel}, which would
     * create an empty {@code .slvls} for a dangling pointer).
     *
     * @param scrubDangling whether a pointer with no readable data may be removed from the chunk;
     *                      only the region this scan is purging may be modified, so neighbouring
     *                      regions collected for dependency chains pass {@code false}
     * @return true when a dangling pointer was removed (the caller must persist the chunk)
     */
    private static boolean collectChunkEntries(
            SubLevelHoldingChunk chunk,
            boolean inMemory,
            SubLevelStorageAccessor storageAcc,
            Path storageFolder,
            boolean scrubDangling,
            int scrubRegionX,
            int scrubRegionZ,
            Map<UUID, HoldingEntry> entriesByUuid) {
        ChunkPos chunkPos = chunk.getChunkPos();
        for (HoldingSubLevel holding : chunk.getLoadedHoldingSubLevels()) {
            SubLevelData data = holding.data();
            entriesByUuid.putIfAbsent(
                    data.uuid(),
                    new HoldingEntry(data.uuid(), data, holding.pointer(), chunk, inMemory));
        }
        boolean scrubbed = false;
        for (SavedSubLevelPointer localPtr : new ArrayList<>(chunk.getSubLevelPointers())) {
            SubLevelData data = readStoredSubLevelQuietly(storageAcc, storageFolder, chunkPos, localPtr);
            if (data == null) {
                // 悬挂指针：目标 region 的子级已被搬走/清空后残留的 local 指针。只在目标 region 里剪掉，
                // 邻区（3x3 邻域只为依赖链而收集）留给它自己那一轮，避免越界改别人的落盘结果。
                if (scrubDangling
                        && chunkPos.getRegionX() == scrubRegionX
                        && chunkPos.getRegionZ() == scrubRegionZ
                        && chunk.getSubLevelPointers().remove(localPtr)) {
                    scrubbed = true;
                }
                continue;
            }
            GlobalSavedSubLevelPointer globalPtr =
                    new GlobalSavedSubLevelPointer(chunkPos, localPtr.storageIndex(), localPtr.subLevelIndex());
            entriesByUuid.putIfAbsent(
                    data.uuid(),
                    new HoldingEntry(data.uuid(), data, globalPtr, chunk, inMemory));
        }
        return scrubbed;
    }

    /**
     * Reads one sub-level tag without the side effects of
     * {@link SubLevelStorage#attemptLoadSubLevel}: that path opens {@link SubLevelStorageFile}, whose
     * constructor uses {@code StandardOpenOption.CREATE}, so a dangling pointer materialises an empty
     * {@code .slvls} file and logs an error — the normal state after a rotated dimension's sub-level region
     * was moved out. Here a missing file is just {@code null}, and an uncached file is opened read-through
     * without entering {@code storageCache}.
     *
     * <p>Deserialization mirrors {@code attemptLoadSubLevel} (zero-bounds recovery + origin chunk) so the
     * returned data is shaped exactly like the one the real load path would hand out.
     */
    private static @Nullable SubLevelData readStoredSubLevelQuietly(
            SubLevelStorageAccessor storageAcc,
            Path storageFolder,
            ChunkPos chunkPos,
            SavedSubLevelPointer pointer) {
        try {
            return readStoredSubLevel(storageAcc, storageFolder, chunkPos, pointer);
        } catch (IOException e) {
            return null;
        }
    }

    private static @Nullable SubLevelData readStoredSubLevel(SubLevelStorageAccessor storageAcc,
            Path storageFolder, ChunkPos chunkPos, SavedSubLevelPointer pointer) throws IOException {
        int regionX = chunkPos.getRegionX();
        int regionZ = chunkPos.getRegionZ();
        CompoundTag tag;
        SubLevelStorageFile cached = storageAcc.dimblend$getStorageCache()
                .get(SectionPos.asLong(regionX, pointer.storageIndex(), regionZ));
        if (cached != null) {
            tag = cached.read(pointer.subLevelIndex());
        } else {
            Path slvlsPath = storageFolder.resolve(storageFileName(regionX, regionZ, pointer.storageIndex())
                    + SubLevelStorageFile.FILE_EXTENSION);
            if (Files.notExists(slvlsPath)) {
                return null;
            }
            try (SubLevelStorageFile file =
                         new SubLevelStorageFile(slvlsPath, externalDirectory(storageFolder, regionX, regionZ))) {
                tag = file.read(pointer.subLevelIndex());
            }
        }
        if (tag == null) {
            return null;
        }

        SubLevelData data = SubLevelSerializer.fromData(tag);
        BoundingBox3d bounds = data.bounds();
        if (bounds.minX == 0.0 && bounds.minY == 0.0 && bounds.minZ == 0.0
                && bounds.maxX == 0.0 && bounds.maxY == 0.0 && bounds.maxZ == 0.0) {
            Vector3d position = data.pose().position();
            bounds.set(position.x, position.y, position.z, position.x, position.y, position.z).expand(1.0D);
        }
        data.setOriginLoadedChunk(chunkPos);
        return data;
    }

    /** {@code r.<regionX>.<regionZ>.<storageIndex>} — the stem Sable uses for one storage file. */
    private static String storageFileName(int regionX, int regionZ, int storageIndex) {
        return "r." + regionX + "." + regionZ + "." + storageIndex;
    }

    /**
     * External-chunk directory of one region's storage files: Sable's
     * {@code SubLevelStorage#getExternalPath(chunkPos)} appends {@code .r}, and that is the path its own
     * {@code SubLevelStorageFile} handles are built with.
     */
    private static Path externalDirectory(Path storageFolder, int regionX, int regionZ) {
        return storageFolder.resolve("r." + regionX + "." + regionZ + ".r");
    }

    static Set<HoldingEntry> selectEntriesForPurge(
            Map<UUID, HoldingEntry> entriesByUuid,
            Predicate<UUID> loadedOrTicketed,
            int targetRegionX,
            int targetRegionZ,
            LongSet terrainRegionsRemaining,
            LongPredicate protectedRegion,
            SableStructureProtection.View protection) {
        if (entriesByUuid.isEmpty()) {
            return Set.of();
        }
        Map<UUID, Set<UUID>> adjacency = holdingAdjacency(entriesByUuid.values());

        long targetRegionKey = RegionPurgePlanner.key(targetRegionX, targetRegionZ);
        Set<UUID> visited = new HashSet<>();
        Set<HoldingEntry> selected = new LinkedHashSet<>();

        for (UUID start : entriesByUuid.keySet()) {
            if (!visited.add(start)) {
                continue;
            }
            List<HoldingEntry> component = new ArrayList<>();
            boolean blocked = false;
            boolean missingMember = false;
            ArrayDeque<UUID> queue = new ArrayDeque<>();
            queue.add(start);
            while (!queue.isEmpty()) {
                UUID cur = queue.poll();
                if (loadedOrTicketed.test(cur) || protection.protectsMember(cur)) {
                    blocked = true;
                }
                HoldingEntry entry = entriesByUuid.get(cur);
                if (entry != null) {
                    component.add(entry);
                } else {
                    missingMember = true;
                }
                Set<UUID> neighbors = adjacency.get(cur);
                if (neighbors != null) {
                    for (UUID next : neighbors) {
                        if (visited.add(next)) {
                            queue.add(next);
                        }
                    }
                }
            }
            if (missingMember || blocked || component.isEmpty()) {
                continue;
            }
            // Retest the stored tag before modifying holding storage.
            if (isProtectedComponent(protection, component)) {
                continue;
            }

            LongArrayList poseKeys = new LongArrayList(component.size());
            LongArrayList holdingKeys = new LongArrayList(component.size());
            for (HoldingEntry entry : component) {
                Vector3dc pos = entry.data().pose().position();
                poseKeys.add(SableRegionPurgeMath.poseRegionKey(pos.x(), pos.z()));
                ChunkPos hcPos = entry.chunk().getChunkPos();
                holdingKeys.add(RegionPurgePlanner.key(hcPos.getRegionX(), hcPos.getRegionZ()));
            }
            if (poseKeys.longStream().anyMatch(protectedRegion)) {
                continue;
            }
            if (SableRegionPurgeMath.shouldPurgePoseChain(
                    poseKeys, holdingKeys, targetRegionKey, terrainRegionsRemaining)) {
                selected.addAll(component);
            }
        }
        return selected;
    }

    private static boolean clearPlotStateAndChunks(
            ServerLevel level,
            ServerSubLevelContainer container,
            SubLevelData data,
            @Nullable IOWorker entityWorker,
            @Nullable IOWorker poiWorker) {
        CompoundTag fullTag = data.fullTag();
        if (!fullTag.contains("plot", Tag.TAG_COMPOUND)) {
            return false;
        }
        CompoundTag plotTag = fullTag.getCompound("plot");
        int localPlotX = plotTag.getInt("plot_x");
        int localPlotZ = plotTag.getInt("plot_z");
        boolean clearedOccupancy = false;
        int side = 1 << container.getLogSideLength();
        if (localPlotX >= 0 && localPlotX < side && localPlotZ >= 0 && localPlotZ < side) {
            container.getOccupancy().clear(container.getIndex(localPlotX, localPlotZ));
            clearedOccupancy = true;
        }
        int globalPlotX = localPlotX + container.getOrigin().x;
        int globalPlotZ = localPlotZ + container.getOrigin().y;
        int logPlotSize = container.getLogPlotSize();

        if (plotTag.contains("chunks", Tag.TAG_COMPOUND)) {
            CompoundTag chunksTag = plotTag.getCompound("chunks");
            for (String key : chunksTag.getAllKeys()) {
                long packedLocal;
                try {
                    packedLocal = Long.parseLong(key);
                } catch (NumberFormatException ignored) {
                    continue;
                }
                ChunkPos globalPlotChunk = new ChunkPos(
                        ChunkPos.getX(packedLocal) + (globalPlotX << logPlotSize),
                        ChunkPos.getZ(packedLocal) + (globalPlotZ << logPlotSize));
                // Stored plot offsets must never authorize writes into world terrain.
                if (!SableCompanion.INSTANCE.isInPlotGrid(level, globalPlotChunk.x, globalPlotChunk.z)) {
                    continue;
                }
                if (entityWorker != null) {
                    entityWorker.store(globalPlotChunk, null);
                }
                if (poiWorker != null) {
                    poiWorker.store(globalPlotChunk, null);
                }
                RegionMemoryPruner.prunePlotChunkPoi(level, globalPlotChunk);
            }
        }
        return clearedOccupancy;
    }

    private static void detargetTrackingPoints(
            SubLevelTrackingPointSavedData tracking,
            HoldingEntry entry,
            @Nullable GlobalSavedSubLevelPointer ptr) {
        for (Map.Entry<UUID, TrackingPoint> tpEntry : tracking.getAllTrackingPoints()) {
            TrackingPoint tp = tpEntry.getValue();
            if (!tp.inSubLevel()) {
                continue;
            }
            boolean matchId = entry.uuid().equals(tp.subLevelID());
            boolean matchPtr = ptr != null && ptr.equals(tp.lastSavedSubLevelPointer());
            if (matchId || matchPtr) {
                Vector3d worldPos = entry.data().pose().transformPosition(new Vector3d(tp.point()));
                tracking.setTrackingPoint(
                        tpEntry.getKey(),
                        new TrackingPoint(false, null, null, worldPos, null));
            }
        }
    }

    private static void persistModifiedChunks(
            Set<HoldingCandidateChunk> modifiedChunks,
            SubLevelHoldingChunkMapAccessor mapAcc,
            SubLevelStorage storage) {
        for (HoldingCandidateChunk mc : modifiedChunks) {
            SubLevelHoldingChunk chunk = mc.chunk();
            ChunkPos hcPos = chunk.getChunkPos();
            long hcKey = hcPos.toLong();
            if (chunk.isEmpty()) {
                storage.attemptRemoveHoldingChunk(hcPos);
                if (mc.inMemory()) {
                    mapAcc.dimblend$getLoadedHoldingChunks().remove(hcKey);
                    mapAcc.dimblend$getDirtyHoldingChunks().remove(hcKey);
                    mapAcc.dimblend$getQueuedUnloads().remove(hcPos);
                }
            } else {
                storage.attemptSaveHoldingChunk(hcPos, chunk);
                if (mc.inMemory()) {
                    mapAcc.dimblend$getDirtyHoldingChunks().remove(hcKey);
                }
            }
        }
    }

    private static void flushAndPruneEmptyFiles(
            SubLevelStorage storage,
            SubLevelStorageAccessor storageAcc,
            Path storageFolder,
            LongSet targetRegionKeys) {
        try {
            storage.flush();
        } catch (IOException e) {
            LOGGER.warn("dimblend purge: failed flushing Sable storage", e);
        }

        LongOpenHashSet emptyRegionKeys = new LongOpenHashSet();
        var storageIter = storageAcc.dimblend$getStorageCache().long2ObjectEntrySet().iterator();
        while (storageIter.hasNext()) {
            SubLevelStorageFile file = storageIter.next().getValue();
            if (file.isEmpty()) {
                file.delete();
                storageIter.remove();
            }
        }

        var regionIter = storageAcc.dimblend$getRegionCache().long2ObjectEntrySet().iterator();
        while (regionIter.hasNext()) {
            var entry = regionIter.next();
            SubLevelRegionFile file = entry.getValue();
            if (file.isEmpty()) {
                emptyRegionKeys.add(entry.getLongKey());
                file.delete();
                regionIter.remove();
            }
        }

        var targetIter = targetRegionKeys.iterator();
        while (targetIter.hasNext()) {
            long key = targetIter.nextLong();
            pruneTargetEmptyFiles(storage, storageAcc, storageFolder,
                    RegionPurgePlanner.keyX(key), RegionPurgePlanner.keyZ(key));
        }
        for (long key : emptyRegionKeys) {
            pruneEmptyStorageFilesOnDisk(
                    storageFolder, ChunkPos.getX(key), ChunkPos.getZ(key), storageAcc);
        }
    }

    private static void pruneTargetEmptyFiles(
            SubLevelStorage storage,
            SubLevelStorageAccessor storageAcc,
            Path storageFolder,
            int regionX,
            int regionZ) {
        long regionKey = ChunkPos.asLong(regionX, regionZ);
        SubLevelRegionFile cached = storageAcc.dimblend$getRegionCache().get(regionKey);
        if (cached != null) {
            if (cached.isEmpty()) {
                cached.delete();
                storageAcc.dimblend$getRegionCache().remove(regionKey);
            }
        } else {
            Path regionPath = storageFolder.resolve("r." + regionX + "." + regionZ + SubLevelRegionFile.FILE_EXTENSION);
            if (Files.exists(regionPath)) {
                Path externalPath = externalDirectory(storageFolder, regionX, regionZ);
                try {
                    SubLevelRegionFile file = new SubLevelRegionFile(regionPath, externalPath);
                    if (file.isEmpty()) {
                        file.delete();
                    } else {
                        file.close();
                    }
                } catch (IOException e) {
                    LOGGER.warn("dimblend purge: failed inspecting {} for empty cleanup", regionPath, e);
                }
            }
        }
        pruneEmptyStorageFilesOnDisk(storageFolder, regionX, regionZ, storageAcc);
    }

    private static void pruneEmptyStorageFilesOnDisk(
            Path storageFolder, int regionX, int regionZ, SubLevelStorageAccessor storageAcc) {
        if (!Files.isDirectory(storageFolder)) {
            return;
        }
        String prefix = "r." + regionX + "." + regionZ + ".";
        String glob = prefix + "*" + SubLevelStorageFile.FILE_EXTENSION;
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(storageFolder, glob)) {
            for (Path slvlsPath : stream) {
                String name = slvlsPath.getFileName().toString();
                int indexStart = prefix.length();
                int indexEnd = name.length() - SubLevelStorageFile.FILE_EXTENSION.length();
                if (indexEnd <= indexStart) {
                    continue;
                }
                int storageIndex;
                try {
                    storageIndex = Integer.parseInt(name.substring(indexStart, indexEnd));
                } catch (NumberFormatException ignored) {
                    continue;
                }
                long cacheKey = SectionPos.asLong(regionX, storageIndex, regionZ);
                if (storageAcc.dimblend$getStorageCache().containsKey(cacheKey)) {
                    continue;
                }
                SubLevelStorageFile file =
                        new SubLevelStorageFile(slvlsPath, externalDirectory(storageFolder, regionX, regionZ));
                if (file.isEmpty()) {
                    file.delete();
                } else {
                    file.close();
                }
            }
        } catch (IOException e) {
            LOGGER.warn("dimblend purge: failed pruning empty .slvls files for r.{}.{}", regionX, regionZ, e);
        }
    }
}
