package dimblend.purge;

import com.crystaelix.simurail.content.automatic_coupler.AutomaticCouplerBlockEntity;
import com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.SubLevelHelper;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.ticket.SubLevelLoadingTicket;
import dev.ryanhcode.sable.api.sublevel.ticket.SubLevelLoadingTicketType;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dimblend.api.NonCrewCarriages;
import dimblend.purge.SableStructureProtectionRules.RegionRectangle;
import dimblend.mixin.sable.ServerSubLevelContainerAccessor;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Unit;

/** Optional bridge called from the rotating server tick when both Sable and Simurail are present. */
final class BogeyForceLoadReconciler {
    private BogeyForceLoadReconciler() {
    }

    static void reconcile(ServerLevel level, SableTravelWindow travelWindow) {
        var container = SubLevelContainer.getContainer(level);
        if (container == null) {
            return;
        }
        RegionSablePurger.ensureStructureObserver(level, container);
        var tickets = (ServerSubLevelContainerAccessor) container;
        SableStructureProtectionData protection = SableStructureProtection.data(level);
        long gameTime = level.getGameTime();
        Map<ServerSubLevel, Integer> readyBogeyCounts = new LinkedHashMap<>();
        for (ServerSubLevel subLevel : container.getAllSubLevels()) {
            if (subLevel.isRemoved() || subLevel.getUniqueId() == null) {
                continue;
            }
            UUID id = subLevel.getUniqueId();
            // fullyLoad restores all plot chunks and their actors synchronously on the server
            // thread. At server tick end an allocated, empty plot may still be awaiting assembly.
            var plot = subLevel.getPlot();
            if (plot.getLoadedChunks().isEmpty()
                    || plot.getBoundingBox() == null
                    || BoundingBox3i.EMPTY.equals(plot.getBoundingBox())) {
                continue;
            }
            int bogeyCount = countPhysicsBogeys(subLevel, SableStructureProtectionRules.MIN_STRUCTURE_PHYSICS_BOGEYS);
            readyBogeyCounts.put(subLevel, bogeyCount);
            if (SableStructureProtectionRules.isProtectedRoot(bogeyCount)) {
                recordProtectedStructure(level, container, protection, subLevel, bogeyCount, gameTime);
            } else {
                protection.removeRoot(id);
            }
        }
        for (Map.Entry<ServerSubLevel, Integer> entry : readyBogeyCounts.entrySet()) {
            ServerSubLevel subLevel = entry.getKey();
            UUID id = subLevel.getUniqueId();
            int bogeyCount = entry.getValue();
            boolean protectedRoot = SableStructureProtectionRules.isProtectedRoot(bogeyCount);
            boolean protectedNest = NonCrewCarriages.isForceLoadProtected(level, id);
            // Coupled members of a protected structure keep whatever ticket they already hold; the
            // root's own force-load expansion (the loading-dependency chain) keeps them loaded.
            boolean keepInPlace = protectedNest || (!protectedRoot && protection.protectsMember(id));
            var active = tickets.dimblend$getActiveTickets().get(subLevel);
            var saved = tickets.dimblend$getAllTickets().get(id);
            boolean hasDirectTicket;
            if (protectedRoot) {
                var commandTicket = new SubLevelLoadingTicket<>(SubLevelLoadingTicketType.COMMAND_FORCED, id, Unit.INSTANCE);
                hasDirectTicket = active != null && active.contains(commandTicket)
                        && saved != null && saved.tickets().contains(commandTicket);
            } else {
                hasDirectTicket = (active != null && !active.isEmpty())
                        || (saved != null && !saved.tickets().isEmpty());
            }
            boolean withinTravelKeepWindow = !protectedRoot && !keepInPlace && !hasDirectTicket
                    && bogeyCount >= BogeyForceLoadRules.MIN_PHYSICS_BOGEYS
                    && chainWithinTravelWindow(subLevel, travelWindow);

            switch (BogeyForceLoadRules.decide(
                    bogeyCount, true, keepInPlace, protectedRoot, withinTravelKeepWindow, hasDirectTicket)) {
                case ENSURE_TICKET ->
                        container.addForceLoadTicket(subLevel, SubLevelLoadingTicketType.COMMAND_FORCED, Unit.INSTANCE);
                case REVOKE_DIRECT_TICKET -> RegionSablePurger.revokeDirectTickets(level, tickets, subLevel);
                case KEEP_AS_IS -> {
                }
            }
        }
    }

    /**
     * Walks the live connection graph through loaded actors. Simurail's saved connection UUIDs
     * also identify unloaded partners, whose previously recorded coverage must be retained.
     */
    private static void recordProtectedStructure(ServerLevel level, ServerSubLevelContainer container,
            SableStructureProtectionData protection, ServerSubLevel root, int bogeys, long gameTime) {
        UUID rootId = root.getUniqueId();
        LongSet regions = new LongOpenHashSet();
        Set<RegionRectangle> rectangles = new LinkedHashSet<>();
        Set<UUID> members = new LinkedHashSet<>();
        ArrayDeque<UUID> pending = new ArrayDeque<>();
        members.add(rootId);
        pending.add(rootId);
        boolean missingMember = false;
        while (!pending.isEmpty()) {
            SubLevel member = container.getSubLevel(pending.remove());
            if (member == null || member.isRemoved()) {
                missingMember = true;
                continue;
            }
            var pose = member.logicalPose().position();
            var bounds = member.boundingBox();
            SableStructureProtectionRules.addCoveredRegions(regions, rectangles, pose.x(), pose.z(),
                    bounds.minX(), bounds.minZ(), bounds.maxX(), bounds.maxZ());
            if (member.getPlot().getLoadedChunks().isEmpty()) {
                missingMember = true;
                continue;
            }
            Set<UUID> links = new LinkedHashSet<>();
            for (var actor : member.getPlot().getBlockEntityActors()) {
                if (actor instanceof PhysicsBogeyBlockEntity bogey) {
                    if (!bogey.isRemoved()) {
                        SableStructureProtectionRules.addStoredConnections(links, bogey.saveWithId(level.registryAccess()));
                    }
                } else if (actor instanceof AutomaticCouplerBlockEntity coupler) {
                    if (!coupler.isRemoved()) {
                        SableStructureProtectionRules.addStoredConnections(links, coupler.saveWithId(level.registryAccess()));
                    }
                } else {
                    var dependencies = actor.sable$getConnectionDependencies();
                    if (dependencies != null) {
                        for (SubLevel dependency : dependencies) {
                            if (dependency != null && dependency.getUniqueId() != null) {
                                links.add(dependency.getUniqueId());
                            }
                        }
                    }
                }
            }
            for (UUID link : links) {
                if (members.add(link)) {
                    pending.add(link);
                }
            }
        }
        var previous = protection.consist(rootId);
        if (missingMember && previous != null) {
            members.addAll(previous.members());
            regions.addAll(previous.regions());
            rectangles.addAll(previous.rectangles());
        }
        SableStructureProtection.prunePlotGridRegions(regions, key -> RegionPurgeController.inSablePlotGrid(level, key));
        if (protection.upsert(rootId, members, regions, rectangles, bogeys, gameTime)) {
            RegionSablePurger.logProtectedStructure(rootId, members.size(), regions.size(), bogeys);
        }
    }

    private static boolean chainWithinTravelWindow(ServerSubLevel subLevel, SableTravelWindow travelWindow) {
        return RegionSablePurger.isWithinTravelWindow(subLevel, travelWindow)
                || SubLevelHelper.getLoadingDependencyChain(subLevel).stream().anyMatch(
                        member -> !member.isRemoved() && RegionSablePurger.isWithinTravelWindow(member, travelWindow));
    }

    private static int countPhysicsBogeys(ServerSubLevel subLevel, int cap) {
        int count = 0;
        for (var actor : subLevel.getPlot().getBlockEntityActors()) {
            if (actor instanceof PhysicsBogeyBlockEntity bogey && !bogey.isRemoved()) {
                if (++count >= cap) {
                    return count;
                }
            }
        }
        return count;
    }
}
