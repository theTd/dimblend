package dimblend.spyglass.server;

import dimblend.spyglass.net.SpyglassSetMarkPayload;
import dimblend.spyglass.structure.StructureKey;
import dimblend.spyglass.structure.StructureOutline;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import javax.annotation.Nullable;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

/** Player marks and the last outline keys sent to each player. Owned by the server thread. */
final class SpyglassPlayerMarks {
    private final Map<UUID, Mark> marks = new HashMap<>();
    private final Map<UUID, Delivered> delivered = new HashMap<>();

    void recordDelivery(UUID player, ResourceKey<Level> dimension, List<StructureOutline> outlines) {
        delivered.put(player, new Delivered(dimension,
                outlines.stream().map(StructureOutline::key).collect(Collectors.toUnmodifiableSet())));
    }

    /** Returns the dimensions whose recipients need a new union. */
    Set<ResourceKey<Level>> update(UUID player, ResourceKey<Level> currentDimension, SpyglassSetMarkPayload payload) {
        if (payload.key().isEmpty()) {
            Mark removed = marks.remove(player);
            return removed == null ? Set.of() : Set.of(removed.dimension());
        }
        StructureKey key = payload.key().orElseThrow();
        Delivered snapshot = delivered.get(player);
        if (!currentDimension.equals(payload.dimension()) || snapshot == null
                || !snapshot.dimension().equals(currentDimension) || !snapshot.keys().contains(key)) {
            return Set.of();
        }
        Mark next = new Mark(currentDimension, key);
        Mark prior = marks.put(player, next);
        if (next.equals(prior)) {
            return Set.of();
        }
        if (prior == null || prior.dimension().equals(currentDimension)) {
            return Set.of(currentDimension);
        }
        return Set.of(prior.dimension(), currentDimension);
    }

    /** Keeps the mark on a same-dimension respawn and drops state from a previous dimension. */
    @Nullable
    ResourceKey<Level> arrive(UUID player, ResourceKey<Level> dimension) {
        Delivered snapshot = delivered.get(player);
        if (snapshot != null && !snapshot.dimension().equals(dimension)) {
            delivered.remove(player);
        }
        Mark mark = marks.get(player);
        if (mark != null && !mark.dimension().equals(dimension)) {
            marks.remove(player);
            return mark.dimension();
        }
        return null;
    }

    @Nullable
    ResourceKey<Level> remove(UUID player) {
        delivered.remove(player);
        Mark removed = marks.remove(player);
        return removed == null ? null : removed.dimension();
    }

    Set<StructureKey> otherMarks(UUID recipient, ResourceKey<Level> dimension) {
        Set<StructureKey> keys = new HashSet<>();
        marks.forEach((owner, mark) -> {
            if (!owner.equals(recipient) && mark.dimension().equals(dimension)) {
                keys.add(mark.key());
            }
        });
        return keys;
    }

    void clear() {
        marks.clear();
        delivered.clear();
    }

    private record Mark(ResourceKey<Level> dimension, StructureKey key) {
    }

    private record Delivered(ResourceKey<Level> dimension, Set<StructureKey> keys) {
    }
}
