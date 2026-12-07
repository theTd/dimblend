package dimblend.experience.compat.simurail;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * 普通列车刹车声的纯状态机（批次 1204 · 需求 6）。
 *
 * <p>服务端每 tick 把「真实联挂编组」聚合为一个 {@link Group}：任一车架刹车强度
 * &gt; 1e-6 即信号 ON，速度取编组内最大 |visualSpeed|（m/s），任一车厢被锁存
 * （无人值守 8 s 宽限锁存 <b>或</b>龙追末影锁存，批次 1207 起两种都算）即 {@code latched}。
 * 本类只做状态迁移并产出 {@link Command}
 * （START 带新 epoch / STOP 带原 epoch），不碰世界、玩家、声音与网络，可被单测直接驱动。</p>
 *
 * <p>口径（IMPLEMENTATION_PLAN §2.6）：</p>
 * <ul>
 * <li>{@code ARMED}：信号 ON、速度严格 &gt; 4 m/s、无锁存、{@code TRAIN_SOUNDS}
 * 开启 → 发 START 并进入 {@code PLAYED}；ON 且速度 ≤ 4 保持 ARMED（之后第一次超过 4
 * 仍可起播）。</li>
 * <li>{@code PLAYED}：信号 OFF、速度严格 &lt; 2 m/s、被锁存、来源失效或声音被禁用
 * → 只发一次 STOP（客户端 20 tick 线性淡出）。只有真实普通信号 OFF 才回到 ARMED；
 * 持续 ON 期间跨过低速再提速、或跨过锁存解除，都留在 PLAYED（同一连续信号周期
 * 只响一次，绝不重播；素材自然播完同样不重播）。</li>
 * <li>正好 4.0 或 2.0 维持当前状态（严格不等号）。</li>
 * <li>编组并/拆按重叠车厢 UUID 继承状态：合并时保留最老的 epoch 并为被取代的
 * epoch 发 STOP；拆分时各段沿用同一 epoch，不重新起播。</li>
 * <li>短时卸载在同一 server level 生命周期内保留 PLAYED（宽限
 * {@link #DEFAULT_UNLOAD_GRACE_TICKS} tick），超时才发 STOP 并丢弃。</li>
 * </ul>
 */
public final class TrainBrakeSoundState {

    /** 起播速度：严格大于（复用无人值守刹车的 4 m/s 常量）。 */
    public static final double START_SPEED = TrainSpeedGateMath.SPEED_THRESHOLD;
    /** 淡出速度：严格小于。 */
    public static final double STOP_SPEED = TrainSpeedGateMath.BRAKE_SOUND_FADE_SPEED;
    /** 短时卸载宽限：40 tick（2 秒），覆盖区块卸载/重载与编组重进范围。 */
    public static final int DEFAULT_UNLOAD_GRACE_TICKS = 40;

    public enum Phase { ARMED, PLAYED }

    public enum Action { START, STOP }

    /** 同一车厢内一个转向架的本 tick 样本。 */
    public record Sample(boolean signal, double absSpeed) {
        public Sample {
            if (!Double.isFinite(absSpeed) || absSpeed < 0.0D) {
                throw new IllegalArgumentException("absSpeed must be finite and non-negative");
            }
        }
    }

    /**
     * 一个真实联挂编组（或未组装的单架回退）本 tick 的聚合输入。
     *
     * @param latched 编组内任一车厢被锁存——无人值守 8 s 宽限锁存或龙追末影锁存共用同一张
     *                锁存表，所以一个标志覆盖两种原因。为 true 时普通持续声既不起播，
     *                也会被 STOP（批次 1207 · 条目 16）
     */
    public record Group(List<UUID> carriages, List<Sample> samples, boolean latched) {
        public Group {
            carriages = List.copyOf(carriages);
            samples = List.copyOf(samples);
            if (carriages.isEmpty()) {
                throw new IllegalArgumentException("a brake sound group needs at least one carriage");
            }
            for (Sample sample : samples) {
                if (!Double.isFinite(sample.absSpeed())) {
                    throw new IllegalArgumentException("sample speed must be finite");
                }
            }
        }

        /** 任一车架给出有效普通刹车信号。 */
        public boolean signal() {
            for (Sample sample : samples) {
                if (sample.signal()) {
                    return true;
                }
            }
            return false;
        }

        /** 编组内最大 |visualSpeed|（m/s）。 */
        public double maxSpeed() {
            double max = 0.0D;
            for (Sample sample : samples) {
                max = Math.max(max, sample.absSpeed());
            }
            return max;
        }
    }

    /** 一次声音命令：START 用新 epoch 起播；STOP 只针对给定 epoch（重复投递幂等）。 */
    public record Command(Action action, long epoch, List<UUID> carriages) {
        public Command {
            carriages = List.copyOf(carriages);
            if (epoch <= 0L) {
                throw new IllegalArgumentException("epoch must be positive");
            }
        }
    }

    private static final class Track {
        final Set<UUID> carriages;
        Phase phase = Phase.ARMED;
        long epoch;
        boolean stopSent;
        long missingSince = -1L;

        Track(List<UUID> carriages) {
            this.carriages = new LinkedHashSet<>(carriages);
        }
    }

    /** Process-wide monotonic epoch allocator; a level reload never reuses an epoch. */
    private static long NEXT_EPOCH;

    private final int unloadGraceTicks;
    private final List<Track> tracks = new ArrayList<>();

    public TrainBrakeSoundState() {
        this(DEFAULT_UNLOAD_GRACE_TICKS);
    }

    public TrainBrakeSoundState(int unloadGraceTicks) {
        if (unloadGraceTicks < 0) {
            throw new IllegalArgumentException("unloadGraceTicks must be non-negative");
        }
        this.unloadGraceTicks = unloadGraceTicks;
    }

    /**
     * One aggregation pass: consume the current groups and return the sound commands.
     *
     * @param now     server game time (ticks)
     * @param groups  clustered real consists this tick; empty means "everything unloaded"
     * @param enabled {@code Config.TRAIN_SOUNDS}: false stops anything already audible
     */
    public List<Command> update(long now, List<Group> groups, boolean enabled) {
        List<Command> commands = new ArrayList<>();
        List<Track> previous = new ArrayList<>(this.tracks);
        Set<Track> claimed = Collections.newSetFromMap(new IdentityHashMap<>());
        List<Track> next = new ArrayList<>();

        for (Group group : groups) {
            List<Track> matching = new ArrayList<>();
            for (Track track : previous) {
                // A split lets one previous track feed several groups: matching is not exclusive.
                if (intersects(track.carriages, group.carriages())) {
                    matching.add(track);
                }
            }
            Track played = null;
            for (Track track : matching) {
                if (track.phase == Phase.PLAYED && (played == null || track.epoch < played.epoch)) {
                    played = track;
                }
            }
            Track track = new Track(group.carriages());
            if (played != null) {
                // A merge keeps the oldest token and fades the superseded ones out.
                track.phase = Phase.PLAYED;
                track.epoch = played.epoch;
                track.stopSent = played.stopSent;
                for (Track stale : matching) {
                    if (stale.phase == Phase.PLAYED && stale.epoch != played.epoch && !stale.stopSent) {
                        commands.add(new Command(Action.STOP, stale.epoch, List.copyOf(stale.carriages)));
                    }
                }
            }
            claimed.addAll(matching);
            next.add(track);
            evaluate(track, group, enabled, commands);
        }

        // A split may reuse one previous track twice; anything still unclaimed has unloaded.
        for (Track track : previous) {
            if (claimed.contains(track)) {
                continue;
            }
            if (track.phase != Phase.PLAYED) {
                continue; // armed tracks carry no sound; drop silently
            }
            if (track.missingSince < 0L || now < track.missingSince) {
                track.missingSince = now;
            }
            if (now - track.missingSince >= this.unloadGraceTicks) {
                if (!track.stopSent) {
                    commands.add(new Command(Action.STOP, track.epoch, List.copyOf(track.carriages)));
                }
                continue;
            }
            next.add(track);
        }

        this.tracks.clear();
        this.tracks.addAll(next);
        return commands;
    }

    /** Phase of the track currently holding this carriage, or null when it is unknown. */
    public Phase phaseOf(UUID carriageId) {
        for (Track track : this.tracks) {
            if (track.carriages.contains(carriageId)) {
                return track.phase;
            }
        }
        return null;
    }

    /** Epoch of the track currently holding this carriage (0 when ARMED / unknown). */
    public long epochOf(UUID carriageId) {
        for (Track track : this.tracks) {
            if (track.carriages.contains(carriageId)) {
                return track.epoch;
            }
        }
        return 0L;
    }

    /** Whether a STOP was already emitted for this carriage's current cycle. */
    public boolean stopSentFor(UUID carriageId) {
        for (Track track : this.tracks) {
            if (track.carriages.contains(carriageId)) {
                return track.stopSent;
            }
        }
        return false;
    }

    /** Drops all state without emitting anything (server level unload / stop). */
    public void clear() {
        this.tracks.clear();
    }

    private static void evaluate(Track track, Group group, boolean enabled, List<Command> commands) {
        boolean signal = group.signal();
        double speed = group.maxSpeed();
        if (track.phase == Phase.ARMED) {
            if (enabled && !group.latched() && signal && speed > START_SPEED) {
                track.phase = Phase.PLAYED;
                track.epoch = nextEpoch();
                track.stopSent = false;
                commands.add(new Command(Action.START, track.epoch, group.carriages()));
            }
            return;
        }
        if (!signal) {
            // A real normal-signal release is the only thing that re-arms the next cycle.
            if (!track.stopSent) {
                commands.add(new Command(Action.STOP, track.epoch, group.carriages()));
            }
            track.phase = Phase.ARMED;
            track.epoch = 0L;
            track.stopSent = false;
            return;
        }
        if (!enabled || group.latched() || speed < STOP_SPEED) {
            if (!track.stopSent) {
                commands.add(new Command(Action.STOP, track.epoch, group.carriages()));
                track.stopSent = true;
            }
        }
        // Staying ON at >= 2 m/s is the same cycle: the naturally finished audio never replays.
    }

    private static boolean intersects(Set<UUID> first, List<UUID> second) {
        for (UUID id : second) {
            if (first.contains(id)) {
                return true;
            }
        }
        return false;
    }

    private static synchronized long nextEpoch() {
        return ++NEXT_EPOCH;
    }
}
