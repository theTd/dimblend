package dimblend.coop;

import it.unimi.dsi.fastutil.longs.Long2IntMap;
import it.unimi.dsi.fastutil.longs.Long2IntMaps;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Predicate;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;

/**
 * Chunk tickets for the train a player is waiting for. Sable only brings a stored train back when
 * every chunk under its whole chain of cars is block-ticking, and one player's own tickets do not
 * reach the far end of a long train.
 *
 * <p>Every ticket is owned by one lease per player object, and every lease ends: on settling, on
 * logout, on a dimension change or when the server stops.</p>
 */
final class TrainRelogTickets {
    /** Region ticket distances: how far the chunk is raised above merely being loaded. */
    static final int LOADED = 0;
    static final int BLOCK_TICKING = 1;
    static final int ENTITY_TICKING = 2;

    /**
     * Longest time the tickets outlive boarding. Sable unloads the whole chain, with the player on
     * it, as soon as one car leaves the ticking chunks. {@code BogeyForceLoadReconciler} takes over
     * with Sable's own force-load ticket, but only looks every 20 ticks.
     */
    static final int HANDOFF_TICKS = 40;

    // The value is the entity id: unlike the UUID it tells a player from their next login.
    private static final TicketType<Integer> TYPE = TicketType.create("dimblend:train_relog", Integer::compare);
    private static final Map<ServerPlayer, Lease> LEASES = new HashMap<>();

    private TrainRelogTickets() {}

    private static final class Lease {
        private final ServerLevel level;
        private final int owner;
        private Long2IntMap chunks = Long2IntMaps.EMPTY_MAP;
        /** Ticks left after boarding; negative while still waiting. */
        private int handoff = -1;

        private Lease(ServerPlayer player) {
            this.level = player.serverLevel();
            this.owner = player.getId();
        }

        /** Add before removing, so a chunk whose distance changes is never without a ticket. */
        private void replace(Long2IntMap wanted) {
            Long2IntMap held = this.chunks;
            this.chunks = wanted;
            for (Long2IntMap.Entry entry : wanted.long2IntEntrySet()) {
                if (!held.long2IntEntrySet().contains(entry)) {
                    this.level.getChunkSource().addRegionTicket(TYPE, new ChunkPos(entry.getLongKey()),
                            entry.getIntValue(), this.owner);
                }
            }
            for (Long2IntMap.Entry entry : held.long2IntEntrySet()) {
                if (!wanted.long2IntEntrySet().contains(entry)) {
                    this.level.getChunkSource().removeRegionTicket(TYPE, new ChunkPos(entry.getLongKey()),
                            entry.getIntValue(), this.owner);
                }
            }
        }
    }

    /** Hold exactly these chunks for a waiting player, given as chunk to region ticket distance. */
    static void hold(ServerPlayer player, Long2IntMap wanted) {
        LEASES.computeIfAbsent(player, Lease::new).replace(wanted);
    }

    /** The player is aboard: keep the tickets until the train is force-loaded, but not for long. */
    static void handOff(ServerPlayer player) {
        Lease lease = LEASES.get(player);
        if (lease != null) {
            lease.handoff = HANDOFF_TICKS;
        }
    }

    static void release(ServerPlayer player) {
        Lease lease = LEASES.remove(player);
        if (lease != null) {
            lease.replace(Long2IntMaps.EMPTY_MAP);
        }
    }

    static void releaseAll() {
        LEASES.values().forEach(lease -> lease.replace(Long2IntMaps.EMPTY_MAP));
        LEASES.clear();
    }

    static void tickHandoffs(Predicate<ServerPlayer> trainStaysLoaded) {
        LEASES.entrySet().removeIf(entry -> {
            Lease lease = entry.getValue();
            if (lease.handoff < 0) {
                return false;
            }
            if (lease.handoff-- > 0 && entry.getKey().serverLevel() == lease.level
                    && !trainStaysLoaded.test(entry.getKey())) {
                return false;
            }
            lease.replace(Long2IntMaps.EMPTY_MAP);
            return true;
        });
    }
}
