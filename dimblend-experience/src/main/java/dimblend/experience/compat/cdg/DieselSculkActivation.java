package dimblend.experience.compat.cdg;

import com.jesz.createdieselgenerators.content.diesel_engine.IEngine;
import com.jesz.createdieselgenerators.content.diesel_engine.modular.ModularDieselEngineBlock;
import com.jesz.createdieselgenerators.content.diesel_engine.modular.ModularDieselEngineBlockEntity;
import dimblend.experience.advancement.guide.GuideTriggerHandler;
import dimblend.experience.advancement.guide.GuideTriggerRules;
import dimblend.experience.compat.cdg.DieselSculkRules.EngineKind;
import dimblend.experience.compat.create.TrainSculkAttribution;
import dimblend.experience.compat.create.WhistleSculkRules;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.VibrationParticleOption;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.SculkSensorBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.SculkSensorBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.gameevent.BlockPositionSource;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * 批次 1229 N6：三款柴油机运转每 8 秒随机向半径内一个闲置潜声传感器发射可见声波粒子，
 * 并在声波抵达时激活该传感器（归属同列编组乘客，接入尖啸器与监守者链路）。
 */
public final class DieselSculkActivation {

    private static final int MAX_PENDING_PER_DIM = 128;
    private static final double PARTICLE_VIEW_RADIUS_SQR = 96.0D * 96.0D;
    private static final int VIEWER_SAMPLE_INTERVAL_TICKS = 4;

    private record SensorCandidate(BlockPos pos, Vec3 worldCenter, boolean mainWorld) {
    }

    private record PendingActivation(
            long startTick,
            long fireTick,
            BlockPos sensorPos,
            Vec3 sensorWorldCenter,
            boolean mainWorld,
            BlockPos engineOriginPos,
            Vec3 engineWorldOrigin,
            double fallbackRadius,
            Set<UUID> particleReceivers,
            Set<UUID> particleViewers) {
    }

    private static final Map<ResourceKey<Level>, List<PendingActivation>> PENDING = new HashMap<>();
    private static boolean registered;

    private DieselSculkActivation() {
    }

    public static void register() {
        if (registered) {
            return;
        }
        registered = true;
        NeoForge.EVENT_BUS.addListener(DieselSculkActivation::onServerTickPost);
        NeoForge.EVENT_BUS.addListener(DieselSculkActivation::onLevelUnload);
        NeoForge.EVENT_BUS.addListener(DieselSculkActivation::onServerStopping);
    }

    /** 单台正在运转的柴油机到达 8 秒节拍时触发：按有效半径挑 1 个随机潜声传感器，发射声波粒子并排程激活。 */
    public static boolean pulse(ServerLevel level, IEngine engine, int radius) {
        if (level == null || engine == null || radius <= 0) {
            return false;
        }
        try {
            return pulseInternal(level, engine, radius);
        } catch (RuntimeException | LinkageError failure) {
            return false;
        }
    }

    private static boolean pulseInternal(ServerLevel level, IEngine engine, int radius) {
        BlockPos enginePos = engine.self().getBlockPos();
        Vec3 localOrigin = computeLocalOrigin(engine, enginePos);
        boolean sableLoaded = SableAccess.loaded();
        Object engineSub = sableLoaded ? SableAccess.subLevelAt(level, enginePos) : null;
        Vec3 worldOrigin = engineSub != null ? SableAccess.transformToWorld(engineSub, localOrigin) : localOrigin;
        if (worldOrigin == null) {
            return false;
        }

        List<SensorCandidate> candidates = new ArrayList<>();
        double radiusSq = (double) radius * (double) radius;
        collectMainWorldSensors(level, worldOrigin, radius, radiusSq, candidates);
        if (sableLoaded) {
            SableAccess.collectSubLevelSensors(level, worldOrigin, radius, radiusSq, candidates);
        }
        if (candidates.isEmpty()) {
            return false;
        }

        SensorCandidate picked = candidates.get(level.random.nextInt(candidates.size()));
        double dist = worldOrigin.distanceTo(picked.worldCenter());
        int arrivalTicks = DieselSculkRules.particleArrivalTicks(dist);

        Set<UUID> receivers = emitSlowVibrationParticle(level, worldOrigin, picked.worldCenter(), arrivalTicks);

        List<PendingActivation> queue = PENDING.computeIfAbsent(level.dimension(), ignored -> new ArrayList<>());
        if (queue.size() >= MAX_PENDING_PER_DIM) {
            queue.remove(0);
        }
        long now = level.getGameTime();
        PendingActivation pending = new PendingActivation(
                now,
                now + arrivalTicks,
                picked.pos(),
                picked.worldCenter(),
                picked.mainWorld(),
                enginePos.immutable(),
                worldOrigin,
                radius,
                receivers,
                new HashSet<>());
        sampleParticleViewers(level, pending, now);
        queue.add(pending);
        return true;
    }

    private static Vec3 computeLocalOrigin(IEngine engine, BlockPos pos) {
        Vec3 base = Vec3.atCenterOf(pos);
        if (engine instanceof ModularDieselEngineBlockEntity modular && modular.isController()) {
            int len = Math.max(1, modular.getHeight());
            if (len > 1) {
                Direction.Axis axis = modular.getBlockState().getValue(ModularDieselEngineBlock.FACING).getAxis();
                double shift = (len - 1) * 0.5D;
                return axis == Direction.Axis.X ? base.add(shift, 0.0D, 0.0D) : base.add(0.0D, 0.0D, shift);
            }
        }
        return base;
    }

    private static Set<UUID> emitSlowVibrationParticle(
            ServerLevel level, Vec3 worldOrigin, Vec3 targetWorldCenter, int arrivalTicks) {
        BlockPos visualTarget = BlockPos.containing(targetWorldCenter);
        VibrationParticleOption particle = new VibrationParticleOption(
                new BlockPositionSource(visualTarget), arrivalTicks);
        double sx = worldOrigin.x;
        double sy = worldOrigin.y + 0.5D;
        double sz = worldOrigin.z;
        Set<UUID> receivers = new HashSet<>();
        for (ServerPlayer player : level.players()) {
            Vec3 playerWorld = TrainSculkAttribution.projectPlayerToWorld(level, player);
            if (playerWorld.distanceToSqr(sx, sy, sz) <= PARTICLE_VIEW_RADIUS_SQR
                    || playerWorld.distanceToSqr(targetWorldCenter) <= PARTICLE_VIEW_RADIUS_SQR) {
                level.sendParticles(player, particle, true, sx, sy, sz, 1, 0.0D, 0.0D, 0.0D, 0.0D);
                // 仅登记深暗区域内尚未解锁「保持安静」的玩家；非深暗区或已解锁玩家完全跳过视线采样（零射线开销）。
                if (GuideTriggerHandler.needsDeeperSensorGuide(player)) {
                    receivers.add(player.getUUID());
                }
            }
        }
        return receivers;
    }

    private static void sampleParticleViewers(ServerLevel level, PendingActivation pending, long now) {
        if (GuideTriggerRules.DIESEL_SENSOR_VISIBILITY_MODE
                == GuideTriggerRules.DieselSensorVisibilityMode.WITHIN_PARTICLE_RANGE
                || pending.particleReceivers().isEmpty()
                || pending.particleViewers().size() >= pending.particleReceivers().size()) {
            return;
        }
        long span = Math.max(1L, pending.fireTick() - pending.startTick());
        double progress = Mth.clamp((double) (now - pending.startTick()) / (double) span, 0.0D, 1.0D);
        Vec3 start = pending.engineWorldOrigin().add(0.0D, 0.5D, 0.0D);
        Vec3 particlePos = start.lerp(pending.sensorWorldCenter(), progress);
        var playerList = level.getServer().getPlayerList();
        for (UUID playerId : pending.particleReceivers()) {
            if (pending.particleViewers().contains(playerId)) {
                continue;
            }
            ServerPlayer player = playerList.getPlayer(playerId);
            if (player == null || player.serverLevel() != level || !player.isAlive() || player.isSpectator()) {
                continue;
            }
            Vec3 eye = TrainSculkAttribution.projectPlayerToWorld(level, player)
                    .add(0.0D, player.getEyeHeight(), 0.0D);
            Vec3 look = player.getViewVector(1.0F);
            if (!GuideTriggerRules.isWithinFieldOfView(
                    eye, look, particlePos, PARTICLE_VIEW_RADIUS_SQR, GuideTriggerRules.PARTICLE_FOV_MIN_COS)) {
                continue;
            }
            BlockHitResult hit = level.clip(new ClipContext(
                    eye, particlePos, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, player));
            if (hit.getType() == HitResult.Type.MISS
                    || hit.getLocation().distanceToSqr(particlePos) <= 2.25D) {
                pending.particleViewers().add(playerId);
            }
        }
    }

    private static void awardDeeperSensorGuide(ServerLevel level, PendingActivation pending) {
        sampleParticleViewers(level, pending, level.getGameTime());
        var playerList = level.getServer().getPlayerList();
        switch (GuideTriggerRules.DIESEL_SENSOR_VISIBILITY_MODE) {
            case WITHIN_PARTICLE_RANGE -> {
                for (UUID playerId : pending.particleReceivers()) {
                    ServerPlayer player = playerList.getPlayer(playerId);
                    if (player != null && player.serverLevel() == level) {
                        GuideTriggerHandler.grantDeeperSensor(player);
                    }
                }
            }
            case LOS_ONLY -> {
                for (UUID playerId : pending.particleViewers()) {
                    ServerPlayer player = playerList.getPlayer(playerId);
                    if (player != null && player.serverLevel() == level) {
                        GuideTriggerHandler.grantDeeperSensor(player);
                    }
                }
            }
            case LOS_WITH_FALLBACK -> {
                boolean anyDeeperViewer = false;
                for (UUID playerId : pending.particleViewers()) {
                    ServerPlayer player = playerList.getPlayer(playerId);
                    if (player != null && player.serverLevel() == level
                            && GuideTriggerHandler.isInDeeperLane(level, player.blockPosition())) {
                        anyDeeperViewer = true;
                        GuideTriggerHandler.grantDeeperSensor(player);
                    }
                }
                if (anyDeeperViewer) {
                    return;
                }
                double maxDistSq = GuideTriggerRules.DIESEL_SENSOR_FALLBACK_RADIUS
                        * GuideTriggerRules.DIESEL_SENSOR_FALLBACK_RADIUS;
                ServerPlayer nearestNonSable = null;
                double nearestDistSq = maxDistSq;
                for (ServerPlayer player : level.players()) {
                    if (!player.isAlive() || player.isSpectator()
                            || TrainSculkAttribution.isPlayerOnTrain(level, player)
                            || !GuideTriggerHandler.isInDeeperLane(level, player.blockPosition())) {
                        continue;
                    }
                    double dSq = player.position().distanceToSqr(pending.engineWorldOrigin());
                    if (dSq <= nearestDistSq) {
                        nearestDistSq = dSq;
                        nearestNonSable = player;
                    }
                }
                if (nearestNonSable != null) {
                    GuideTriggerHandler.grantDeeperSensor(nearestNonSable);
                }
            }
        }
    }

    private static void onServerTickPost(ServerTickEvent.Post event) {
        if (PENDING.isEmpty()) {
            return;
        }
        var server = event.getServer();
        Iterator<Map.Entry<ResourceKey<Level>, List<PendingActivation>>> dimIt = PENDING.entrySet().iterator();
        while (dimIt.hasNext()) {
            Map.Entry<ResourceKey<Level>, List<PendingActivation>> entry = dimIt.next();
            ServerLevel level = server.getLevel(entry.getKey());
            if (level == null) {
                dimIt.remove();
                continue;
            }
            long now = level.getGameTime();
            List<PendingActivation> list = entry.getValue();
            Iterator<PendingActivation> it = list.iterator();
            while (it.hasNext()) {
                PendingActivation pending = it.next();
                if (now >= pending.fireTick()) {
                    it.remove();
                    firePending(level, pending);
                } else if ((now - pending.startTick()) % VIEWER_SAMPLE_INTERVAL_TICKS == 0) {
                    sampleParticleViewers(level, pending, now);
                }
            }
            if (list.isEmpty()) {
                dimIt.remove();
            }
        }
    }

    private static void firePending(ServerLevel level, PendingActivation pending) {
        try {
            BlockPos sensorPos = pending.sensorPos();
            int cx = sensorPos.getX() >> 4;
            int cz = sensorPos.getZ() >> 4;
            boolean chunkLoaded = level.getChunkSource().getChunkNow(cx, cz) != null;
            boolean neighborhoodLoaded = pending.mainWorld() && isMainWorldNeighborhoodLoaded(level, cx, cz);
            boolean subLevelAlive = !pending.mainWorld()
                    && SableAccess.loaded()
                    && SableAccess.isSubLevelAliveAt(level, sensorPos);
            if (!DieselSculkRules.canFireSensorNow(
                    pending.mainWorld(), chunkLoaded, neighborhoodLoaded, subLevelAlive)) {
                return;
            }
            BlockState state = level.getBlockState(sensorPos);
            if (!(state.getBlock() instanceof SculkSensorBlock sensor) || !SculkSensorBlock.canActivate(state)) {
                return;
            }
            Object engineSub = SableAccess.loaded() ? SableAccess.subLevelAt(level, pending.engineOriginPos()) : null;
            ServerPlayer source = TrainSculkAttribution.resolveSourcePlayer(
                    level, engineSub, pending.engineWorldOrigin(), pending.fallbackRadius());
            TrainSculkAttribution.recordTrainTrigger(level, pending.sensorWorldCenter(), source);
            if (level.getBlockEntity(sensorPos) instanceof SculkSensorBlockEntity sensorBe) {
                sensorBe.setLastVibrationFrequency(DieselSculkRules.ACTIVATE_FREQUENCY);
            }
            sensor.activate(source, level, sensorPos, state,
                    DieselSculkRules.ACTIVATE_POWER, DieselSculkRules.ACTIVATE_FREQUENCY);
            awardDeeperSensorGuide(level, pending);
        } catch (RuntimeException | LinkageError ignored) {
            // 区块卸载或传感器变化时安静忽略
        }
    }

    private static void collectMainWorldSensors(
            ServerLevel level, Vec3 origin, int radius, double radiusSq, List<SensorCandidate> out) {
        int minCx = Math.floorDiv((int) Math.floor(origin.x - radius), 16);
        int maxCx = Math.floorDiv((int) Math.floor(origin.x + radius), 16);
        int minCz = Math.floorDiv((int) Math.floor(origin.z - radius), 16);
        int maxCz = Math.floorDiv((int) Math.floor(origin.z + radius), 16);
        boolean sableLoaded = SableAccess.loaded();
        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                if (sableLoaded && SableAccess.isInPlotGrid(level, cx, cz)) {
                    continue;
                }
                if (!isMainWorldNeighborhoodLoaded(level, cx, cz)) {
                    continue;
                }
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) {
                    continue;
                }
                for (Map.Entry<BlockPos, BlockEntity> entry : chunk.getBlockEntities().entrySet()) {
                    if (!(entry.getValue() instanceof SculkSensorBlockEntity)) {
                        continue;
                    }
                    BlockPos pos = entry.getKey();
                    BlockState state = chunk.getBlockState(pos);
                    if (!(state.getBlock() instanceof SculkSensorBlock) || !SculkSensorBlock.canActivate(state)) {
                        continue;
                    }
                    Vec3 worldCenter = Vec3.atCenterOf(pos);
                    if (worldCenter.distanceToSqr(origin) <= radiusSq) {
                        out.add(new SensorCandidate(pos.immutable(), worldCenter, true));
                    }
                }
            }
        }
    }

    private static boolean isMainWorldNeighborhoodLoaded(ServerLevel level, int cx, int cz) {
        return WhistleSculkRules.neighborhoodLoaded(cx, cz,
                (x, z) -> level.getChunkSource().getChunkNow(x, z) != null);
    }

    private static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel sl) {
            PENDING.remove(sl.dimension());
            TrainSculkAttribution.clearDimension(sl.dimension());
        }
    }

    private static void onServerStopping(ServerStoppingEvent event) {
        PENDING.clear();
        TrainSculkAttribution.clearAll();
    }

    private static final class SableAccess {
        private static boolean loaded() {
            return ModList.get().isLoaded("sable");
        }

        private static boolean isInPlotGrid(ServerLevel level, int cx, int cz) {
            try {
                return dev.ryanhcode.sable.companion.SableCompanion.INSTANCE.isInPlotGrid(level, cx, cz);
            } catch (RuntimeException | LinkageError ignored) {
                return false;
            }
        }

        @Nullable
        private static Object subLevelAt(ServerLevel level, BlockPos pos) {
            try {
                Object sub = dev.ryanhcode.sable.Sable.HELPER.getContaining(level, pos);
                return sub instanceof dev.ryanhcode.sable.sublevel.ServerSubLevel ? sub : null;
            } catch (RuntimeException | LinkageError ignored) {
                return null;
            }
        }

        private static boolean isSubLevelAliveAt(ServerLevel level, BlockPos pos) {
            try {
                Object sub = dev.ryanhcode.sable.Sable.HELPER.getContaining(level, pos);
                return sub instanceof dev.ryanhcode.sable.sublevel.ServerSubLevel serverSub
                        && !serverSub.isRemoved()
                        && serverSub.getLevel() == level;
            } catch (RuntimeException | LinkageError ignored) {
                return false;
            }
        }

        @Nullable
        private static Vec3 transformToWorld(Object subObj, Vec3 localPos) {
            try {
                if (!(subObj instanceof dev.ryanhcode.sable.sublevel.ServerSubLevel sub) || sub.isRemoved()) {
                    return null;
                }
                dev.ryanhcode.sable.companion.math.Pose3dc pose = sub.logicalPose();
                return pose == null ? null : pose.transformPosition(localPos);
            } catch (RuntimeException | LinkageError ignored) {
                return null;
            }
        }

        private static void collectSubLevelSensors(
                ServerLevel level, Vec3 origin, int radius, double radiusSq, List<SensorCandidate> out) {
            try {
                dev.ryanhcode.sable.api.sublevel.SubLevelContainer container =
                        dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(level);
                if (container == null) {
                    return;
                }
                for (dev.ryanhcode.sable.sublevel.SubLevel candidate : container.getAllSubLevels()) {
                    if (!(candidate instanceof dev.ryanhcode.sable.sublevel.ServerSubLevel sub)
                            || sub.isRemoved() || sub.getLevel() != level) {
                        continue;
                    }
                    dev.ryanhcode.sable.companion.math.BoundingBox3dc bb = sub.boundingBox();
                    if (bb == null) {
                        continue;
                    }
                    double dx = Math.max(0.0D, Math.max(bb.minX() - origin.x, origin.x - bb.maxX()));
                    double dy = Math.max(0.0D, Math.max(bb.minY() - origin.y, origin.y - bb.maxY()));
                    double dz = Math.max(0.0D, Math.max(bb.minZ() - origin.z, origin.z - bb.maxZ()));
                    if (dx * dx + dy * dy + dz * dz > radiusSq) {
                        continue;
                    }
                    dev.ryanhcode.sable.companion.math.Pose3dc pose = sub.logicalPose();
                    dev.ryanhcode.sable.sublevel.plot.LevelPlot plot = sub.getPlot();
                    if (pose == null || plot == null) {
                        continue;
                    }
                    for (dev.ryanhcode.sable.sublevel.plot.PlotChunkHolder holder : plot.getLoadedChunks()) {
                        LevelChunk chunk = holder == null ? null : holder.getChunk();
                        if (chunk == null) {
                            continue;
                        }
                        for (Map.Entry<BlockPos, BlockEntity> entry : chunk.getBlockEntities().entrySet()) {
                            if (!(entry.getValue() instanceof SculkSensorBlockEntity)) {
                                continue;
                            }
                            BlockPos plotPos = entry.getKey();
                            BlockState state = chunk.getBlockState(plotPos);
                            if (!(state.getBlock() instanceof SculkSensorBlock) || !SculkSensorBlock.canActivate(state)) {
                                continue;
                            }
                            Vec3 worldCenter = pose.transformPosition(Vec3.atCenterOf(plotPos));
                            if (worldCenter != null && worldCenter.distanceToSqr(origin) <= radiusSq) {
                                out.add(new SensorCandidate(plotPos.immutable(), worldCenter, false));
                            }
                        }
                    }
                }
            } catch (RuntimeException | LinkageError ignored) {
                // Sable 内部异常时保留主世界扫描结果
            }
        }
    }
}
