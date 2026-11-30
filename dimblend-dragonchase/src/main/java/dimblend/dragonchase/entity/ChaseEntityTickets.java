package dimblend.dragonchase.entity;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;

/**
 * Expiring {@code ENTITY_TICKING} region tickets for {@link ChaseDragon} and {@link ChaseFireball}.
 *
 * <p>Sable's {@code PhysicsChunkTicketManager#inhabitChunk} only places a radius-0
 * {@code ENTITY_TICKING} ticket on the nest sub-level's own 1-2 chunks. Because the chase gap is
 * 128-512+ blocks (8-32+ chunks, routinely beyond the server's {@code simulation-distance}), the
 * dragon (spawning 64 blocks behind the nest, swaying {@code z = +-32}, orbiting at {@code r =
 * 40..60}, retreating toward the train to attack, or catching back up) and its fireballs would
 * otherwise leave {@code DistanceManager#inEntityTickingRange} and stop ticking or unload to chunk
 * NBT while the nest keeps fleeing.
 *
 * <p>Radius 3 sets ticket level {@code 33 - 3 = 30}, keeping a 3x3 chunk window in
 * {@code ENTITY_TICKING} ({@code <= 31}) and a 7x7 ring in {@code FULL} ({@code <= 33}, satisfying
 * {@code ChunkMap#prepareEntityTickingChunk}'s 5x5 requirement asynchronously without blocking the
 * server thread). The 40-tick timeout cleans up automatically after departure or removal.
 */
public final class ChaseEntityTickets {
    private static final int TIMEOUT = 40;
    public static final TicketType<UUID> TICKET_TYPE =
            TicketType.create("dimblend_dragonchase", UUID::compareTo, TIMEOUT);
    private static final int ENTITY_TICKING_RADIUS = 3;
    private static final Map<ServerLevel, Map<UUID, Map<ChunkPos, Long>>> TICKETS = new WeakHashMap<>();

    static void keepTicking(ServerLevel level, UUID owner, Vec3 pos) {
        ChunkPos chunk = new ChunkPos(
                SectionPos.blockToSectionCoord(pos.x),
                SectionPos.blockToSectionCoord(pos.z));
        keepTicking(level, owner, chunk);
    }

    public static void keepTicking(ServerLevel level, Entity entity) {
        keepTicking(level, entity.getUUID(), entity);
    }

    static void keepTicking(ServerLevel level, UUID owner, Entity entity) {
        ChunkPos current = entity.chunkPosition();
        keepTicking(level, owner, current);
        Vec3 vel = entity.getDeltaMovement();
        if (vel.horizontalDistanceSqr() > 1.0E-4D) {
            ChunkPos ahead = new ChunkPos(
                    SectionPos.blockToSectionCoord(entity.getX() + vel.x * 8.0D),
                    SectionPos.blockToSectionCoord(entity.getZ() + vel.z * 8.0D));
            if (!ahead.equals(current)) {
                keepTicking(level, owner, ahead);
            }
        }
    }

    private static void keepTicking(ServerLevel level, UUID owner, ChunkPos chunk) {
        Map<ChunkPos, Long> chunks = TICKETS.computeIfAbsent(level, ignored -> new HashMap<>())
                .computeIfAbsent(owner, ignored -> new HashMap<>());
        long now = level.getGameTime();
        chunks.values().removeIf(last -> now - last > TIMEOUT);
        chunks.put(chunk, now);
        level.getChunkSource().addRegionTicket(TICKET_TYPE, chunk, ENTITY_TICKING_RADIUS, owner);
    }

    public static void releaseChase(ServerLevel level, UUID owner) {
        Map<UUID, Map<ChunkPos, Long>> owners = TICKETS.get(level);
        if (owners != null && owner != null) {
            Map<ChunkPos, Long> chunks = owners.remove(owner);
            if (chunks != null) {
                removeTickets(level, owner, chunks);
            }
        }
    }

    public static void clear(ServerLevel level) {
        Map<UUID, Map<ChunkPos, Long>> owners = TICKETS.remove(level);
        if (owners != null) {
            owners.forEach((owner, chunks) -> removeTickets(level, owner, chunks));
        }
    }

    private static void removeTickets(ServerLevel level, UUID owner, Map<ChunkPos, Long> chunks) {
        for (ChunkPos chunk : chunks.keySet()) {
            level.getChunkSource().removeRegionTicket(TICKET_TYPE, chunk, ENTITY_TICKING_RADIUS, owner);
        }
    }

    private ChaseEntityTickets() {
    }
}
