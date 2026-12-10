package dimblend.blocks.compat.create.pullswitch;

import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Which switches a player is currently holding, so a single client release packet can end all of them.
 *
 * <p><b>Why an index instead of a {@code BlockPos} in the packet.</b> A player can pull two rings at once (left and
 * right hand reach, or two adjacent switches), and a switch living in a Sable moving train is addressed by sub-level
 * UUID plus plot coordinates, not by a world position. The release packet therefore carries no position at all: the
 * server remembers every {@link PullRingSwitchBlockEntity} this player pulled and trims exactly those.</p>
 *
 * <p>Identity sets matter here: a block entity is equal only to itself, and two sub-level copies of the same switch
 * must never collapse into one entry.</p>
 */
public final class PullRingSwitchActiveHolds {
    private static final Map<UUID, Set<PullRingSwitchBlockEntity>> HOLDS = new HashMap<>();

    private PullRingSwitchActiveHolds() {
    }

    public static void register(UUID player, PullRingSwitchBlockEntity blockEntity) {
        HOLDS.computeIfAbsent(player, key -> Collections.newSetFromMap(new IdentityHashMap<>())).add(blockEntity);
    }

    public static void unregister(UUID player, PullRingSwitchBlockEntity blockEntity) {
        Set<PullRingSwitchBlockEntity> blockEntities = HOLDS.get(player);
        if (blockEntities == null) {
            return;
        }
        blockEntities.remove(blockEntity);
        if (blockEntities.isEmpty()) {
            // Drop the empty key, otherwise every player that ever pulled a ring leaks an entry until shutdown.
            HOLDS.remove(player);
        }
    }

    /** Applies a client release to every switch this player still holds. */
    public static void releaseAll(UUID player) {
        // Detach the whole index entry up front. A hold must never outlive the release that ended it: once the chunk
        // has left BLOCK_TICKING there is no tick() left to prune it, and a disconnecting or dimension-changing
        // player would otherwise keep this UUID and every BlockEntity reference alive until shutdown. A later pull
        // simply registers again.
        Set<PullRingSwitchBlockEntity> blockEntities = HOLDS.remove(player);
        if (blockEntities == null) {
            return;
        }
        // The switches below still need their tail trimmed; a removed one has nothing left to trim.
        for (PullRingSwitchBlockEntity blockEntity : List.copyOf(blockEntities)) {
            if (blockEntity.isRemoved()) {
                continue;
            }
            blockEntity.release(player);
        }
    }

    /** Whether the static index still lists a hold for {@code player}; GameTests use it to prove the entry is gone. */
    public static boolean isTracking(UUID player) {
        return HOLDS.containsKey(player);
    }

    public static void clear() {
        HOLDS.clear();
    }
}
