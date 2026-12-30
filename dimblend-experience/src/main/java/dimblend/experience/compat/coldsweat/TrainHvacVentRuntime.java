package dimblend.experience.compat.coldsweat;

import com.mojang.datafixers.util.Pair;
import com.momosoftworks.coldsweat.api.event.vanilla.BlockStateChangedEvent;
import com.momosoftworks.coldsweat.common.blockentity.BoilerBlockEntity;
import com.momosoftworks.coldsweat.common.blockentity.HearthBlockEntity;
import com.momosoftworks.coldsweat.common.blockentity.IceboxBlockEntity;
import com.momosoftworks.coldsweat.common.capability.handler.EntityTempManager;
import com.momosoftworks.coldsweat.config.ConfigSettings;
import com.momosoftworks.coldsweat.core.init.ModEffects;
import com.momosoftworks.coldsweat.util.math.CSMath;
import com.momosoftworks.coldsweat.util.world.SpreadPath;
import com.momosoftworks.coldsweat.util.world.WorldHelper;
import dimblend.blocks.compat.rail.TrainTubeActiveVent;
import dimblend.blocks.compat.rail.TrainTubeClimateBridge;
import dimblend.blocks.compat.rail.TrainTubeClimateMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.jetbrains.annotations.Nullable;

/**
 * 列车加压管道集中温控的 Cold Sweat 服务端运行时：
 * <ul>
 *   <li>向 {@link TrainTubeClimateBridge} 提供锅炉/冷冻盒泵驱检查与出风口阻挡检查；</li>
 *   <li>维护每处正在排放的烟囱出风口的密闭空间扩散（采用与 {@code HearthSpreadNoPoisonMixin} 相同的
 *       无投毒 BFS 规则），向封闭车厢内的生物施加暖意（{@code WARMTH}）或严寒（{@code FRIGIDNESS}）；</li>
 *   <li>把每台锅炉/冷冻盒当前实际供应的出风口份额回写给机器（用于 Q5 燃料消耗策略）。</li>
 * </ul>
 */
public final class TrainHvacVentRuntime implements TrainTubeClimateBridge.Provider {

    private static final Direction[] DIRECTIONS = Direction.values();
    private static final TrainHvacVentRuntime INSTANCE = new TrainHvacVentRuntime();

    private record VentKey(BlockPos smokestackPos, Direction outletFace, TrainTubeClimateMode mode) {
    }

    private static final Map<ServerLevel, Map<VentKey, VentSpreader>> SPREADERS = new HashMap<>();
    private static final Map<ServerLevel, Map<BlockPos, Integer>> LAST_MACHINE_SHARES = new HashMap<>();

    private TrainHvacVentRuntime() {
    }

    public static void register() {
        TrainTubeClimateBridge.installProvider(INSTANCE);
        NeoForge.EVENT_BUS.addListener(TrainHvacVentRuntime::onLevelTickPost);
        NeoForge.EVENT_BUS.addListener(TrainHvacVentRuntime::onBlockStateChanged);
        NeoForge.EVENT_BUS.addListener(TrainHvacVentRuntime::onLevelUnload);
        NeoForge.EVENT_BUS.addListener(TrainHvacVentRuntime::onServerStopping);
    }

    @Override
    public TrainTubeClimateMode inspectPumpSource(ServerLevel level, BlockPos machinePos, BlockPos pumpPos,
            Direction pumpFacing, float absRpm) {
        if (!TrainHvacHelper.isAuthorizedOutwardPump(level, machinePos, pumpFacing)) {
            return TrainTubeClimateMode.NONE;
        }
        BlockEntity be = TrainHvacHelper.blockEntityOrNull(level, machinePos);
        if (!(be instanceof HearthBlockEntity hearth) || !TrainHvacHelper.isBoilerOrIcebox(hearth)) {
            return TrainTubeClimateMode.NONE;
        }
        if (hearth instanceof PumpDrivenHvacAccess access && !access.dimblend$isPumpAttached()) {
            access.dimblend$refreshPumpAttachment();
        }
        if (!TrainHvacHelper.isActivelySupplyingGas(hearth)) {
            return TrainTubeClimateMode.NONE;
        }
        if (hearth instanceof BoilerBlockEntity) {
            return TrainTubeClimateMode.HOT;
        }
        if (hearth instanceof IceboxBlockEntity) {
            return TrainTubeClimateMode.COLD;
        }
        return TrainTubeClimateMode.NONE;
    }

    @Override
    public boolean isOutletBlocked(ServerLevel level, BlockPos outletAirPos, BlockState outletAirState,
            Direction fromDir, Direction outletFace) {
        return WorldHelper.isSpreadBlocked(level, outletAirState, outletAirPos, fromDir, outletFace);
    }

    @Override
    public boolean isVentOccupied(ServerLevel level, BlockPos smokestackPos) {
        return TrainHvacHelper.hasActiveUnseatedPlayerOnCarriage(level, smokestackPos);
    }

    @Override
    public void publishLevelSnapshot(ServerLevel level, List<TrainTubeActiveVent> activeVents,
            Map<BlockPos, Integer> machineServedVents) {
        // 1. 回写每台锅炉/冷冻盒当前实际供应的出风口份额（把之前有份额但本次归零的也清 0）
        Map<BlockPos, Integer> prevShares = LAST_MACHINE_SHARES.getOrDefault(level, Map.of());
        for (BlockPos oldPos : prevShares.keySet()) {
            if (!machineServedVents.containsKey(oldPos)) {
                BlockEntity be = TrainHvacHelper.blockEntityOrNull(level, oldPos);
                if (be instanceof PumpDrivenHvacAccess access) {
                    access.dimblend$setServedVentCount(0);
                }
            }
        }
        for (Map.Entry<BlockPos, Integer> entry : machineServedVents.entrySet()) {
            BlockEntity be = TrainHvacHelper.blockEntityOrNull(level, entry.getKey());
            if (be instanceof PumpDrivenHvacAccess access) {
                access.dimblend$setServedVentCount(entry.getValue());
            }
        }
        if (machineServedVents.isEmpty()) {
            LAST_MACHINE_SHARES.remove(level);
        } else {
            LAST_MACHINE_SHARES.put(level, Map.copyOf(machineServedVents));
        }

        // 2. 同步活跃出风口扩散器集合
        if (activeVents.isEmpty()) {
            SPREADERS.remove(level);
            return;
        }
        Map<VentKey, VentSpreader> current = SPREADERS.computeIfAbsent(level, k -> new HashMap<>());
        Set<VentKey> activeKeys = new HashSet<>(activeVents.size());
        for (TrainTubeActiveVent vent : activeVents) {
            if (vent.mode() != TrainTubeClimateMode.HOT && vent.mode() != TrainTubeClimateMode.COLD) {
                continue;
            }
            VentKey key = new VentKey(vent.smokestackPos(), vent.outletFace(), vent.mode());
            activeKeys.add(key);
            current.computeIfAbsent(key, k -> new VentSpreader(vent.airPos(), vent.mode()));
        }
        current.keySet().retainAll(activeKeys);
        if (current.isEmpty()) {
            SPREADERS.remove(level);
        }
    }

    @Override
    public void clearLevel(@Nullable ServerLevel level) {
        TrainHvacHelper.clearForceLoadedCache();
        if (level == null) {
            SPREADERS.clear();
            LAST_MACHINE_SHARES.clear();
        } else {
            SPREADERS.remove(level);
            LAST_MACHINE_SHARES.remove(level);
        }
    }

    private static void onLevelTickPost(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        Map<VentKey, VentSpreader> map = SPREADERS.get(level);
        if (map == null || map.isEmpty()) {
            return;
        }
        for (VentSpreader spreader : map.values()) {
            spreader.tick(level);
        }
    }

    private static void onBlockStateChanged(BlockStateChangedEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        Map<VentKey, VentSpreader> map = SPREADERS.get(level);
        if (map == null || map.isEmpty()) {
            return;
        }
        BlockState oldState = event.getOldState();
        BlockState newState = event.getNewState();
        if (oldState == null || newState == null) {
            return;
        }
        BlockPos pos = event.getPosition();
        if (oldState.getCollisionShape(level, pos).equals(newState.getCollisionShape(level, pos))) {
            return;
        }
        for (VentSpreader spreader : map.values()) {
            int range = resolveRange(spreader.mode);
            double rangeSq = (double) range * (double) range;
            if (pos.distSqr(spreader.origin) <= rangeSq && spreader.pathLookup.contains(pos)) {
                spreader.queueUpdate(pos);
            }
        }
    }

    private static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) {
            INSTANCE.clearLevel(level);
        }
    }

    private static void onServerStopping(ServerStoppingEvent event) {
        INSTANCE.clearLevel(null);
    }

    private static int resolveRange(TrainTubeClimateMode mode) {
        return switch (TrainHvacRules.VENT_PROFILE) {
            case BOILER_ICEBOX_NATIVE -> mode == TrainTubeClimateMode.COLD
                    ? ConfigSettings.ICEBOX_RANGE.get()
                    : ConfigSettings.BOILER_RANGE.get();
            case HEARTH_GRADE -> ConfigSettings.HEARTH_RANGE.get();
            case MID_TIER -> TrainHvacRules.VENT_PROFILE.defaultRange();
        };
    }

    private static int resolveMaxVolume(TrainTubeClimateMode mode) {
        return switch (TrainHvacRules.VENT_PROFILE) {
            case BOILER_ICEBOX_NATIVE -> mode == TrainTubeClimateMode.COLD
                    ? ConfigSettings.ICEBOX_MAX_VOLUME.get()
                    : ConfigSettings.BOILER_MAX_VOLUME.get();
            case HEARTH_GRADE -> ConfigSettings.HEARTH_MAX_VOLUME.get();
            case MID_TIER -> TrainHvacRules.VENT_PROFILE.defaultVolume();
        };
    }

    private static int resolveMaxLevel(TrainTubeClimateMode mode) {
        return switch (TrainHvacRules.VENT_PROFILE) {
            case BOILER_ICEBOX_NATIVE -> mode == TrainTubeClimateMode.COLD
                    ? ConfigSettings.ICEBOX_MAX_INSULATION.get()
                    : ConfigSettings.BOILER_MAX_INSULATION.get();
            case HEARTH_GRADE -> ConfigSettings.HEARTH_MAX_INSULATION.get();
            case MID_TIER -> TrainHvacRules.VENT_PROFILE.defaultMaxLevel();
        };
    }

    private static int resolveWarmUpTicks(TrainTubeClimateMode mode) {
        return switch (TrainHvacRules.VENT_PROFILE) {
            case BOILER_ICEBOX_NATIVE -> mode == TrainTubeClimateMode.COLD
                    ? ConfigSettings.ICEBOX_WARM_UP_TIME.get()
                    : ConfigSettings.BOILER_WARM_UP_TIME.get();
            case HEARTH_GRADE -> ConfigSettings.HEARTH_WARM_UP_TIME.get();
            case MID_TIER -> TrainHvacRules.VENT_PROFILE.defaultWarmUpTicks();
        };
    }

    /**
     * 单个活跃出风口的封闭空间扩散器（非投毒 BFS + 每 20 tick 施加暖意/严寒效果）。
     */
    private static final class VentSpreader {
        private final BlockPos origin;
        private final TrainTubeClimateMode mode;
        private final List<SpreadPath> paths = new ArrayList<>();
        private final Set<BlockPos> pathLookup = new HashSet<>();
        private final Map<Pair<Integer, Integer>, Pair<Integer, Boolean>> seeSkyMap = new HashMap<>();
        private final List<BlockPos> queuedUpdates = new ArrayList<>();
        private int frozenPaths = 0;
        private int ticksExisted = 0;
        private int warmUpTicks = 0;
        private int rebuildCooldown = 0;

        VentSpreader(BlockPos origin, TrainTubeClimateMode mode) {
            this.origin = origin.immutable();
            this.mode = mode;
        }

        void queueUpdate(BlockPos pos) {
            queuedUpdates.add(pos.immutable());
        }

        void tick(ServerLevel level) {
            ticksExisted++;
            if (rebuildCooldown > 0) {
                rebuildCooldown--;
            }
            int warmUpDuration = resolveWarmUpTicks(mode);
            if (warmUpTicks < warmUpDuration) {
                warmUpTicks++;
            }
            if (rebuildCooldown <= 0 && !queuedUpdates.isEmpty()) {
                resetPaths();
            }
            if (paths.isEmpty()) {
                paths.add(new SpreadPath(origin).setOrigin(origin));
                pathLookup.add(origin);
            }

            boolean spreading = frozenPaths < paths.size();
            int pathCount = paths.size();
            int partSize = spreading
                    ? CSMath.clamp(pathCount / 3, 100, 4000)
                    : CSMath.clamp(pathCount / 20, 10, 100);
            int partCount = Math.max(1, (int) Math.ceil((float) pathCount / (float) partSize));
            int lastIndex = partSize * (ticksExisted % partCount + 1);
            int firstIndex = Math.max(0, lastIndex - partSize);
            if (paths.size() > 1 || ticksExisted % 20 == 0) {
                tickPaths(level, firstIndex, lastIndex, spreading);
            }

            if (ticksExisted % 20 == 0) {
                applyToEntities(level);
            }
        }

        private void tickPaths(ServerLevel level, int firstIndex, int lastIndex, boolean spreading) {
            int maxPaths = resolveMaxVolume(mode);
            int spreadRange = resolveRange(mode);
            int pathCount = paths.size();
            LevelChunk workingChunk = null;

            for (int i = firstIndex; i < Math.min(paths.size(), lastIndex); i++) {
                SpreadPath spreadPath = paths.get(i);
                BlockPos pathPos = spreadPath.pos;
                if (spreadPath.frozen) {
                    if (spreading || (Math.abs(spreadPath.y % 2) == 0)
                            != (Math.abs(spreadPath.x % 2) == Math.abs(spreadPath.z % 2))) {
                        continue;
                    }
                    int last = paths.size() - 1;
                    if (i < last) {
                        paths.set(i, paths.get(last));
                    }
                    paths.remove(last);
                    i--;
                    continue;
                }

                if (pathCount < maxPaths && spreadPath.withinDistance(origin, spreadRange)) {
                    if (workingChunk == null || !workingChunk.getPos().equals(new ChunkPos(pathPos))) {
                        workingChunk = level.getChunkSource().getChunkNow(pathPos.getX() >> 4, pathPos.getZ() >> 4);
                    }
                    if (workingChunk == null) {
                        spreadPath.frozen = true;
                        frozenPaths++;
                        continue;
                    }
                    BlockState state = workingChunk.getBlockState(pathPos);

                    Pair<Integer, Integer> flatPos = Pair.of(spreadPath.x, spreadPath.z);
                    Pair<Integer, Boolean> seeSkyState = seeSkyMap.get(flatPos);
                    boolean canSeeSky;
                    if (seeSkyState == null || (seeSkyState.getFirst() < spreadPath.y) != seeSkyState.getSecond()) {
                        canSeeSky = WorldHelper.canSeeSky(level, pathPos.above(), 64);
                        seeSkyMap.put(flatPos, Pair.of(spreadPath.y, canSeeSky));
                    } else {
                        canSeeSky = seeSkyState.getSecond();
                    }

                    if (!canSeeSky) {
                        for (Direction direction : DIRECTIONS) {
                            if (direction == spreadPath.direction.getOpposite()) {
                                continue;
                            }
                            BlockPos tryPos = pathPos.relative(direction);
                            if (pathLookup.contains(tryPos)) {
                                continue;
                            }
                            // 无投毒规则（对齐 HearthSpreadNoPoisonMixin）：仅能扩散通过的格才写入 pathLookup
                            if (!WorldHelper.isSpreadBlocked(level, state, pathPos, spreadPath.direction, direction)) {
                                pathLookup.add(tryPos);
                                paths.add(new SpreadPath(tryPos, direction).setOrigin(origin));
                                pathCount++;
                            }
                        }
                    } else {
                        pathLookup.remove(pathPos);
                        int last = paths.size() - 1;
                        if (i < last) {
                            paths.set(i, paths.get(last));
                        }
                        paths.remove(last);
                        i--;
                        continue;
                    }
                }
                spreadPath.frozen = true;
                frozenPaths++;
            }
        }

        private void applyToEntities(ServerLevel level) {
            if (pathLookup.isEmpty()) {
                return;
            }
            int range = resolveRange(mode);
            AABB searchArea = new AABB(WorldHelper.sublevelToWorld(level, origin)).inflate(range);
            int amplifier = TrainHvacRules.effectAmplifier(
                    warmUpTicks, resolveWarmUpTicks(mode), resolveMaxLevel(mode));
            boolean inSublevel = WorldHelper.isInSublevel(level, origin);

            for (Entity entity : WorldHelper.getEntities(level, searchArea, EntityTempManager::isTemperatureEnabled)) {
                if (!(entity instanceof LivingEntity living)) {
                    continue;
                }
                BlockPos entitySubPos = WorldHelper.worldToSublevel(level, living.blockPosition());
                if (!areaContainsEntity(level, living, inSublevel) || WorldHelper.canSeeSky(level, entitySubPos, 64)) {
                    continue;
                }
                if (mode == TrainTubeClimateMode.HOT) {
                    living.addEffect(new MobEffectInstance(ModEffects.WARMTH, 60, amplifier, false, false, true));
                } else if (mode == TrainTubeClimateMode.COLD) {
                    living.addEffect(new MobEffectInstance(ModEffects.FRIGIDNESS, 60, amplifier, false, false, true));
                }
            }
        }

        private boolean areaContainsEntity(Level level, Entity entity, boolean inSublevel) {
            AABB bb = entity.getBoundingBox().inflate(-0.1);
            if (bb.getSize() <= 1.0) {
                bb = bb.inflate(0.5);
            }
            for (BlockPos pos : WorldHelper.getPositionsInAABB(bb)) {
                BlockPos check = inSublevel ? WorldHelper.worldToSublevel(level, pos) : pos;
                if (pathLookup.contains(check)) {
                    return true;
                }
            }
            return false;
        }

        private void resetPaths() {
            rebuildCooldown = 100;
            paths.clear();
            pathLookup.clear();
            for (BlockPos pos : queuedUpdates) {
                seeSkyMap.remove(Pair.of(pos.getX(), pos.getZ()));
            }
            queuedUpdates.clear();
            frozenPaths = 0;
        }
    }
}
