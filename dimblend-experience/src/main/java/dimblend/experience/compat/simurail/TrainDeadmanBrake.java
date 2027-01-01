package dimblend.experience.compat.simurail;

import com.crystaelix.simurail.content.automatic_coupler.AutomaticCouplerBlockEntity;
import com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity;
import com.simibubi.create.content.kinetics.KineticNetwork;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.SableCompanion;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dimblend.api.NonCrewCarriages;
import dimblend.experience.Config;
import dimblend.experience.advancement.GuideAdvancements;
import dimblend.experience.exploration.RotatingDimension;
import dimblend.experience.reward.RewardWagonSites;
import dimblend.experience.mixin.compat.simurail.AutomaticCouplerPartnerAccessor;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * E7': emergency brake for unattended moving consists in rotating.
 * Bogey ticks only collect samples. The level's post-tick scans a complete fleet, using actual
 * carriage/coupler topology and current Sable player attachments.
 * Latches are scoped to connected consists; any raw redstone level change resets that whole consist.
 *
 * <p>Batch 1205: the unattended latch waits {@code trainDeadmanGraceSeconds} (default 8 s,
 * 0 = immediate) after a fast consist loses every onboard player. The wait is per carriage (so a
 * re-coupled, still-attended carriage restarts the whole group's window via max-of-starts) and
 * completely silent — no action bar, no warning sound. The Dragon Chase ender latch
 * ({@link #latchConsist}) deliberately bypasses it and stays instant.
 */
public final class TrainDeadmanBrake {
    private static final int CHECK_INTERVAL_TICKS = 10;

    // Only the latch is read by the physics thread. All other state belongs to the server thread.
    private static final Map<ResourceKey<Level>, Set<UUID>> LATCHED = new ConcurrentHashMap<>();
    /**
     * The carriages of this table that the ender brake (dimblend.api.TrainBrakeService) latched.
     *
     * <p>They share {@link #LATCHED} so that every latch effect — forced full brake, forced
     * network overload, client purple particles, 0.5-pitch announcement — is literally the
     * unattended brake's. The second set exists so that turning the unattended brake off, or its
     * sampling gate, cannot silently disarm a running Dragon Chase.
     */
    private static final Map<ResourceKey<Level>, Set<UUID>> ENDER_LATCHED = new ConcurrentHashMap<>();
    /**
     * 末影锁存代（per-carriage generation token）：只有在「该车厢从无到有进入
     * {@link #ENDER_LATCHED}」的上升沿才分配一个新的非零 long；持续锁存保持原代；
     * 解除/卸载/停服即删。龙息幕墙用它区分「同一车同一坐标的下一轮锁存」，
     * 见 {@code dimblend.api.TrainBrakeService#enderBrakeToken}。
     */
    private static final Map<ResourceKey<Level>, Map<UUID, Long>> ENDER_TOKENS = new ConcurrentHashMap<>();
    /** Server thread only; process-wide monotonic so a level reload never reuses a token. */
    private static long NEXT_ENDER_TOKEN;
    private static final Map<ServerLevel, Fleet> FLEETS = new IdentityHashMap<>();
    /**
     * 普通刹车持续声的逐架采样（服务端主线程；{@link TrainBrakeBroadcast} 每 tick 聚合成
     * 真实联挂编组）。与无人值守刹车的 {@link Fleet} 分开：后者只在 rotating / 末影锁存
     * 维度采样，刹车声需要所有维度都工作。
     */
    private static final Map<ServerLevel, Map<PhysicsBogeyBlockEntity, BrakeSample>> BRAKE_SAMPLES =
            new IdentityHashMap<>();
    /**
     * 锁存强制过载的 per-bogey 强制 impact 表（服务端权威；MRV 钩子只读本表、
     * 不在钩子内反算——calculateStressApplied 会被网络更新重入调用，读网络容量
     * （calculateCapacity 会顺手剔除失效 source，javap 核实）不干净，故反算收敛在
     * 锁存变化/扫描时的服务端主线程，见 spec E7'）。ConcurrentHashMap：网络账本
     * 重缓存路径与主线程并发读安全；键随 purge 路径（解除/卸载/失效）清。
     */
    private static final Map<PhysicsBogeyBlockEntity, Float> FORCED_IMPACTS = new ConcurrentHashMap<>();

    private record Sample(double speed, int signal, long tick) {
    }

    private record BrakeSample(double speed, boolean signal, long tick) {
    }

    private static final class Fleet {
        final Map<PhysicsBogeyBlockEntity, Sample> samples = new WeakHashMap<>();
        final Map<PhysicsBogeyBlockEntity, Integer> lastSignal = new WeakHashMap<>();
        /**
         * 无人值守宽限计时（per-carriage，carriage UUID → 本段连续无人值守的起始 tick）。
         * 与 {@link #FLEETS} 同生命周期：维度卸载、停服、关开关、编组解散/车厢卸载即清。
         */
        final Map<UUID, Long> unattendedSince = new HashMap<>();
    }

    /** Called only when Simurail (and its required Sable dependency) is installed. */
    public static void register() {
        NeoForge.EVENT_BUS.addListener(TrainDeadmanBrake::onLevelTick);
        NeoForge.EVENT_BUS.addListener(TrainDeadmanBrake::onLevelUnload);
        NeoForge.EVENT_BUS.addListener(TrainDeadmanBrake::onServerStopped);
    }

    public static void onBogeyServerTick(PhysicsBogeyBlockEntity bogey, double speed, int signal) {
        if (!(bogey.getLevel() instanceof ServerLevel level)) {
            return;
        }
        // Normally rotating-only and switch-gated. An ender latch also samples its dimension, so
        // its release rule (any raw redstone level change on the consist) still applies when the
        // unattended brake itself is off; the scan below stays rotating-only either way.
        if (enderLatched(level.dimension()).isEmpty()
                && (!RotatingDimension.is(level) || !Config.TRAIN_DEADMAN_BRAKE.get())) {
            return;
        }
        FLEETS.computeIfAbsent(level, key -> new Fleet()).samples.put(bogey,
                new Sample(speed, signal, level.getGameTime()));
    }

    /** Server thread: the brake sound mixin records one lightweight sample per bogey tick. */
    public static void onBogeyBrakeSample(PhysicsBogeyBlockEntity bogey, double speed, boolean signal) {
        if (!(bogey.getLevel() instanceof ServerLevel level)) {
            return;
        }
        BRAKE_SAMPLES.computeIfAbsent(level, key -> new WeakHashMap<>())
                .put(bogey, new BrakeSample(Math.abs(speed), signal, level.getGameTime()));
    }

    /**
     * The clustered real consists of this level, aggregated for the sustained brake sound.
     *
     * <p>Same topology authority as the deadman scan: cluster by the automatic couplers' real
     * partner IDs (bogey-less carriages bridge, absent partners never load), exclude the
     * chase/reward non-crew cars' own samples, and keep a standalone single-bogey fallback for
     * unassembled bogeys. A consist that is only non-crew cars contributes no group, so a chase
     * car can never merge into the player's train and trigger its brake sound.</p>
     */
    static List<TrainBrakeSoundState.Group> brakeSoundGroups(ServerLevel level) {
        Map<PhysicsBogeyBlockEntity, BrakeSample> samples = BRAKE_SAMPLES.get(level);
        if (samples == null) {
            return List.of();
        }
        long now = level.getGameTime();
        samples.entrySet().removeIf(entry -> {
            PhysicsBogeyBlockEntity bogey = entry.getKey();
            BrakeSample sample = entry.getValue();
            return bogey.isRemoved() || bogey.getLevel() != level
                    || now < sample.tick() || now - sample.tick() > 1;
        });
        if (samples.isEmpty()) {
            return List.of();
        }

        Map<UUID, double[]> aggregates = new HashMap<>(); // [max |speed|, 1.0 when any signal]
        List<TrainBrakeSoundState.Group> standalone = new ArrayList<>();
        for (var entry : samples.entrySet()) {
            PhysicsBogeyBlockEntity bogey = entry.getKey();
            BrakeSample sample = entry.getValue();
            SubLevel carriage = Sable.HELPER.getContaining(bogey);
            if (carriage == null || carriage.isRemoved()) {
                // Unassembled single bogey: its own group, never merged with a neighbour.
                standalone.add(new TrainBrakeSoundState.Group(
                        List.of(new UUID(0L, bogey.getBlockPos().asLong())),
                        List.of(new TrainBrakeSoundState.Sample(sample.signal(), sample.speed())),
                        false));
                continue;
            }
            double[] aggregate = aggregates.computeIfAbsent(carriage.getUniqueId(),
                    key -> new double[] {0.0D, 0.0D});
            aggregate[0] = Math.max(aggregate[0], sample.speed());
            if (sample.signal()) {
                aggregate[1] = 1.0D;
            }
        }

        Set<UUID> chaseCars = NonCrewCarriages.ids(level);
        Set<UUID> nonCrew = new HashSet<>(RewardWagonSites.get(level).subLevelIds());
        nonCrew.addAll(chaseCars);
        var container = SubLevelContainer.getContainer(level);
        List<TrainDeadmanMath.Carriage> carriages = new ArrayList<>();
        if (container != null) {
            for (SubLevel carriage : container.getAllSubLevels()) {
                if (carriage.isRemoved()) {
                    continue;
                }
                carriages.add(new TrainDeadmanMath.Carriage(
                        carriage.getUniqueId(), partnersOf(carriage), List.of()));
            }
        }
        ResourceKey<Level> dim = level.dimension();
        List<TrainBrakeSoundState.Group> groups = new ArrayList<>();
        Set<UUID> latchedHere = latchedCarriages(dim);
        for (TrainDeadmanMath.Consist consist : TrainDeadmanMath.cluster(carriages)) {
            List<TrainBrakeSoundState.Sample> probes = new ArrayList<>();
            // 批次 1207 · 条目 16：只要编组里任一节被锁存就抑制本编组的普通持续刹车声，
            // 免得短促的本地嘶声盖住/抢拍 5 秒的全服末影播报。共享 LATCHED 表是
            // 「无人值守 8 s 宽限 + 龙追末影」的并集，一次查询就覆盖两种锁存；
            // ENDER_LATCHED 只保留给采样门控与 token 代。
            boolean latched = TrainDeadmanMath.consistLatched(latchedHere, consist.carriageIds());
            for (UUID id : consist.carriageIds()) {
                double[] aggregate = aggregates.get(id);
                if (aggregate == null || nonCrew.contains(id)) {
                    continue;
                }
                probes.add(new TrainBrakeSoundState.Sample(aggregate[1] > 0.0D, aggregate[0]));
            }
            if (!probes.isEmpty()) {
                groups.add(new TrainBrakeSoundState.Group(consist.carriageIds(), probes, latched));
            }
        }
        groups.addAll(standalone);
        return groups;
    }

    public static boolean isLatched(PhysicsBogeyBlockEntity bogey) {
        SubLevel carriage = Sable.HELPER.getContaining(bogey);
        if (carriage == null) {
            return false;
        }
        UUID id = carriage.getUniqueId();
        if (enderLatched(bogey.getLevel().dimension()).contains(id)) {
            return true;
        }
        if (!Config.TRAIN_DEADMAN_BRAKE.get()) {
            return false;
        }
        return latchedCarriages(bogey.getLevel().dimension()).contains(id);
    }

    /**
     * 锁存强制过载（E7'）：MRV 钩子查询本转向架的强制 impact；未锁存/客户端返回
     * {@code null} 透传原值。只读表、无副作用无分配。
     */
    public static Float forcedImpactOf(PhysicsBogeyBlockEntity bogey) {
        return FORCED_IMPACTS.get(bogey);
    }

    /** Immutable snapshot shared with the physics reader and the login/dimension sync path. */
    public static Set<UUID> latchedCarriages(ResourceKey<Level> dim) {
        return LATCHED.getOrDefault(dim, Set.of());
    }

    private static Set<UUID> enderLatched(ResourceKey<Level> dim) {
        return ENDER_LATCHED.getOrDefault(dim, Set.of());
    }

    /**
     * Latches the whole consist containing {@code carriageId} (ender brake, requirements.md §3.4).
     *
     * <p>Deliberately the same table as the unattended brake: the forced full brake
     * ({@code getBrakeStrength}), the forced network overload ({@link #FORCED_IMPACTS}), the
     * purple client particles and the 0.5-pitch brake announcement all key on that one latch.
     * Going through it also hands over the release rule unchanged — any raw redstone level
     * change on any bogey of the consist drops its whole connected consist, in the same level
     * tick scan that already does that for unattended braking.
     *
     * @return true when the consist was found and is now latched
     */
    static boolean latchConsist(ServerLevel level, UUID carriageId) {
        if (level == null || carriageId == null || !Config.isLoaded()) {
            return false;
        }
        TrainDeadmanMath.Consist consist = consistOf(level, carriageId);
        if (consist == null || consist.carriageIds().isEmpty()) {
            return false;
        }
        ResourceKey<Level> dim = level.dimension();
        Set<UUID> previousEnder = enderLatched(dim);
        Set<UUID> newlyEnder = new HashSet<>(consist.carriageIds());
        newlyEnder.removeAll(previousEnder);
        Set<UUID> ender = new HashSet<>(previousEnder);
        ender.addAll(consist.carriageIds());
        ENDER_LATCHED.put(dim, Set.copyOf(ender));
        // Rising edge only: one fresh non-zero generation per carriage that just entered the
        // ender set. Re-crossing an already ender-latched consist keeps the old tokens, so a
        // second curtain at the same X cannot inherit the first one's hold.
        if (!newlyEnder.isEmpty()) {
            Map<UUID, Long> tokens = new HashMap<>(ENDER_TOKENS.getOrDefault(dim, Map.of()));
            for (UUID id : newlyEnder) {
                tokens.put(id, ++NEXT_ENDER_TOKEN);
            }
            ENDER_TOKENS.put(dim, Map.copyOf(tokens));
        }
        Set<UUID> previous = latchedCarriages(dim);
        Set<UUID> next = new HashSet<>(previous);
        next.addAll(consist.carriageIds());
        if (!next.equals(previous)) {
            applyLatch(level, next);
        }
        if (!newlyEnder.isEmpty()) {
            // I22：末影锁存从无到有的那一 tick 播一次末影刹车播报（1.0 音调、全服、无速度门控）。
            // 即使无人值守锁存已经存在也要发；已在末影锁存中的编组再穿云不重复播。
            // 只走 api-free 的 GlobalTrainSoundSender：本类在核心 dimblend 缺席时也会加载
            // （DimBlend.java:139 只对 TrainBrakeServiceImpl 做 gate）。
            GlobalTrainSoundSender.playEnderBrake(level);
        }
        for (PhysicsBogeyBlockEntity bogey : bogeysIn(level, consist.carriageIds())) {
            forceImpact(bogey);
        }
        return true;
    }

    /** True when the consist containing {@code carriageId} is latched (either cause). */
    static boolean isCarriageLatched(ServerLevel level, UUID carriageId) {
        if (level == null || carriageId == null || !Config.isLoaded()) {
            return false;
        }
        Set<UUID> latched = latchedCarriages(level.dimension());
        if (latched.isEmpty()) {
            return false;
        }
        if (latched.contains(carriageId)) {
            return true;
        }
        // A carriage coupled into a latched consist after the latch reads as latched too.
        TrainDeadmanMath.Consist consist = consistOf(level, carriageId);
        if (consist == null) {
            return false;
        }
        for (UUID id : consist.carriageIds()) {
            if (latched.contains(id)) {
                return true;
            }
        }
        return false;
    }

    /** One latch-set update plus the client sync; the old code inlined exactly this pair. */
    private static void applyLatch(ServerLevel level, Set<UUID> next) {
        if (next.isEmpty()) {
            LATCHED.remove(level.dimension());
        } else {
            LATCHED.put(level.dimension(), Set.copyOf(next));
        }
        DeadmanLatchPayload.sendToDimension(level, next);
    }

    /** Drops service latches the shared table no longer holds (a redstone release, an unload). */
    private static void pruneEnderLatches(ResourceKey<Level> dim, Set<UUID> latched) {
        Set<UUID> ender = ENDER_LATCHED.get(dim);
        if (ender == null || latched.containsAll(ender)) {
            return;
        }
        Set<UUID> remaining = new HashSet<>(ender);
        remaining.retainAll(latched);
        if (remaining.isEmpty()) {
            ENDER_LATCHED.remove(dim);
            ENDER_TOKENS.remove(dim);
            return;
        }
        ENDER_LATCHED.put(dim, Set.copyOf(remaining));
        Map<UUID, Long> tokens = ENDER_TOKENS.get(dim);
        if (tokens != null) {
            Map<UUID, Long> kept = new HashMap<>(tokens);
            kept.keySet().retainAll(remaining);
            if (kept.isEmpty()) {
                ENDER_TOKENS.remove(dim);
            } else {
                ENDER_TOKENS.put(dim, Map.copyOf(kept));
            }
        }
    }

    /** True when this carriage currently carries an ender latch (not the unattended brake). */
    static boolean isEnderLatched(ResourceKey<Level> dim, UUID carriageId) {
        return enderLatched(dim).contains(carriageId);
    }

    /**
     * The current ender-latch generation of {@code carriageId}, or 0 when it is not ender-latched.
     * Consumed by {@code dimblend.api.TrainBrakeService#enderBrakeToken}.
     */
    static long enderToken(ServerLevel level, UUID carriageId) {
        if (level == null || carriageId == null) {
            return 0L;
        }
        ResourceKey<Level> dim = level.dimension();
        if (!isEnderLatched(dim, carriageId)) {
            return 0L;
        }
        return ENDER_TOKENS.getOrDefault(dim, Map.of()).getOrDefault(carriageId, 0L);
    }

    /** The loaded consist containing {@code carriageId}, or null when it is not a loaded sub-level. */
    private static TrainDeadmanMath.Consist consistOf(ServerLevel level, UUID carriageId) {
        var container = SubLevelContainer.getContainer(level);
        if (container == null) {
            return null;
        }
        List<TrainDeadmanMath.Carriage> carriages = new ArrayList<>();
        for (SubLevel carriage : container.getAllSubLevels()) {
            if (carriage.isRemoved()) {
                continue;
            }
            carriages.add(new TrainDeadmanMath.Carriage(
                    carriage.getUniqueId(), partnersOf(carriage), List.of()));
        }
        for (TrainDeadmanMath.Consist consist : TrainDeadmanMath.cluster(carriages)) {
            if (consist.carriageIds().contains(carriageId)) {
                return consist;
            }
        }
        return null;
    }

    /** Every physics bogey of these loaded carriages (server thread, plot actors). */
    private static List<PhysicsBogeyBlockEntity> bogeysIn(ServerLevel level, Collection<UUID> carriages) {
        var container = SubLevelContainer.getContainer(level);
        if (container == null) {
            return List.of();
        }
        List<PhysicsBogeyBlockEntity> bogeys = new ArrayList<>();
        for (UUID id : carriages) {
            SubLevel sub = container.getSubLevel(id);
            if (sub == null || sub.isRemoved()) {
                continue;
            }
            for (var actor : sub.getPlot().getBlockEntityActors()) {
                if (actor instanceof PhysicsBogeyBlockEntity bogey && !bogey.isRemoved()) {
                    bogeys.add(bogey);
                }
            }
        }
        return bogeys;
    }

    /** The automatic-coupler partners of one carriage, read without loading an absent partner. */
    private static List<UUID> partnersOf(SubLevel carriage) {
        List<UUID> partners = new ArrayList<>();
        for (var actor : carriage.getPlot().getBlockEntityActors()) {
            if (actor instanceof AutomaticCouplerBlockEntity coupler && !coupler.isRemoved()) {
                // The upstream dependency helper wraps getSubLevel(partner) in List.of,
                // which throws for an unloaded partner. Read the same ID and let cluster
                // ignore absent nodes instead; do not force-load chunks or invent links.
                UUID partner = ((AutomaticCouplerPartnerAccessor) coupler).dimblend$getPartnerSubLevelId();
                if (partner != null) {
                    partners.add(partner);
                }
            }
        }
        return partners;
    }

    private static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !Config.isLoaded()) {
            return;
        }
        Set<UUID> ender = enderLatched(level.dimension());
        if (!Config.TRAIN_DEADMAN_BRAKE.get()) {
            Fleet off = FLEETS.get(level);
            if (off != null) {
                // 关开关=全部解除：宽限计时一并作废，下次开启重新计时。
                off.unattendedSince.clear();
            }
            if (ender.isEmpty()) {
                if (LATCHED.remove(level.dimension()) != null) {
                    DeadmanLatchPayload.sendToDimension(level, Set.of());
                }
                // 关开关=全部解除：恢复真实 impact 并清表（空锁存集=只走恢复侧）
                syncForcedImpacts(level, FLEETS.remove(level), Set.of());
                return;
            }
            // 末影刹车不受本开关支配：死锁存照旧全部解除，服务锁存的那几个编组留着，
            // 下面的红石沿扫描继续负责它们的解除规则。
            Set<UUID> kept = new HashSet<>(ender);
            if (!kept.equals(latchedCarriages(level.dimension()))) {
                applyLatch(level, kept);
                // The dropped deadman latches must give their forced impacts back now.
                syncForcedImpacts(level, FLEETS.get(level), kept);
            }
        }
        Fleet fleet = FLEETS.get(level);
        if (fleet == null) {
            return;
        }
        long now = level.getGameTime();
        // One tick of tolerance covers Sable actor-tick ordering; never reuse the old 40-tick cache.
        fleet.samples.entrySet().removeIf(entry -> entry.getKey().isRemoved()
                || entry.getKey().getLevel() != level
                || now < entry.getValue().tick() || now - entry.getValue().tick() > 1);
        fleet.lastSignal.keySet().retainAll(fleet.samples.keySet());
        Set<UUID> signalChanges = new HashSet<>();
        for (var entry : fleet.samples.entrySet()) {
            var bogey = entry.getKey();
            int signal = entry.getValue().signal();
            Integer previous = fleet.lastSignal.put(bogey, signal);
            if (TrainDeadmanMath.signalChanged(previous, signal)) {
                SubLevel carriage = Sable.HELPER.getContaining(bogey);
                if (carriage != null && !carriage.isRemoved()) {
                    signalChanges.add(carriage.getUniqueId());
                }
            }
        }
        // The unattended scan stays rotating-only and switch-gated: an ender latch also samples
        // its own dimension, and the scan must never start latching consists elsewhere.
        boolean scan = Config.TRAIN_DEADMAN_BRAKE.get() && RotatingDimension.is(level)
                && now % CHECK_INTERVAL_TICKS == 0;
        if (!scan && signalChanges.isEmpty()) {
            return;
        }
        Set<UUID> occupiedCarriages = new HashSet<>();
        if (scan) {
            for (var player : level.players()) {
                if (TrainDeadmanMath.canAttend(player.isAlive(), player.isSpectator())
                        && SableCompanion.INSTANCE.getTrackingOrVehicleSubLevel(player) instanceof SubLevel carriage
                        && !carriage.isRemoved() && carriage.getLevel() == level) {
                    occupiedCarriages.add(carriage.getUniqueId());
                }
            }
        }
        var consists = TrainDeadmanMath.cluster(snapshotCarriages(level, fleet));
        Set<UUID> previous = latchedCarriages(level.dimension());
        // A raw redstone level change ends the streak even on a non-scan tick (the release may
        // land between scans), so the next streak must start its full grace window from scratch.
        if (!signalChanges.isEmpty()) {
            for (TrainDeadmanMath.Consist consist : consists) {
                if (consist.carriageIds().stream().anyMatch(signalChanges::contains)) {
                    TrainDeadmanMath.clearGrace(fleet.unattendedSince, consist);
                }
            }
        }
        Set<UUID> graceReady = new HashSet<>();
        if (scan) {
            long graceTicks = TrainDeadmanMath.graceTicks(Config.TRAIN_DEADMAN_GRACE_SECONDS.get());
            Set<UUID> present = new HashSet<>();
            for (TrainDeadmanMath.Consist consist : consists) {
                present.addAll(consist.carriageIds());
                boolean consistLatched = consist.carriageIds().stream().anyMatch(previous::contains);
                boolean reset = consist.carriageIds().stream().anyMatch(signalChanges::contains);
                // Silent grace: the only new condition on the way to a latch. Nothing is
                // announced during the window; an ender latch (latchConsist) never comes here.
                if (TrainDeadmanMath.advanceGrace(fleet.unattendedSince, consist,
                        TrainDeadmanMath.isUnattended(consist, occupiedCarriages),
                        reset, consistLatched, now, graceTicks)) {
                    graceReady.addAll(consist.carriageIds());
                }
            }
            // Unloaded carriages leave the snapshot entirely, so their streak dies with the chunk.
            fleet.unattendedSince.keySet().retainAll(present);
        }
        Set<UUID> next = TrainDeadmanMath.updateLatches(previous, consists, signalChanges,
                consist -> scan && graceReady.containsAll(consist.carriageIds()));
        if (!next.equals(previous)) {
            applyLatch(level, next);
        }
        // I22（批次 1207 · 条目 16）：无人值守 8 s 宽限到期的锁存，和龙追的末影锁存一样，
        // 是末影刹车播报的一个上升沿。只发一次：稳态 tick 的 previous 已含该编组，helper 为 false；
        // 龙追 latchConsist 在本 tick 之前就把车厢写进了 LATCHED，previous 里同样有，不会双响。
        if (TrainDeadmanMath.newLatchRisingEdge(previous, next, consists)) {
            GlobalTrainSoundSender.playEnderBrake(level);
        }
        // Batch 0101：解除一次龙息造成的末影刹车 → 对本维度已完成「威胁-龙息」的玩家全员授予「手边的刹车」。
        if (TrainDeadmanMath.hasEnderRedstoneRelease(ender, next, consists, signalChanges)) {
            ResourceLocation handyBrake = GuideAdvancements.id("guide/train/handy_brake");
            for (ServerPlayer player : level.players()) {
                GuideAdvancements.grant(player, handyBrake);
            }
        }
        // A redstone release drops the shared latch, so the service's record drops with it.
        pruneEnderLatches(level.dimension(), next);
        // 锁存强制过载对齐：锁存变化（立即生效/恢复）之外，扫描周期内重进chunk的
        // 转向架（新 BE 不在表内）也在此补算——仅缺表时推 updateStressFor，不逐 tick 推
        syncForcedImpacts(level, fleet, next);
    }

    /**
     * 锁存强制过载表与 Create 网络账本对齐（服务端主线程，锁存变化或扫描周期调用）：
     * 解除/失效侧对仍在线的转向架 {@code updateStressFor} 恢复真实 impact 并清表；
     * 施加侧为锁存车厢中缺表的转向架反算强制 impact 并立即推账——锁存/解除瞬间
     * Create 不会自动重算 {@code calculateStressApplied}（需求缓存 impact 只在
     * add/updateStressFor 时写），必须显式推一次；禁止逐 tick 推（updateStress 触发
     * sync 抖动），仅缺表/恢复时推。
     */
    private static void syncForcedImpacts(ServerLevel level, Fleet fleet, Set<UUID> latched) {
        var iterator = FORCED_IMPACTS.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            PhysicsBogeyBlockEntity bogey = entry.getKey();
            if (bogey.getLevel() != level) {
                continue;
            }
            SubLevel carriage = Sable.HELPER.getContaining(bogey);
            boolean stillLatched = !bogey.isRemoved() && carriage != null && !carriage.isRemoved()
                    && latched.contains(carriage.getUniqueId());
            if (!stillLatched) {
                iterator.remove();
                if (!bogey.isRemoved() && bogey.hasNetwork()) {
                    // calculateStressApplied 此刻表项已清、读回真实 impact（恢复口径）
                    bogey.getOrCreateNetwork().updateStressFor(bogey, bogey.calculateStressApplied());
                }
            }
        }
        if (fleet == null) {
            return;
        }
        for (PhysicsBogeyBlockEntity bogey : fleet.samples.keySet()) {
            if (FORCED_IMPACTS.containsKey(bogey)) {
                continue;
            }
            SubLevel carriage = Sable.HELPER.getContaining(bogey);
            if (carriage == null || carriage.isRemoved() || !latched.contains(carriage.getUniqueId())) {
                continue;
            }
            forceImpact(bogey);
        }
    }

    /** Forces one latched bogey's synthetic impact into its network, once per entry. */
    private static void forceImpact(PhysicsBogeyBlockEntity bogey) {
        if (FORCED_IMPACTS.containsKey(bogey)) {
            return;
        }
        float forced = computeForcedImpact(bogey);
        FORCED_IMPACTS.put(bogey, forced);
        if (bogey.hasNetwork()) {
            bogey.getOrCreateNetwork().updateStressFor(bogey, forced);
        }
    }

    /**
     * 强制 impact 反算：有网络按当前总容量反算（需求 = impact × |理论转速| >
     * 容量 × 1.5 + 1，跨转速恒过载；容量随拓扑变化后强制值按进入时快照可能
     * 不再过量——接受项见 spec E7'）；锁存瞬间无网络回退
     * {@link TrainDeadmanStressMath#FALLBACK_IMPACT}（窗子原数 65536）。
     */
    private static float computeForcedImpact(PhysicsBogeyBlockEntity bogey) {
        if (!bogey.hasNetwork()) {
            return TrainDeadmanStressMath.FALLBACK_IMPACT;
        }
        KineticNetwork network = bogey.getOrCreateNetwork();
        if (network == null) {
            return TrainDeadmanStressMath.FALLBACK_IMPACT;
        }
        // calculateCapacity 迭代 sources 会顺手剔除失效 source（javap 核实）——服务端
        // 主线程此处调用与 Create 自身 updateNetwork 同语境，可接受；故不放进 MRV 钩子
        return TrainDeadmanStressMath.forcedImpact(network.calculateCapacity(), bogey.getTheoreticalSpeed());
    }

    private static List<TrainDeadmanMath.Carriage> snapshotCarriages(ServerLevel level, Fleet fleet) {
        var container = SubLevelContainer.getContainer(level);
        if (container == null) {
            return List.of();
        }
        // 2026-11-04 用户条目：奖励车厢的车架不参与移动判定，允许玩家在站台上启动马达板车。
        // 奖励车厢挂上玩家列车后仍属于该编组，站在上面的玩家也算值守。
        //
        // 同一条规则适用于「非玩家车厢」（dimblend.api.NonCrewCarriages）：末影龙追逐自己
        // 刷出来的龙巢/末影刹车车/水晶车不是玩家的编组，龙巢还以 10–32 m/s 逃在玩家前方
        // >128 格外——若算进来，每次追逐开场都会把龙巢转向架当成无人值守列车锁死。
        Set<UUID> chaseCars = NonCrewCarriages.ids(level);
        Set<UUID> nonCrew;
        if (chaseCars.isEmpty()) {
            nonCrew = RewardWagonSites.get(level).subLevelIds();
        } else {
            nonCrew = new HashSet<>(RewardWagonSites.get(level).subLevelIds());
            nonCrew.addAll(chaseCars);
        }
        Map<UUID, List<TrainDeadmanMath.Probe>> probes = new HashMap<>();
        for (var entry : fleet.samples.entrySet()) {
            var bogey = entry.getKey();
            SubLevel carriage = Sable.HELPER.getContaining(bogey);
            if (carriage == null || carriage.isRemoved()) {
                continue; // Unassembled blocks are not a moving train.
            }
            if (nonCrew.contains(carriage.getUniqueId())) {
                continue;
            }
            probes.computeIfAbsent(carriage.getUniqueId(), key -> new ArrayList<>())
                    .add(new TrainDeadmanMath.Probe(entry.getValue().speed()));
        }
        List<TrainDeadmanMath.Carriage> carriages = new ArrayList<>();
        for (SubLevel carriage : container.getAllSubLevels()) {
            if (carriage.isRemoved()) {
                continue;
            }
            carriages.add(new TrainDeadmanMath.Carriage(carriage.getUniqueId(), partnersOf(carriage),
                    TrainDeadmanMath.crewProbes(probes.getOrDefault(carriage.getUniqueId(), List.of()),
                            nonCrew.contains(carriage.getUniqueId()))));
        }
        return carriages;
    }

    private static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) {
            FLEETS.remove(level);
            BRAKE_SAMPLES.remove(level);
            LATCHED.remove(level.dimension());
            ENDER_LATCHED.remove(level.dimension());
            ENDER_TOKENS.remove(level.dimension());
            FORCED_IMPACTS.entrySet().removeIf(entry -> entry.getKey().getLevel() == level);
        }
    }

    private static void onServerStopped(ServerStoppedEvent event) {
        FLEETS.clear();
        BRAKE_SAMPLES.clear();
        LATCHED.clear();
        ENDER_LATCHED.clear();
        ENDER_TOKENS.clear();
        FORCED_IMPACTS.clear();
    }

    private TrainDeadmanBrake() {
    }
}
