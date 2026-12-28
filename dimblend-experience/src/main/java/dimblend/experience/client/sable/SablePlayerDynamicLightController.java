package dimblend.experience.client.sable;

import dev.ryanhcode.sable.companion.math.BoundingBox3dc;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Consumer;
import net.minecraft.world.phys.AABB;

/** Main-thread state. Only the immutable light sample is read by mesh workers. */
final class SablePlayerDynamicLightController<T> {
    private static final double DEADZONE = 0.35;
    private static final int INTERVAL = 3;
    // Sable drops tracking about one block up: 8 ticks for a plain jump, up to 24 with Jump Boost II
    // plus a mid-air jump.
    private static final int JUMP_GRACE = 30;
    private static final double NEAR_HORIZONTAL = 0.5;
    // Covers the 3.75-block peak of the same jump above a flat, roofless car.
    private static final double NEAR_VERTICAL = 4.0;
    // SDL samples block centres within 7.75 blocks. Include the adjacent face/AO sample.
    private static final double REACH = 7.75 + 1;
    private static final Sample OFF = new Sample(0, 0, 0, 0);

    record Sample(double x, double y, double z, int light) {}
    record Section(int x, int y, int z) {}
    record Bounds(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {}

    private final Set<Section> tracked = new HashSet<>();
    private final Set<Section> pending = new HashSet<>();
    private volatile Sample sample = OFF;
    private T carriage;
    private Bounds bounds;
    private int missingTicks;
    private int ticksSinceMove;

    Sample sample() {
        return sample;
    }

    T carriage() {
        return carriage;
    }

    static boolean isNearCarriage(BoundingBox3dc carriage, AABB player) {
        return carriage.intersects(player.inflate(NEAR_HORIZONTAL, NEAR_VERTICAL, NEAR_HORIZONTAL));
    }

    T resolve(T current, boolean airborneNearPrevious) {
        if (current != null) {
            missingTicks = 0;
            return current;
        }
        return airborneNearPrevious && ++missingTicks <= JUMP_GRACE ? carriage : null;
    }

    void update(T current, Bounds plot, double x, double y, double z, int light) {
        if (current == null || light <= 0) {
            clear();
            return;
        }
        Sample old = sample;
        if (current == carriage && light == old.light && plot.equals(bounds)) {
            if (ticksSinceMove < INTERVAL) {
                ticksSinceMove++;
            }
            double dx = x - old.x, dy = y - old.y, dz = z - old.z;
            if (ticksSinceMove < INTERVAL || dx * dx + dy * dy + dz * dz < DEADZONE * DEADZONE) {
                return;
            }
        }
        ticksSinceMove = 0;
        carriage = current;
        bounds = plot;
        sample = new Sample(x, y, z, light);
        // Union of new and previously affected sections, even when multiple ticks precede a render.
        pending.addAll(tracked);
        tracked.clear();
        int x1 = Math.max(plot.minX >> 4, section(x - REACH));
        int y1 = Math.max(plot.minY >> 4, section(y - REACH));
        int z1 = Math.max(plot.minZ >> 4, section(z - REACH));
        int x2 = Math.min(plot.maxX >> 4, section(x + REACH));
        int y2 = Math.min(plot.maxY >> 4, section(y + REACH));
        int z2 = Math.min(plot.maxZ >> 4, section(z + REACH));
        for (int sx = x1; sx <= x2; sx++) {
            for (int sy = y1; sy <= y2; sy++) {
                for (int sz = z1; sz <= z2; sz++) {
                    tracked.add(new Section(sx, sy, sz));
                }
            }
        }
        pending.addAll(tracked);
    }

    private static int section(double position) {
        return (int) Math.floor(position) >> 4;
    }

    void clear() {
        sample = OFF;
        carriage = null;
        bounds = null;
        missingTicks = 0;
        pending.addAll(tracked);
        tracked.clear();
    }

    boolean dirty() {
        return !pending.isEmpty();
    }

    boolean flush(Consumer<Section> rebuild) {
        if (!dirty()) {
            return false;
        }
        pending.forEach(rebuild);
        pending.clear();
        return true;
    }
}
