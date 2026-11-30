package dimblend.experience.compat.simurail;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.resources.ResourceKey;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

final class TrainBrakeEdgeDeduplicator {
    private static final long WINDOW_TICKS = 5L;
    private static final double RADIUS_SQUARED =
            TrainBrakeBroadcast.BROADCAST_RADIUS * TrainBrakeBroadcast.BROADCAST_RADIUS;

    private record Edge(SoundEvent event, long tick, Vec3 position) {}

    private final Map<ResourceKey<Level>, Edge> lastByDimension = new HashMap<>();

    synchronized boolean shouldBroadcast(ResourceKey<Level> dimension, Vec3 position, SoundEvent event, long tick) {
        Edge previous = lastByDimension.get(dimension);
        if (previous != null && event.equals(previous.event())
                && tick >= previous.tick() && tick - previous.tick() <= WINDOW_TICKS
                && previous.position().distanceToSqr(position) <= RADIUS_SQUARED) {
            return false;
        }
        lastByDimension.put(dimension, new Edge(event, tick, position));
        return true;
    }

    synchronized void clearDimension(ResourceKey<Level> dimension) {
        lastByDimension.remove(dimension);
    }

    synchronized void clear() {
        lastByDimension.clear();
    }
}
