package dimblend.experience.compat.simurail;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * E7' 无人值守刹车锁存的纯函数。
 * 速度单位与转向架 {@code visualSpeed} 一致（1 b/s = 1 m/s）。
 */
public final class TrainDeadmanMath {

    /** One bogey's absolute visualSpeed in m/s. */
    public record Probe(double speed) {
    }

    /** A loaded Sable carriage and its actual automatic-coupler connections. */
    public record Carriage(java.util.UUID id, List<java.util.UUID> partners, List<Probe> bogeys) {
    }

    /** A complete connected consist, retaining IDs for whole-consist brake/reset propagation. */
    public record Consist(List<UUID> carriageIds, List<Probe> bogeys) {
    }

    /** Connected components of the carriage graph, including carriages without bogeys as bridges. */
    public static List<Consist> cluster(List<Carriage> carriages) {
        int n = carriages.size();
        int[] parent = new int[n];
        java.util.Map<java.util.UUID, Integer> indices = new java.util.HashMap<>();
        for (int i = 0; i < n; i++) {
            parent[i] = i;
            indices.put(carriages.get(i).id(), i);
        }
        for (int i = 0; i < n; i++) {
            for (java.util.UUID partner : carriages.get(i).partners()) {
                Integer other = indices.get(partner);
                if (other != null) {
                    parent[find(parent, i)] = find(parent, other);
                }
            }
        }
        java.util.Map<Integer, List<Carriage>> groups = new java.util.LinkedHashMap<>();
        for (int i = 0; i < n; i++) {
            groups.computeIfAbsent(find(parent, i), key -> new ArrayList<>()).add(carriages.get(i));
        }
        List<Consist> consists = new ArrayList<>();
        for (List<Carriage> group : groups.values()) {
            List<UUID> ids = new ArrayList<>();
            List<Probe> bogeys = new ArrayList<>();
            for (Carriage carriage : group) {
                ids.add(carriage.id());
                bogeys.addAll(carriage.bogeys());
            }
            consists.add(new Consist(List.copyOf(ids), List.copyOf(bogeys)));
        }
        return consists;
    }

    /** 编组内是否存在超速车架（{@link TrainSpeedGateMath#isFast}）。 */
    public static boolean hasFast(List<Probe> group) {
        for (Probe probe : group) {
            if (TrainSpeedGateMath.isFast(probe.speed())) {
                return true;
            }
        }
        return false;
    }

    /**
     * 参与「玩家掉落检测」的车架：奖励车厢的车架一律不参与（2026-11-04 用户条目）。
     *
     * <p>奖励车厢是自带马达、拉杆一拉就自行往 x+ 走的可搜刮小车，没有司机值守这回事。
     * 若把它的车架算进这套判定，它自己的移动会被读成「编组在动且无人值守」，锁存当场把它刹死。
     * 它挂在玩家列车上时，列车自己的车架照旧判定速度，玩家站在奖励车厢上也算值守，
     * 锁存仍会传播到整个编组。
     */
    public static List<Probe> crewProbes(List<Probe> probes, boolean rewardWagon) {
        return rewardWagon ? List.of() : probes;
    }

    static boolean canAttend(boolean alive, boolean spectator) {
        return alive && !spectator;
    }

    static boolean isUnattended(Consist consist, Set<UUID> occupiedCarriages) {
        return hasFast(consist.bogeys()) && consist.carriageIds().stream().noneMatch(occupiedCarriages::contains);
    }

    /**
     * The unattended-brake grace window in ticks: {@code graceSeconds × 20} (20 TPS), rounded and
     * never negative. Zero means "latch on the very first scan", i.e. the pre-batch-1205 behaviour.
     */
    public static long graceTicks(double graceSeconds) {
        return Math.max(0L, Math.round(graceSeconds * 20.0D));
    }

    /**
     * Drops this consist's grace timers: someone got back on board, the consist fell to ≤4 m/s,
     * a raw redstone level changed on it, or the consist is already latched.
     */
    public static void clearGrace(Map<UUID, Long> unattendedSince, Consist consist) {
        for (UUID id : consist.carriageIds()) {
            unattendedSince.remove(id);
        }
    }

    /**
     * Advances the per-carriage unattended timers for one consist and reports whether its grace
     * window has now elapsed (i.e. the consist may latch this scan).
     *
     * <p>{@code unattendedSince} maps carriage UUID → the tick its current unattended streak
     * started; the caller owns it per level and drops unloaded carriages.
     *
     * <p>While the streak runs the whole group shares one start tick — the <b>latest</b> start of
     * its carriages ({@link Math#max}), and a carriage with no entry counts as starting now. That
     * {@code max} is deliberate: a carriage freshly coupled in, still attended by its own driver,
     * restarts the window for the merged consist instead of being braked the second it is hooked
     * on. Never use {@code min}: that would let a long-unattended car drag a just-attended one
     * straight into a latch.
     */
    public static boolean advanceGrace(Map<UUID, Long> unattendedSince, Consist consist,
                                       boolean unattended, boolean reset, boolean latched,
                                       long nowTick, long graceTicks) {
        List<UUID> ids = consist.carriageIds();
        if (ids.isEmpty()) {
            return false;
        }
        if (reset || latched || !unattended) {
            clearGrace(unattendedSince, consist);
            return false;
        }
        long groupStart = Long.MIN_VALUE;
        for (UUID id : ids) {
            // A carriage with no entry started being unattended right now, so it resets the group.
            groupStart = Math.max(groupStart, unattendedSince.getOrDefault(id, nowTick));
        }
        for (UUID id : ids) {
            unattendedSince.put(id, groupStart);
        }
        if (nowTick - groupStart >= graceTicks) {
            // The latch takes over from here, so the timers start over after any release.
            clearGrace(unattendedSince, consist);
            return true;
        }
        return false;
    }

    /** Initial observation establishes a baseline; any subsequent raw signal-level change is an edge. */
    public static boolean signalChanged(Integer previous, int current) {
        return previous != null && previous != current;
    }

    /**
     * Propagate a latch across current coupler connections. Any signal edge resets its entire
     * consist and takes precedence over any new latching in this update. Unrelated consists
     * retain their own state. Absent carriage IDs retain the latch until they return or the world unloads.
     */
    public static Set<UUID> updateLatches(Set<UUID> previous, List<Consist> consists,
                                         Set<UUID> signalChanges, Predicate<Consist> unattended) {
        Set<UUID> next = new HashSet<>(previous);
        for (Consist consist : consists) {
            boolean latched = consist.carriageIds().stream().anyMatch(previous::contains);
            boolean reset = consist.carriageIds().stream().anyMatch(signalChanges::contains);
            if (reset) {
                next.removeAll(consist.carriageIds());
            } else if (latched || unattended.test(consist)) {
                next.addAll(consist.carriageIds());
            }
        }
        return Set.copyOf(next);
    }

    private static int find(int[] parent, int i) {
        while (parent[i] != i) {
            parent[i] = parent[parent[i]];
            i = parent[i];
        }
        return i;
    }

    private TrainDeadmanMath() {
    }
}
