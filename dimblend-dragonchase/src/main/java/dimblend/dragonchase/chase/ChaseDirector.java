package dimblend.dragonchase.chase;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.companion.SableCompanion;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dimblend.DimBlendRegistries;
import dimblend.api.BandTrainMarker;
import dimblend.api.MinimumSpeedState;
import dimblend.api.RegionLanes;
import dimblend.api.RegionOverrides;
import dimblend.api.TrainBrakeService;
import dimblend.api.WarpGateColumns;
import dimblend.dragonchase.DimBlendDragonChase;
import dimblend.dragonchase.api.DragonChaseTuning;
import dimblend.dragonchase.carriage.DragonCarriages;
import dimblend.dragonchase.entity.ChaseDragon;
import dimblend.dragonchase.entity.ChaseDragonHandle;
import dimblend.dragonchase.entity.ChaseDragons;
import dimblend.dragonchase.entity.ChaseEntityTickets;
import dimblend.dragonchase.music.ChaseMusicMath;
import dimblend.dragonchase.music.ChaseMusicPhase;
import dimblend.dragonchase.music.ChaseMusicStatePayload;
import dimblend.dragonchase.structure.CarKind;
import dimblend.dragonchase.structure.DragonCars;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.joml.Vector3d;

/**
 * The chase director: a server-side state machine on the rotating level, ticked from
 * {@link LevelTickEvent.Post}, persisted in {@link DragonChaseSavedData}.
 *
 * <p>Order inside one tick is deliberate:
 * <ol>
 *   <li>nest end checks: warp gate or disappeared (§3.3, §3.6),</li>
 *   <li>prologue spawn/orbit/departure (§3.2),</li>
 *   <li>nest trigger and deferred build (§3.3),</li>
 *   <li>encounter scope and marker,</li>
 *   <li>WAITING start, ACTIVE/WON rules, lose check and the scoped 2 m/s floor (§3.3, §3.4, §3.6),</li>
 *   <li>breath zone crossing and the deferred fireball car (§3.4),</li>
 *   <li>the visual-only held breath curtains (§3.4, batch 1204) — always, outside every early
 *       return, because the brake they are bound to may outlive the chase.</li>
 * </ol>
 *
 * <p>Everything here is server thread only. Nothing loads chunks: both deferred builds check
 * {@code DragonCars.footprintReady} first and retry on later ticks.
 */
public final class ChaseDirector {
    /** Reused box-centre scratch; this class only ever runs on the server thread. */
    private static final Vector3d CENTER = new Vector3d();
    /** The debug nest is queued this far ahead of the nearest corridor car. */
    private static final int DEBUG_NEST_AHEAD = 300;
    /** Deferred builds are attempted at most once per 0.2 s, so a dropped car lands promptly. */
    private static final long BUILD_RETRY_TICKS = 4L;
    private static final long UNATTENDED_TIMEOUT_TICKS = 600L;
    private static final ChaseMusicAudience MUSIC = new ChaseMusicAudience();
    /** A persistent director failure is logged at most this often (10 s), never once per tick. */
    private static final long ERROR_LOG_INTERVAL = 200L;
    /** Game time of the last logged director failure; {@code Long.MIN_VALUE} before the first. */
    private static long lastErrorLogTick = Long.MIN_VALUE;

    public static void onLevelTick(LevelTickEvent.Post event) {
        if (event.getLevel() instanceof ServerLevel level) {
            try {
                tick(level);
                // §3.4 batch 1204: held curtains are bound to the ender latch, not to the chase —
                // tick them outside every director early return (the method itself verifies this
                // ServerLevel actually holds a table, so a level without curtains costs one lookup).
                HeldBreathCurtains.tick(level);
                // World crystals keep their 8 s lifetime even after the chase phase changes/ends.
                ChaseWorldCrystals.tickLifetimes(level);
            } catch (RuntimeException error) {
                long now = level.getGameTime();
                if (lastErrorLogTick == Long.MIN_VALUE || now - lastErrorLogTick >= ERROR_LOG_INTERVAL) {
                    lastErrorLogTick = now;
                    DimBlendDragonChase.LOGGER.error("Dragon Chase director tick failed in {}",
                            level.dimension().location(), error);
                }
            }
        }
    }

    /** A world switch must not leave a stale red marker behind in the next world's progress bar. */
    public static void onServerStopped(ServerStoppedEvent event) {
        BandTrainMarker.clear();
        MUSIC.clear();
        HeldBreathCurtains.clearAll();
        lastErrorLogTick = Long.MIN_VALUE;
    }

    static void onServerStopping(ServerStoppingEvent event) {
        ServerLevel level = event.getServer().getLevel(DimBlendRegistries.ROTATING_LEVEL);
        if (level != null) {
            clearPresentation(level);
            DragonChaseSavedData data = DragonChaseSavedData.get(level);
            if (!isNestForceLoadProtected(level, data.nestId)) {
                DragonCars.releaseNestTicket(level, ChaseTrackScan.byId(level, data.nestId));
            }
            data.nestTicketEnsured = false;
        }
    }

    static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) {
            // §3.4 batch 1204: a held curtain cannot survive the level it lives in; drop it even
            // for levels the director itself does not tick (identity-keyed table).
            HeldBreathCurtains.clear(level);
            if (level.dimension().equals(DimBlendRegistries.ROTATING_LEVEL)) {
                clearPresentation(level);
                ChaseWorldCrystals.clear(level);
            }
        }
    }

    private static void clearPresentation(ServerLevel level) {
        BandTrainMarker.clear();
        resetMusic(level);
        ChaseEntityTickets.clear(level);
    }

    /** Keeps a tracked nest loaded through victory and the timed gate dissolve. */
    public static boolean isNestForceLoadProtected(ServerLevel level, UUID subLevelId) {
        if (!level.dimension().equals(DimBlendRegistries.ROTATING_LEVEL) || subLevelId == null) {
            return false;
        }
        return DragonChaseSavedData.get(level).isNestForceLoadProtected(subLevelId)
                || DragonCarriages.isDissolvingNest(level, subLevelId);
    }

    private static void tick(ServerLevel level) {
        if (!level.dimension().equals(DimBlendRegistries.ROTATING_LEVEL)) {
            return;
        }
        int bandSize = RegionLanes.bandSize(level);
        if (bandSize <= 0) {
            return;
        }
        DragonChaseSavedData data = DragonChaseSavedData.get(level);
        long now = level.getGameTime();
        data.beginGrace(now);

        ServerSubLevel nest = ChaseTrackScan.byId(level, data.nestId);
        if (nest != null) {
            if (!data.nestTicketEnsured) {
                // Restore the ticket if this save did not retain it.
                DragonCars.ensureNestTicket(level, nest);
                data.nestTicketEnsured = true;
            }
            var box = nest.boundingBox().toMojang();
            if (WarpGateColumns.touchesGate(level, box)
                    || WarpGateColumns.reachesEndExit(level, box, data.nestRegion)) {
                // Keep the ticket until the removal deadline, even when the seam has no chunk.
                DragonCarriages.dissolve(level, nest);
                forgetChase(level, data);
                return;
            }
        } else if (data.nestId != null && data.graceElapsed(now)) {
            // Give Sable the post-load grace to restore the persisted nest.
            abandonChase(level, data);
        }

        List<ChaseTrackScan.Car> corridor = ChaseTrackScan.corridor(level, ChaseTrackScan.forceLoaded(level));
        tickPrologue(level, data, corridor, bandSize, now);
        tickNestQueue(level, data, corridor, bandSize, now);
        if (nest == null) {
            nest = ChaseTrackScan.byId(level, data.nestId);
        }

        restoreLegacyTarget(level, data, corridor, nest);
        List<ChaseTrackScan.Car> consist = targetConsist(level, data);
        ChaseEncounterScope scope = encounterScope(level, data, nest, consist, bandSize);
        List<ChaseEncounterScope.Player> players = level.players().stream().map(ChaseDirector::encounterPlayer).toList();
        tickMarker(data, nest, scope, players);
        boolean attended = !consist.isEmpty() && scope != null && players.stream().anyMatch(scope::isCrew);
        tickChase(level, data, consist, nest, scope, bandSize, now, attended);
        tickSpeedFloor(level, data, consist, nest, scope, players);
        if (nest != null && data.phase == DragonChaseSavedData.Phase.ACTIVE) {
            ChaseWorldCrystals.tick(level, data, nest.boundingBox().toMojang());
        }
        if (data.phase == DragonChaseSavedData.Phase.ACTIVE && nest != null && attended
                && data.unattendedSince == Long.MIN_VALUE) {
            ChaseSpawnRule.publish(level, centerX(nest), centerZ(nest));
            ChaseBreathZones.tick(level, data, consist, scope.participants(players));
            if (!(data.showcasePending() && data.phaseBShowcaseStartTick >= 0L)) {
                tickPendingCar(level, data, now);
            }
        } else {
            ChaseSpawnRule.clear(level);
        }
        for (ServerPlayer player : level.players()) {
            syncMusic(player, data, scope, true);
        }
    }

    // ---------------------------------------------------------------- prologue (§3.2)

    private static void tickPrologue(ServerLevel level, DragonChaseSavedData data, List<ChaseTrackScan.Car> corridor,
            int bandSize, long now) {
        if (!data.prologueUsed && !data.prologueDeparting) {
            ChaseTrackScan.Car trigger = farthestAtOrPastPrologue(corridor, bandSize);
            if (trigger != null) {
                Vec3 pos = new Vec3(trigger.centerX(), ChaseMath.TRACK_Y + ChaseMath.PROLOGUE_HEIGHT, trigger.centerZ());
                ChaseDragonHandle dragon = ChaseDragons.spawnPrologue(level, pos);
                data.prologueUsed = true;
                data.prologueDragonId = dragon.uuid();
                data.prologueSpawnTime = now;
                data.prologueSlowTicks = 0;
                data.orbitX = trigger.centerX();
                data.orbitZ = trigger.centerZ();
                data.setDirty();
            }
        }

        ChaseDragonHandle dragon = data.prologueDragonId == null
                ? null
                : ChaseDragons.find(level, data.prologueDragonId);
        if (dragon instanceof Entity dragonEntity && now % 10L == 0L) {
            ChaseEntityTickets.keepTicking(level, dragonEntity);
        }
        if (dragon == null || !dragon.isAliveAndLoaded()) {
            if (data.prologueDragonId != null && prologueGone(level, data, now)) {
                data.prologueDragonId = null;
                data.prologueDeparting = false;
                data.setDirty();
            }
            return;
        }

        ChaseTrackScan.Car farthest = farthest(corridor);
        if (farthest != null) {
            dragon.setOrbitCenter(new Vec3(farthest.centerX(), farthest.centerY(), farthest.centerZ()),
                    ChaseMath.TRACK_Y);
            data.orbitX = farthest.centerX();
            data.orbitZ = farthest.centerZ();
        }
        if (data.prologueDeparting) {
            dragon.depart();
            return;
        }

        double departX = (double) ChaseMath.PROLOGUE_REGION * bandSize + ChaseMath.PROLOGUE_LOCAL_END;
        boolean beyond = farthest != null && farthest.centerX() >= departX;
        boolean slow = false;
        if (farthest != null && data.graceElapsed(now)
                && now >= data.prologueSpawnTime + ChaseMath.PROLOGUE_SPAWN_GRACE_TICKS) {
            if (farthest.vx() < ChaseMath.PROLOGUE_SLOW_SPEED) {
                data.prologueSlowTicks++;
            } else {
                data.prologueSlowTicks = 0;
            }
            slow = data.prologueSlowTicks >= ChaseMath.PROLOGUE_SLOW_TICKS;
        }
        if (beyond || slow || data.prologueDamageTaken) {
            data.prologueDeparting = true;
            data.setDirty();
            dragon.depart();
        }
    }

    /**
     * §3.2: a prologue dragon that is merely unloaded is not a departed one. It is gone only when
     * the raw entity was removed without being saved (killed, discarded) — or when its id no longer
     * resolves while the orbit chunk is entity-loaded and the load grace has expired.
     *
     * <p>Clearing eagerly would erase the prologue and its "Free the End" advancement whenever the
     * entity's chunk briefly unloads.
     */
    private static boolean prologueGone(ServerLevel level, DragonChaseSavedData data, long now) {
        Entity raw = level.getEntity(data.prologueDragonId);
        if (raw != null) {
            return raw.isRemoved()
                    && (raw.getRemovalReason() == null || !raw.getRemovalReason().shouldSave());
        }
        BlockPos orbit = BlockPos.containing(data.orbitX, ChaseMath.TRACK_Y, data.orbitZ);
        return data.graceElapsed(now) && level.areEntitiesLoaded(ChunkPos.asLong(orbit));
    }

    private static ChaseTrackScan.Car farthestAtOrPastPrologue(List<ChaseTrackScan.Car> corridor, int bandSize) {
        ChaseTrackScan.Car best = null;
        for (ChaseTrackScan.Car car : corridor) {
            int region = ChaseMath.regionOf(car.centerX(), bandSize);
            if (!ChaseMath.prologueThresholdReached(region, ChaseMath.localX(car.centerX(), bandSize))) {
                continue;
            }
            if (best == null || car.centerX() > best.centerX()) {
                best = car;
            }
        }
        return best;
    }

    private static ChaseTrackScan.Car farthest(List<ChaseTrackScan.Car> corridor) {
        ChaseTrackScan.Car best = null;
        for (ChaseTrackScan.Car car : corridor) {
            if (best == null || car.centerX() > best.centerX()) {
                best = car;
            }
        }
        return best;
    }

    // ---------------------------------------------------------------- nest trigger (§3.3)

    private static void tickNestQueue(ServerLevel level, DragonChaseSavedData data, List<ChaseTrackScan.Car> corridor,
            int bandSize, long now) {
        if (data.pendingNestX == null) {
            if (data.phase != DragonChaseSavedData.Phase.IDLE) {
                return;
            }
            ChaseTrackScan.Car candidate = nestCandidate(level, data, corridor, bandSize);
            if (candidate == null) {
                return;
            }
            int region = ChaseMath.regionOf(candidate.centerX(), bandSize);
            data.pendingNestX = region * bandSize + (int) ChaseMath.NEST_LOCAL_X;
            rememberTarget(data, candidate);
            data.nestRegion = region;
            data.phase = DragonChaseSavedData.Phase.WAITING;
            data.pendingNestRetryAt = 0L;
            data.setDirty();
        }
        if (now < data.pendingNestRetryAt) {
            return;
        }
        data.pendingNestRetryAt = now + BUILD_RETRY_TICKS;
        int x = data.pendingNestX;
        if (!DragonCars.footprintReady(level, CarKind.NEST, x)) {
            return;
        }
        ServerSubLevel nest = DragonCars.buildNest(level, x);
        if (nest == null) {
            return;
        }
        data.nestId = nest.getUniqueId();
        data.nestCenterX = x;
        data.pendingNestX = null;
        data.usedNestRegions.add(data.nestRegion);
        data.lastNestCenterX = Double.NaN;
        data.setDirty();
    }

    private static ChaseTrackScan.Car nestCandidate(ServerLevel level, DragonChaseSavedData data,
            List<ChaseTrackScan.Car> corridor, int bandSize) {
        Set<UUID> nonCrew = DragonCarriages.activeCarIds(level);
        for (ChaseTrackScan.Car car : corridor) {
            if (nonCrew.contains(car.id())) {
                continue;
            }
            int region = ChaseMath.regionOf(car.centerX(), bandSize);
            if (region < ChaseMath.FIRST_NEST_REGION) {
                continue;
            }
            if (ChaseMath.localX(car.centerX(), bandSize) >= ChaseMath.NEST_LOCAL_X) {
                continue;
            }
            // §3.3/§3.4: a region already forced to the End, including a manual override, must
            // never sprout a natural nest later.
            if (data.forcedEndRegions.contains(region) || RegionOverrides.isBarren(region)) {
                continue;
            }
            boolean eligible = ChaseMath.nestRegionEligible(region, RegionLanes.laneName(level, region),
                    RegionLanes.laneName(level, region - 1), RegionLanes.laneName(level, region + 1), false,
                    data.usedNestRegions.contains(region));
            if (!eligible) {
                continue;
            }
            return car;
        }
        return null;
    }

    // ---------------------------------------------------------------- marker and floor (§3.3)

    private static void rememberTarget(DragonChaseSavedData data, ChaseTrackScan.Car car) {
        data.targetCarId = car.id();
        data.targetX = car.centerX();
        data.setDirty();
    }

    /** Older worlds stored the nest but did not store which train triggered it. */
    private static void restoreLegacyTarget(ServerLevel level, DragonChaseSavedData data,
            List<ChaseTrackScan.Car> corridor, ServerSubLevel nest) {
        if (data.targetCarId != null || nest == null || data.phase == DragonChaseSavedData.Phase.IDLE) {
            return;
        }
        double nestX = centerX(nest);
        Set<UUID> nonCrew = DragonCarriages.activeCarIds(level);
        List<ChaseTrackScan.Car> candidates = corridor.stream().filter(car -> !nonCrew.contains(car.id())
                && car.centerX() < nestX && nestX - car.centerX() <= DragonChaseTuning.loseDistance()).toList();
        ChaseTrackScan.Car target = leaderBehind(candidates, data.nestId, nestX);
        if (target != null) {
            rememberTarget(data, target);
        }
    }

    static List<ChaseTrackScan.Car> targetConsist(ServerLevel level, DragonChaseSavedData data) {
        ServerSubLevel target = ChaseTrackScan.byId(level, data.targetCarId);
        if (target == null) {
            return List.of();
        }
        ServerSubLevel nest = ChaseTrackScan.byId(level, data.nestId);
        double nestX = nest == null ? data.nestCenterX : centerX(nest);
        if (data.nestId != null && Math.abs(centerX(target) - nestX)
                > DragonChaseTuning.loseDistance() + ChaseMath.CHASE_START_DISTANCE) {
            return List.of();
        }
        Set<UUID> nonCrew = DragonCarriages.activeCarIds(level);
        return ChaseTrackScan.consist(target).stream().filter(car -> !nonCrew.contains(car.id())).toList();
    }

    private static ChaseEncounterScope encounterScope(ServerLevel level, DragonChaseSavedData data,
            ServerSubLevel nest, List<ChaseTrackScan.Car> consist, int bandSize) {
        if (data.phase == DragonChaseSavedData.Phase.IDLE || data.nestId == null || bandSize <= 0) {
            return null;
        }
        double nestX = nest == null ? data.nestCenterX : centerX(nest);
        double fallback = Double.isFinite(data.targetX) ? data.targetX : nestX;
        double trainMin = fallback;
        double trainMax = fallback;
        if (!consist.isEmpty()) {
            trainMin = consist.stream().mapToDouble(car -> car.box().minX).min().orElseThrow();
            trainMax = consist.stream().mapToDouble(ChaseTrackScan.Car::frontX).max().orElseThrow();
        }
        Set<UUID> ids = new HashSet<>();
        consist.forEach(car -> ids.add(car.id()));
        Entity dragon = data.dragonId == null ? null : level.getEntity(data.dragonId);
        double dragonX = dragon == null || dragon.isRemoved() ? nestX : dragon.getX();
        return ChaseEncounterScope.around(trainMin, trainMax, nestX, dragonX,
                Math.min(bandSize, ChaseMath.ADVANCEMENT_RADIUS), ids);
    }

    private static ChaseEncounterScope.Player encounterPlayer(ServerPlayer player) {
        boolean rotating = player.level().dimension().equals(DimBlendRegistries.ROTATING_LEVEL);
        var riding = rotating ? SableCompanion.INSTANCE.getTrackingOrVehicleSubLevel(player) : null;
        UUID ridingId = riding instanceof ServerSubLevel sub && !sub.isRemoved() ? sub.getUniqueId() : null;
        double x = player.getX();
        if (rotating && Sable.HELPER.getContaining(player.serverLevel(), player.blockPosition())
                instanceof ServerSubLevel plot) {
            x = plot.logicalPose().transformPosition(player.position()).x;
        }
        return new ChaseEncounterScope.Player(player.getUUID(), x, rotating, player.isAlive(),
                player.isSpectator(), ridingId);
    }

    private static void tickMarker(DragonChaseSavedData data, ServerSubLevel nest, ChaseEncounterScope scope,
            List<ChaseEncounterScope.Player> players) {
        if (nest != null && scope != null && data.phase != DragonChaseSavedData.Phase.WON) {
            BandTrainMarker.setScopedOverride(new BandTrainMarker.ScopedMarker(
                    new BandTrainMarker.Marker(centerX(nest), true), scope.minX(), scope.maxX(),
                    scope.participants(players)));
            data.markerSet = true;
        } else {
            clearMarker(data);
        }
    }

    private static void clearMarker(DragonChaseSavedData data) {
        if (data.markerSet) {
            BandTrainMarker.clear();
            data.markerSet = false;
        }
    }

    private static void tickSpeedFloor(ServerLevel level, DragonChaseSavedData data,
            List<ChaseTrackScan.Car> consist, ServerSubLevel nest, ChaseEncounterScope scope,
            List<ChaseEncounterScope.Player> players) {
        if (data.phase == DragonChaseSavedData.Phase.WON) {
            Set<UUID> current = new HashSet<>();
            if (nest != null && DragonChaseTuning.speedFloorEnabled()) {
                // A component containing a chase nest cannot be a parked depot consist.
                for (ChaseTrackScan.Car car : ChaseTrackScan.consist(nest)) {
                    applySpeedFloor(level, car);
                    current.add(car.id());
                }
            }
            data.floorCars.removeAll(current);
            releaseSpeedFloor(level, data);
            data.floorCars.addAll(current);
            return;
        }
        data.floorCars.clear();
        if (nest == null || !DragonChaseTuning.speedFloorEnabled()
                || !targetFloorApplies(data.phase, data.unattendedSince, scope, players)) {
            return;
        }
        for (ChaseTrackScan.Car car : consist) {
            if (!ChaseTrackScan.isIdleDepotCar(level, car.id()) && !ChaseTrackScan.isBrakeLatched(level, car.id())) {
                applySpeedFloor(level, car);
                data.floorCars.add(car.id());
            }
        }
    }

    static boolean targetFloorApplies(DragonChaseSavedData.Phase phase, long unattendedSince,
            ChaseEncounterScope scope, List<ChaseEncounterScope.Player> players) {
        return (phase == DragonChaseSavedData.Phase.WAITING || phase == DragonChaseSavedData.Phase.ACTIVE)
                && unattendedSince == Long.MIN_VALUE && scope != null && scope.allEncounterCrewOnSable(players);
    }

    private static void releaseSpeedFloor(ServerLevel level, DragonChaseSavedData data) {
        data.floorCars.forEach(id -> MinimumSpeedState.releaseChaseFloor(level, id));
        data.floorCars.clear();
    }

    private static void applySpeedFloor(ServerLevel level, ChaseTrackScan.Car car) {
        MinimumSpeedState.markGoverned(level, car.id());
        double delta = ChaseMath.topUpDelta(car.vx(), ChaseMath.SPEED_FLOOR);
        if (delta > 0.0D) {
            ChaseTrackScan.topUp(car.sub(), delta);
            MinimumSpeedState.markActivelyPushing(level, car.id());
        }
    }

    // ---------------------------------------------------------------- chase (§3.3, §3.4, §3.6)

    private static void tickChase(ServerLevel level, DragonChaseSavedData data, List<ChaseTrackScan.Car> corridor,
            ServerSubLevel nest, ChaseEncounterScope scope, int bandSize, long now, boolean attended) {
        if (data.phase == DragonChaseSavedData.Phase.WAITING) {
            if (nest == null) {
                // A save edited or a nest removed between queue and build: do not wedge in WAITING.
                // During the post-load grace a Sable sub-level may simply still be restoring, so the
                // demotion waits until the grace has expired.
                if (data.pendingNestX == null && data.graceElapsed(now)) {
                    abandonChase(level, data);
                }
                return;
            }
            if (attended) {
                data.unattendedSince = Long.MIN_VALUE;
                startIfApproached(level, data, corridor, nest, now);
            } else {
                waitForCrew(level, data, now, false);
            }
            return;
        }
        if (data.phase != DragonChaseSavedData.Phase.ACTIVE) {
            return;
        }
        ChaseDragonHandle dragon = data.dragonId == null ? null : ChaseDragons.find(level, data.dragonId);
        boolean showcasing = isShowcasing(dragon);
        if (nest == null) {
            waitForCrew(level, data, now, showcasing);
            return;
        }

        double nestX = centerX(nest);
        double nestZ = centerZ(nest);
        int currentX = Mth.floor(nestX);
        if (data.nestCenterX != currentX) {
            data.nestCenterX = currentX;
            data.setDirty();
        }
        if (!corridor.isEmpty() && Mth.floor(data.targetX) != Mth.floor(corridor.getFirst().centerX())) {
            data.targetX = corridor.getFirst().centerX();
            data.setDirty();
        }
        ChaseTrackScan.Car leader = leaderBehind(corridor, data.nestId, nestX);
        ChaseTrackScan.Car trainRef = trainFrontCar(corridor, data.nestId, nestX);
        double nestVx = ChaseTrackScan.speedX(nest);
        double minSpeed = currentMinSpeed(data);

        if (dragon != null && dragon.mode() == ChaseDragonHandle.Mode.DYING) {
            killChase(level, data);
            return;
        }
        if (dragon instanceof Entity dragonEntity && now % 10L == 0L) {
            ChaseEntityTickets.keepTicking(level, dragonEntity);
        }
        if (dragon instanceof ChaseDragon chaseDragon) {
            chaseDragon.setEncounterPaused(!attended);
        }
        boolean dragonReady = dragon != null && dragon.isAliveAndLoaded();
        if (dragonReady && (attended || showcasing)) {
            Vec3 nestPos = new Vec3(nestX, ChaseMath.TRACK_Y, nestZ);
            Vec3 trainFront = trainRef != null
                    ? new Vec3(trainRef.frontX(), ChaseMath.TRACK_Y, nestZ)
                    // No train at all (debug fireball/breath): one keep-away distance behind the nest,
                    // never the nest itself, or the retreat target would collapse to zero distance.
                    : new Vec3(nestX - DragonChaseTuning.keepAwayDistance(), ChaseMath.TRACK_Y, nestZ);
            dragon.setChaseAnchors(nestPos, trainFront);
            maybeTriggerPhaseB(level, data, dragon);
            showcasing = isShowcasing(dragon);
        }
        if (!attended || dragon == null) {
            data.lastNestCenterX = nestX;
            waitForCrew(level, data, now, showcasing);
            return;
        }
        data.unattendedSince = Long.MIN_VALUE;
        if (dragonReady) {
            syncHealingCrystals(level, data, dragon);
            dragon.setBossBarName(Component.translatable("boss.dimblend_dragonchase.dragon",
                    ChaseMath.romanOrArabic(data.generation), ChaseMath.tenths(nestVx), ChaseMath.tenths(minSpeed)));
            dragon.setBossBarViewers(bossBarViewers(level, scope, nestX, nestZ));
        }

        if (checksChaseFailure(data, now, showcasing) && !anyBehind(corridor, data.nestId, nestX)) {
            failChase(level, data);
            return;
        }

        if (!Double.isNaN(data.lastNestCenterX) && nestX > data.lastNestCenterX) {
            data.nestDistance += nestX - data.lastNestCenterX;
        }
        data.lastNestCenterX = nestX;

        // The nest's own keep-away floor uses only the target consist's lead car.
        double target = leader == null
                ? minSpeed
                : ChaseMath.nestTargetSpeed(minSpeed, DragonChaseTuning.keepAwayDistance(), nestX,
                        leader.centerX(), leader.vx());
        double nestDelta = ChaseMath.topUpDelta(nestVx, target);
        ChaseTrackScan.topUp(nest, nestDelta);
        MinimumSpeedState.markGoverned(level, nest.getUniqueId());
        if (nestDelta > 0.0D) {
            MinimumSpeedState.markActivelyPushing(level, nest.getUniqueId());
        }

        forceEndAhead(level, data, nestX, bandSize);
        if (dragonReady) {
            tryDispatchDragonActions(level, data, dragon, nestX, now);
        }
    }

    static void syncHealingCrystals(ServerLevel level, DragonChaseSavedData data, ChaseDragonHandle dragon) {
        List<EndCrystal> crystals = DragonCarriages.aliveCrystals(level);
        int worldCrystals = ChaseWorldCrystals.addHealingCrystals(level, data, crystals);
        dragon.setHealingCrystals(crystals);
        // Healing counts all living crystals. The entity list is for beams to loaded targets.
        dragon.setHealingCrystalCount(DragonCarriages.healingCrystalCount(level) + worldCrystals);
    }

    private static boolean isShowcasing(ChaseDragonHandle dragon) {
        return dragon != null && dragon.mode() == ChaseDragonHandle.Mode.CHASE_SHOWCASE;
    }

    private static void waitForCrew(ServerLevel level, DragonChaseSavedData data, long now, boolean showcasing) {
        if (showcasing) {
            // Preserve the timeout's remaining budget if it was already running.
            if (data.unattendedSince != Long.MIN_VALUE) {
                data.unattendedSince++;
            }
            return;
        }
        if (data.unattendedSince == Long.MIN_VALUE) {
            data.unattendedSince = now;
        } else if (checksChaseFailure(data, now, false) && now - data.unattendedSince >= UNATTENDED_TIMEOUT_TICKS) {
            failChase(level, data);
        }
    }

    static boolean checksChaseFailure(DragonChaseSavedData data, long now, boolean showcasing) {
        return !showcasing && data.graceElapsed(now);
    }

    private static double currentMinSpeed(DragonChaseSavedData data) {
        return ChaseMath.minSpeed(DragonChaseTuning.minSpeedCap(), data.generation,
                DragonChaseTuning.generationSpeedStep(), data.nestDistance,
                DragonChaseTuning.minSpeedGrowthDistance());
    }

    private static void startIfApproached(ServerLevel level, DragonChaseSavedData data,
            List<ChaseTrackScan.Car> corridor, ServerSubLevel nest, long now) {
        double nestX = centerX(nest);
        for (ChaseTrackScan.Car car : corridor) {
            if (car.id().equals(data.nestId)) {
                continue;
            }
            if (Math.abs(car.centerX() - nestX) > ChaseMath.CHASE_START_DISTANCE) {
                continue;
            }
            startChase(level, data, nestX, now);
            return;
        }
    }

    private static void startChase(ServerLevel level, DragonChaseSavedData data, double nestX, long now) {
        DragonCarriages.retireHealing(level);
        int online = level.getServer().getPlayerList().getPlayerCount();
        float maxHealth = ChaseMath.maxHealth(online, DragonChaseTuning.healthMultiplier());
        Vec3 spawn = new Vec3(nestX - ChaseMath.CHASE_SPAWN_BACK, ChaseMath.TRACK_Y + ChaseMath.CHASE_SPAWN_UP, 0.0D);
        ChaseDragonHandle dragon = ChaseDragons.spawnChase(level, spawn, maxHealth);

        data.phase = DragonChaseSavedData.Phase.ACTIVE;
        data.dragonId = dragon.uuid();
        data.maxHealth = maxHealth;
        data.nestDistance = 0.0D;
        data.lastNestCenterX = nestX;
        data.startedAt = now;
        Arrays.fill(data.breathFired, false);
        data.fireballAccumulator = 0.0D;
        data.fireballCooldownUntil = 0L;
        // BGM: one random Phase A track for the whole chase, identical for every player and
        // persisted so a server restart mid-chase resumes the same track. Phase B is rolled later,
        // at the first drop below 50% HP.
        data.musicPhase = ChaseMusicPhase.PHASE_A;
        data.phaseATrack = level.random.nextInt(ChaseMusicMath.TRACK_COUNT);
        data.phaseBTrack = -1;
        data.phaseBTriggered = false;
        data.resetPhaseBShowcase();
        data.setDirty();
        ChaseWorldCrystals.syncPillars(level, data);
    }

    /** §3.4: passing local 1024 of the nest's region forces the next region to the End, once. */
    private static void forceEndAhead(ServerLevel level, DragonChaseSavedData data, double nestX, int bandSize) {
        int region = ChaseMath.regionOf(nestX, bandSize);
        if (ChaseMath.localX(nestX, bandSize) < ChaseMath.FORCED_END_LOCAL_X) {
            return;
        }
        int ahead = region + 1;
        if (data.forcedEndRegions.contains(ahead)) {
            return;
        }
        if (RegionOverrides.forceLane(level.getServer(), ahead, RegionOverrides.Override.END_BARREN)) {
            data.forcedEndRegions.add(ahead);
            data.setDirty();
        }
    }

    static ChaseTrackScan.Car leaderBehind(List<ChaseTrackScan.Car> corridor, UUID nestId, double nestX) {
        ChaseTrackScan.Car best = null;
        for (ChaseTrackScan.Car car : corridor) {
            if (car.id().equals(nestId) || car.centerX() >= nestX) {
                continue;
            }
            if (best == null || car.centerX() > best.centerX()) {
                best = car;
            }
        }
        return best;
    }

    /**
     * §3.4: the train's white-line reference point. The band locator only counts cars within
     * {@code |z| <= 7}, so that is the train the dragon retreats to; the last car behind the nest
     * in that narrower band wins, and a corridor car outside it is only a fallback.
     */
    private static ChaseTrackScan.Car trainFrontCar(List<ChaseTrackScan.Car> corridor, UUID nestId, double nestX) {
        ChaseTrackScan.Car front = null;
        for (ChaseTrackScan.Car car : corridor) {
            if (car.id().equals(nestId) || car.centerX() >= nestX) {
                continue;
            }
            if (Math.abs(car.centerZ()) > ChaseMath.WHITE_LINE_HALF_WIDTH) {
                continue;
            }
            if (front == null || car.centerX() > front.centerX()) {
                front = car;
            }
        }
        return front != null ? front : leaderBehind(corridor, nestId, nestX);
    }

    private static boolean anyBehind(List<ChaseTrackScan.Car> corridor, UUID nestId, double nestX) {
        double limit = DragonChaseTuning.loseDistance();
        for (ChaseTrackScan.Car car : corridor) {
            if (car.id().equals(nestId)) {
                continue;
            }
            if (car.centerX() >= nestX - limit && car.centerX() < nestX) {
                return true;
            }
        }
        return false;
    }

    private static List<ServerPlayer> bossBarViewers(ServerLevel level, ChaseEncounterScope scope,
            double nestX, double nestZ) {
        List<ServerPlayer> viewers = new ArrayList<>();
        for (ServerPlayer player : level.players()) {
            if (scope.includes(encounterPlayer(player)) && ChaseMath.withinRadius(
                    player.getX(), player.getZ(), nestX, nestZ, ChaseMath.ADVANCEMENT_RADIUS)) {
                viewers.add(player);
            }
        }
        return viewers;
    }

    // ---------------------------------------------------------------- fireball car (§3.4)

    private static void tickPendingCar(ServerLevel level, DragonChaseSavedData data, long now) {
        if (data.pendingCarKind == null) {
            return;
        }
        if (now > data.pendingCarDeadline) {
            data.pendingCarKind = null;
            data.setDirty();
            return;
        }
        if (now < data.pendingCarRetryAt) {
            return;
        }
        data.pendingCarRetryAt = now + BUILD_RETRY_TICKS;
        CarKind kind = data.pendingCarKind;
        if (!DragonCars.footprintReady(level, kind, data.pendingCarX)) {
            return;
        }
        ServerSubLevel car = kind == CarKind.BRAKE
                ? DragonCars.buildBrakeCar(level, data.pendingCarX, data.pendingCarVx)
                : DragonCars.buildCrystalCar(level, data.pendingCarX, data.pendingCarVx);
        if (car != null) {
            data.pendingCarKind = null;
            data.setDirty();
        }
    }

    // ---------------------------------------------------------------- chase BGM

    /**
     * The one-way Phase B transition, called both from the damage callback and from every chase
     * tick: whoever sees the first drop below 50% HP flips the persisted latch, rolls the Phase B
     * track and tells the clients to crossfade.
     *
     * <p>The latch is persisted, so crystal healing back above 50% changes nothing and a reloaded
     * chase cannot re-roll its music. A killing blow is not a drop: health must stay strictly above
     * zero, and a dragon already in its death animation is ignored outright.
     */
    static void maybeTriggerPhaseB(ServerLevel level, DragonChaseSavedData data, ChaseDragonHandle dragon) {
        if (dragon.mode() == ChaseDragonHandle.Mode.DYING) {
            return;
        }
        long now = level.getGameTime();
        if (ChaseMusicMath.shouldTriggerPhaseB(data.phaseBTriggered,
                data.phase == DragonChaseSavedData.Phase.ACTIVE, dragon.getHealth(), dragon.getMaxHealth())) {
            data.phaseBTriggered = true;
            data.musicPhase = ChaseMusicPhase.PHASE_B;
            data.phaseBTrack = level.random.nextInt(ChaseMusicMath.TRACK_COUNT);
            data.setDirty();
        }
        if (!data.showcasePending()) {
            return;
        }
        if (data.phaseBShowcaseStartTick >= 0L) {
            if (!isShowcasing(dragon)) {
                // SavedData and the entity have separate snapshots. Never replay an introduction
                // when the dragon already saved a later flight mode.
                data.finishPhaseBShowcase(now);
            }
        } else if (isShowcasing(dragon) || dragon.startPhaseBShowcase()) {
            data.phaseBShowcaseStartTick = now;
            data.showcaseQueuedBreathFraction = (double) dragon.getHealth() / dragon.getMaxHealth();
            data.setDirty();
        }
    }

    private static void resetMusic(ServerLevel level) {
        resetMusicExcept(level, Set.of());
    }

    private static void resetMusicExcept(ServerLevel level, Set<UUID> continuing) {
        MUSIC.drain((id, state) -> {
            if (continuing.contains(id)) {
                return;
            }
            ServerPlayer player = level.getServer().getPlayerList().getPlayer(id);
            if (player != null) {
                sendMusic(player, state, false);
            }
        });
    }

    /** A destroyed active dragon (including /kill) cannot leave behind an active encounter. */
    public static void onChaseDragonRemoved(UUID dragonId) {
        ServerLevel level = rotatingLevel();
        if (level == null || dragonId == null) {
            return;
        }
        ChaseEntityTickets.releaseChase(level, dragonId);
        DragonChaseSavedData data = DragonChaseSavedData.get(level);
        if (dragonId.equals(data.dragonId) && data.phase == DragonChaseSavedData.Phase.ACTIVE) {
            // The removal callback can run inside the entity's own remove(). Clear the id first.
            data.dragonId = null;
            failChase(level, data);
        }
    }

    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            syncMusicOnArrival(player);
            ChaseWorldCrystals.syncPillarsTo(player);
        }
    }

    public static void onPlayerChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            syncMusicOnArrival(player);
            ChaseWorldCrystals.syncPillarsTo(player);
        }
    }

    static void onPlayerRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            syncMusicOnArrival(player);
            ChaseWorldCrystals.syncPillarsTo(player);
        }
    }

    static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        MUSIC.forget(event.getEntity().getUUID());
    }

    private static void syncMusicOnArrival(ServerPlayer player) {
        MUSIC.forget(player.getUUID());
        ServerLevel level = player.serverLevel();
        if (!level.dimension().equals(DimBlendRegistries.ROTATING_LEVEL)) {
            sendMusic(player, ChaseMusicAudience.State.NONE, false);
            return;
        }
        DragonChaseSavedData data = DragonChaseSavedData.get(level);
        ServerSubLevel nest = ChaseTrackScan.byId(level, data.nestId);
        ChaseEncounterScope scope = encounterScope(level, data, nest, targetConsist(level, data),
                RegionLanes.bandSize(level));
        syncMusic(player, data, scope, false);
    }

    private static void syncMusic(ServerPlayer player, DragonChaseSavedData data, ChaseEncounterScope scope,
            boolean tick) {
        boolean included = scope != null && scope.includes(encounterPlayer(player));
        ChaseMusicAudience.State previous = MUSIC.previous(player.getUUID());
        // The one-shot epilogue finishes for its original audience as long as they stay in range.
        if (included && data.phase == DragonChaseSavedData.Phase.WON && previous != null
                && previous.phase() == ChaseMusicPhase.PHASE_END) {
            return;
        }
        ChaseMusicPhase phase = ChaseMusicStatePayload.audiblePhase(data.musicPhase,
                data.phase == DragonChaseSavedData.Phase.ACTIVE);
        ChaseMusicAudience.State next = switch (phase) {
            case PHASE_A -> new ChaseMusicAudience.State(phase, data.phaseATrack);
            case PHASE_B -> new ChaseMusicAudience.State(phase, data.phaseBTrack);
            default -> ChaseMusicAudience.State.NONE;
        };
        next = next.within(included);
        if (MUSIC.update(player.getUUID(), next)) {
            boolean crossfade = tick && next.phase() == ChaseMusicPhase.PHASE_B && previous != null
                    && previous.phase() == ChaseMusicPhase.PHASE_A;
            sendMusic(player, next, crossfade);
        }
    }

    private static void sendMusic(ServerPlayer player, ChaseMusicAudience.State state, boolean crossfade) {
        ChaseMusicStatePayload.send(player, state.phase(), state.track(), crossfade);
    }

    // ---------------------------------------------------------------- transition helpers

    private static void abandonChase(ServerLevel level, DragonChaseSavedData data) {
        DragonCars.releaseNestTicket(level, ChaseTrackScan.byId(level, data.nestId));
        forgetChase(level, data);
    }

    private static void forgetChase(ServerLevel level, DragonChaseSavedData data) {
        discardDragon(level, data);
        clearCombat(level, data);
        if (data.phase == DragonChaseSavedData.Phase.WON) {
            releaseSpeedFloor(level, data);
        }
        resetMusic(level);
        data.forgetChase();
    }

    public static void failChase(ServerLevel level, DragonChaseSavedData data) {
        ServerSubLevel nest = ChaseTrackScan.byId(level, data.nestId);
        abandonChase(level, data);
        if (nest != null) {
            DragonCarriages.removeNow(level, nest);
        }
    }

    private static void clearCombat(ServerLevel level, DragonChaseSavedData data) {
        // §3.4 batch 1204: held breath curtains are deliberately NOT cleared here — they are bound
        // to the ender latch (HeldBreathCurtains.tick), which may outlive the chase that fired it.
        data.breathZones.clear();
        // World crystals stop healing/counting, but keep their 8 s lifetime and pillar until
        // tickLifetimes expires them; syncPillars below reads worldCrystalSpawnTicks.
        data.worldCrystalIds.clear();
        data.crystalDropFireballs.clear();
        data.pendingCarKind = null;
        data.musicPhase = ChaseMusicPhase.IDLE;
        data.nestTicketEnsured = false;
        data.setDirty();
        clearMarker(data);
        ChaseSpawnRule.clear(level);
        ChaseEntityTickets.releaseChase(level, data.dragonId);
        DragonCarriages.retireHealing(level);
        ChaseDragonHandle dragon = data.dragonId == null ? null : ChaseDragons.find(level, data.dragonId);
        if (dragon != null) {
            dragon.setHealingCrystals(List.of());
            dragon.setHealingCrystalCount(0);
        }
        DragonCarriages.syncCrystalMounts(level);
        ChaseWorldCrystals.syncPillars(level, data);
    }

    /** §3.6: pay the shared reward once, then release the combat state. */
    public static void killChase(ServerLevel level, DragonChaseSavedData data) {
        if (!ChaseSettlement.canSettle(data.phase == DragonChaseSavedData.Phase.ACTIVE, data.settledGeneration)) {
            return;
        }
        ServerSubLevel nest = ChaseTrackScan.byId(level, data.nestId);
        if (nest == null) {
            return;
        }
        ChaseEncounterScope scope = encounterScope(level, data, nest, targetConsist(level, data),
                RegionLanes.bandSize(level));
        List<ServerPlayer> audience = scope == null ? List.of() : level.players().stream()
                .filter(player -> scope.includes(encounterPlayer(player))).toList();
        int endTrack = ChaseMusicMath.phaseEndTrack(data.phaseATrack);
        int generation = data.generation;
        try {
            data.checkpointVictory(level);
        } catch (IOException error) {
            long now = level.getGameTime();
            if (lastErrorLogTick == Long.MIN_VALUE || now - lastErrorLogTick >= ERROR_LOG_INTERVAL) {
                lastErrorLogTick = now;
                DimBlendDragonChase.LOGGER.error("Cannot checkpoint Dragon Chase victory for {}", data.nestId, error);
            }
            return;
        }
        try {
            long seed = level.getSeed() * 31L + generation;
            DragonCars.placeNestRewards(level, nest, seed);
            ChaseAdvancements.grantTo(level, audience.stream().filter(ServerPlayer::isAlive)
                    .filter(player -> !player.isSpectator()).toList(), ChaseAdvancements.RESPAWN_DRAGON,
                    ChaseAdvancements.RESPAWN_DRAGON_CRITERION);
        } finally {
            clearCombat(level, data);
            finishVictoryMusic(level, audience, endTrack);
        }
    }

    private static void finishVictoryMusic(ServerLevel level, List<ServerPlayer> audience, int endTrack) {
        Set<UUID> continuing = new HashSet<>();
        audience.forEach(player -> continuing.add(player.getUUID()));
        resetMusicExcept(level, continuing);
        ChaseMusicAudience.State outro = new ChaseMusicAudience.State(ChaseMusicPhase.PHASE_END, endTrack);
        for (ServerPlayer player : audience) {
            MUSIC.update(player.getUUID(), outro);
            sendMusic(player, outro, true);
        }
    }

    private static void discardDragon(ServerLevel level, DragonChaseSavedData data) {
        UUID id = data.dragonId;
        data.dragonId = null;
        if (id != null) {
            ChaseDragonHandle dragon = ChaseDragons.find(level, id);
            if (dragon != null) {
                dragon.setHealingCrystals(List.of());
                dragon.discardSilently();
            }
            ChaseEntityTickets.releaseChase(level, id);
        }
    }

    /** A dragon restored from a chunk can outlive the chase that spawned it. */
    public static boolean isCurrentDragon(ServerLevel level, UUID dragonId, ChaseDragonHandle.Mode mode) {
        if (!level.dimension().equals(DimBlendRegistries.ROTATING_LEVEL)) {
            return true;
        }
        DragonChaseSavedData data = DragonChaseSavedData.get(level);
        return dragonId.equals(data.prologueDragonId) || dragonId.equals(data.dragonId)
                && (data.phase == DragonChaseSavedData.Phase.ACTIVE || mode == ChaseDragonHandle.Mode.DYING);
    }

    // ---------------------------------------------------------------- debug entry points

    /** {@code /dragonchase prologue}: spawn at the nearest force-loaded sub-level, ignoring region rules. */
    public static boolean debugPrologue(ServerLevel level, double nearX, double nearZ) {
        List<ChaseTrackScan.Car> all = new ArrayList<>();
        for (ChaseTrackScan.Car car : ChaseTrackScan.forceLoaded(level)) {
            if (!ChaseTrackScan.isIdleDepotCar(level, car.id())) {
                all.add(car);
            }
        }
        ChaseTrackScan.Car nearest = nearest(all, nearX, nearZ);
        if (nearest == null) {
            return false;
        }
        DragonChaseSavedData data = DragonChaseSavedData.get(level);
        if (data.prologueDragonId != null) {
            ChaseDragonHandle previous = ChaseDragons.find(level, data.prologueDragonId);
            if (previous != null) {
                previous.discardSilently();
            }
        }
        Vec3 pos = new Vec3(nearest.centerX(), ChaseMath.TRACK_Y + ChaseMath.PROLOGUE_HEIGHT, nearest.centerZ());
        ChaseDragonHandle dragon = ChaseDragons.spawnPrologue(level, pos);
        data.prologueUsed = true;
        data.prologueDragonId = dragon.uuid();
        data.prologueDeparting = false;
        data.prologueDamageTaken = false;
        data.prologueSpawnTime = level.getGameTime();
        data.prologueSlowTicks = 0;
        data.orbitX = nearest.centerX();
        data.orbitZ = nearest.centerZ();
        data.setDirty();
        return true;
    }

    /** {@code /dragonchase nest}: queue one 300 blocks ahead of the nearest corridor car, ignoring rules. */
    public static boolean debugNest(ServerLevel level, double nearX, double nearZ) {
        int bandSize = RegionLanes.bandSize(level);
        if (bandSize <= 0) {
            return false;
        }
        DragonChaseSavedData data = DragonChaseSavedData.get(level);
        failChase(level, data);
        Set<UUID> nonCrew = DragonCarriages.activeCarIds(level);
        List<ChaseTrackScan.Car> corridor = ChaseTrackScan.corridor(level, ChaseTrackScan.forceLoaded(level));
        ChaseTrackScan.Car nearest = nearest(corridor.stream().filter(car -> !nonCrew.contains(car.id())).toList(),
                nearX, nearZ);
        if (nearest == null) {
            return false;
        }
        int x = Mth.floor(nearest.centerX()) + DEBUG_NEST_AHEAD;
        rememberTarget(data, nearest);
        data.pendingNestX = x;
        data.nestRegion = ChaseMath.regionOf(x, bandSize);
        data.phase = DragonChaseSavedData.Phase.WAITING;
        data.pendingNestRetryAt = 0L;
        data.setDirty();
        return true;
    }

    /** {@code /dragonchase fireball}: the §3.4 shot and its cooldown, no swoop. */
    public static boolean debugFireball(ServerLevel level) {
        DragonChaseSavedData data = DragonChaseSavedData.get(level);
        ChaseDragonHandle dragon = data.dragonId == null ? null : ChaseDragons.find(level, data.dragonId);
        if (dragon == null || data.nestId == null) {
            return false;
        }
        Vec3 target = new Vec3(data.nestCenterX - ChaseMath.FIREBALL_BACK, ChaseMath.FIREBALL_Y, 0.0D);
        if (!dragon.fireFireballAt(target)) {
            return false;
        }
        data.fireballAccumulator = 0.0D;
        data.fireballCooldownUntil = level.getGameTime() + ChaseMath.FIREBALL_COOLDOWN_TICKS;
        data.setDirty();
        return true;
    }

    /** {@code /dragonchase breath}: the §3.4 breath animation; the zone appears on its callback. */
    public static boolean debugBreath(ServerLevel level) {
        DragonChaseSavedData data = DragonChaseSavedData.get(level);
        ChaseDragonHandle dragon = data.dragonId == null ? null : ChaseDragons.find(level, data.dragonId);
        if (dragon == null || data.nestId == null) {
            return false;
        }
        if (!breatheBehindNest(dragon, data.nestCenterX)) {
            return false;
        }
        if (level != null) {
            TrainBrakeService.get().onDragonBreathSpray(level);
        }
        return true;
    }

    /** {@code /dragonchase kill}: the kill branch without waiting for the last hit. */
    public static boolean debugKill(ServerLevel level) {
        DragonChaseSavedData data = DragonChaseSavedData.get(level);
        if (data.phase != DragonChaseSavedData.Phase.ACTIVE) {
            return false;
        }
        ChaseDragonHandle dragon = data.dragonId == null ? null : ChaseDragons.find(level, data.dragonId);
        if (dragon instanceof Entity entity && dragon.isAliveAndLoaded()) {
            // The real thing: hurt goes through the dragon's own death path, so the vanilla death
            // animation and sound play and onKilled -> killChase runs exactly once.
            return entity.hurt(level.damageSources().genericKill(), Float.MAX_VALUE);
        }
        killChase(level, data);
        discardDragon(level, data);
        return true;
    }

    /** {@code /dragonchase fail}: the lose branch. */
    public static boolean debugFail(ServerLevel level) {
        DragonChaseSavedData data = DragonChaseSavedData.get(level);
        if (data.nestId == null && data.dragonId == null) {
            return false;
        }
        failChase(level, data);
        return true;
    }

    /** {@code /dragonchase reset}: forget the chase, the prologue and the used regions. */
    public static void debugReset(ServerLevel level) {
        DragonChaseSavedData data = DragonChaseSavedData.get(level);
        discardDragon(level, data);
        DragonCarriages.clearAll(level);
        ChaseDragonHandle prologue = data.prologueDragonId == null
                ? null
                : ChaseDragons.find(level, data.prologueDragonId);
        if (prologue != null) {
            prologue.discardSilently();
        }
        clearCombat(level, data);
        releaseSpeedFloor(level, data);
        resetMusic(level);
        ChaseEntityTickets.clear(level);
        data.forgetEverything();
        ChaseSpawnRule.clear(level);
    }

    public static void debugSetGeneration(ServerLevel level, int generation) {
        DragonChaseSavedData data = DragonChaseSavedData.get(level);
        data.generation = Math.max(1, generation);
        data.setDirty();
    }

    /**
     * §3.4: the single place that decides whether the dragon shoots or breathes now. Called every
     * tick and on every hit, so a threshold reached while the dragon was retreating, shooting or
     * breathing is retried on the first tick it is free instead of being swallowed forever.
     *
     * <p>Breath has priority over the fireball: health thresholds are one-shot milestones, while
     * the fireball accumulator simply waits. A refused action leaves its state untouched, so
     * nothing is lost.
     */
    static void tryDispatchDragonActions(ServerLevel level, DragonChaseSavedData data, ChaseDragonHandle dragon,
            double nestX, long now) {
        if (!dragon.canStartChaseAction()) {
            return;
        }
        // Real health from the entity (the cap and crystal healing are applied there).
        double fraction = dragon.getMaxHealth() > 0.0F ? dragon.getHealth() / dragon.getMaxHealth() : 1.0D;
        int index = ChaseMath.firstUnfiredThreshold(Math.min(fraction, data.showcaseQueuedBreathFraction),
                data.breathFired);
        if (index >= 0 && breatheBehindNest(dragon, nestX)) {
            // Breath was really laid down: unlock the guide card "Ender Brake" for the players of
            // this level (the service also latches bathed consists through ChaseBreathZones).
            if (level != null) {
                TrainBrakeService.get().onDragonBreathSpray(level);
            }
            data.breathFired[index] = true;
            if (ChaseMath.firstUnfiredThreshold(data.showcaseQueuedBreathFraction, data.breathFired) < 0) {
                data.showcaseQueuedBreathFraction = 1.0D;
            }
            data.setDirty();
            return;
        }
        if (ChaseMath.fireballReady(data.fireballAccumulator, DragonChaseTuning.fireballDamageThreshold())
                && dragon.fireFireballAt(
                        new Vec3(nestX - ChaseMath.FIREBALL_BACK, ChaseMath.FIREBALL_Y, 0.0D))) {
            data.fireballAccumulator = 0.0D;
            data.fireballCooldownUntil = now + ChaseMath.FIREBALL_COOLDOWN_TICKS;
            data.setDirty();
        }
    }

    /**
     * The breath segment §3.4 lays on the track: ~40 blocks behind the nest, from far to near.
     *
     * @return true when the dragon accepted the manoeuvre; a busy dragon returns false and the
     *         caller must leave its threshold unfired
     */
    static boolean breatheBehindNest(ChaseDragonHandle dragon, double nestX) {
        return dragon.breatheOnto(new Vec3(nestX - ChaseMath.BREATH_BACK_FROM, ChaseMath.FIREBALL_Y, 0.0D),
                new Vec3(nestX - ChaseMath.BREATH_BACK_TO, ChaseMath.FIREBALL_Y, 0.0D));
    }

    private static ChaseTrackScan.Car nearest(List<ChaseTrackScan.Car> cars, double x, double z) {
        ChaseTrackScan.Car best = null;
        double bestDistance = Double.MAX_VALUE;
        for (ChaseTrackScan.Car car : cars) {
            double dx = car.centerX() - x;
            double dz = car.centerZ() - z;
            double distance = dx * dx + dz * dz;
            if (distance < bestDistance) {
                bestDistance = distance;
                best = car;
            }
        }
        return best;
    }

    // ---------------------------------------------------------------- shared geometry

    static double centerX(ServerSubLevel sub) {
        return sub.boundingBox().center(CENTER).x;
    }

    static double centerZ(ServerSubLevel sub) {
        return sub.boundingBox().center(CENTER).z;
    }

    /** The rotating level of the running server, or null (used by callbacks that only get a handle). */
    static ServerLevel rotatingLevel() {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        return server == null ? null : server.getLevel(DimBlendRegistries.ROTATING_LEVEL);
    }

    private ChaseDirector() {
    }
}
