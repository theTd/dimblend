package dimblend.purge;

import com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity;
import dev.ryanhcode.sable.api.SubLevelHelper;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.ticket.SubLevelLoadingTicketType;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dimblend.api.NonCrewCarriages;
import dimblend.mixin.sable.ServerSubLevelContainerAccessor;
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
        var tickets = (ServerSubLevelContainerAccessor) container;
        for (ServerSubLevel subLevel : container.getAllSubLevels()) {
            if (subLevel.isRemoved() || subLevel.getUniqueId() == null) {
                continue;
            }
            boolean protectedNest = NonCrewCarriages.isForceLoadProtected(level, subLevel.getUniqueId());
            // fullyLoad restores all plot chunks and their actors synchronously on the server
            // thread. At server tick end an allocated, empty plot may still be awaiting assembly.
            var plot = subLevel.getPlot();
            boolean plotReady = !plot.getLoadedChunks().isEmpty()
                    && plot.getBoundingBox() != null
                    && !BoundingBox3i.EMPTY.equals(plot.getBoundingBox());
            int bogeyCount = plotReady && !protectedNest ? countBogeysUpToMinimum(subLevel) : 0;
            var active = tickets.dimblend$getActiveTickets().get(subLevel);
            var saved = tickets.dimblend$getAllTickets().get(subLevel.getUniqueId());
            boolean hasDirectTicket = (active != null && !active.isEmpty())
                    || (saved != null && !saved.tickets().isEmpty());
            boolean withinTravelKeepWindow = bogeyCount >= BogeyForceLoadRules.MIN_PHYSICS_BOGEYS
                    && !hasDirectTicket && chainWithinTravelWindow(subLevel, travelWindow);

            switch (BogeyForceLoadRules.decide(
                    bogeyCount, plotReady, protectedNest, withinTravelKeepWindow, hasDirectTicket)) {
                case ENSURE_TICKET ->
                        container.addForceLoadTicket(subLevel, SubLevelLoadingTicketType.COMMAND_FORCED, Unit.INSTANCE);
                case REVOKE_DIRECT_TICKET -> RegionSablePurger.revokeDirectTickets(level, tickets, subLevel);
                case KEEP_AS_IS -> {
                }
            }
        }
    }

    private static boolean chainWithinTravelWindow(ServerSubLevel subLevel, SableTravelWindow travelWindow) {
        return RegionSablePurger.isWithinTravelWindow(subLevel, travelWindow)
                || SubLevelHelper.getLoadingDependencyChain(subLevel).stream().anyMatch(
                        member -> !member.isRemoved() && RegionSablePurger.isWithinTravelWindow(member, travelWindow));
    }

    private static int countBogeysUpToMinimum(ServerSubLevel subLevel) {
        int count = 0;
        for (var actor : subLevel.getPlot().getBlockEntityActors()) {
            if (actor instanceof PhysicsBogeyBlockEntity bogey && !bogey.isRemoved()) {
                count++;
                if (count == BogeyForceLoadRules.MIN_PHYSICS_BOGEYS) {
                    break;
                }
            }
        }
        return count;
    }
}
