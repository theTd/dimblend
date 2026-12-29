package dimblend.experience.compat.create;

import dimblend.experience.advancement.GuideAdvancements;
import dimblend.experience.compat.create.WhistleSculkRules.RecipientMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.SculkSensorBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.SculkSensorBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;

/**
 * B3：特殊模式（邻接引擎 = 列车汽笛）的蒸汽笛起播时，宣告式激活球心 128 格内
 * 所有收起的幽匿感测体/校准幽匿感测体（功率 15、频率 15、{@code sourceEntity} 给同车乘客），并在一次
 * 激活数量 &gt; 8 时给同车乘客授予指南「保持安静II」。
 *
 * <p>球心：蒸汽笛在 Sable 子世界（列车）上时取所在子世界质心（缺质心退姿态原点）；放在普通地面
 * （非 Sable 子世界，或 Sable 未加载）时退回蒸汽笛方块中心 {@link Vec3#atCenterOf(BlockPos)}
 * （{@link WhistleSculkRules#SABLE_ONLY} = {@code false}，批次 1225 B3）。两种情形都同时扫主世界
 * 与附近的 Sable 子世界，见下。</p>
 * <p>坐标系（与 {@code SableLavaMelt} / {@code SableWaterClear} 同口径）：</p>
 * <ul>
 *   <li>主世界 A：按世界侧球心枚举 {@code getChunkNow} 区块内的 BE 列表，跳过 Sable plot-grid 区块，
 *       世界距离判定。</li>
 *   <li>子世界 B：遍历 {@code SubLevelContainer.getAllSubLevels()} 里与球体相交的 {@code ServerSubLevel}，
 *       扫 {@code plot.getLoadedChunks()} 的 {@code chunk.getBlockEntities()}，把感测体中心经
 *       {@code logicalPose().transformPosition} 变到世界侧再按世界距离判定；<b>激活时对 {@code level}
 *       直接用 plot 坐标调用</b>（Sable 的 Level mixin 会把 plot 坐标上的方块读写路由回该 plot，
 *       这与 {@code SableWaterClear} / {@code SableLavaMelt} 的改方块方式一致）。</li>
 * </ul>
 *
 * <p>先快照所有命中的感测体，再逐个重新读取 {@code level.getBlockState(sensorPos)} 并 {@code activate()}，
 * 避免激活本身（方块更新、邻居变化）改到正在遍历的集合。所有 Sable 类型引用都关在
 * {@link SableAccess} 惰性内部类里：Sable 缺席时外层类不解析任何 Sable 类。</p>
 */
public final class WhistleSculkActivation {

    private static final String KEEP_QUIET_II_CARD = "guide/threats/keep_quiet_ii";

    /** 球心（世界坐标）。 */
    private record Center(double x, double y, double z) {
    }

    /** 先快照的命中感测体：plot 坐标（主世界=世界坐标）+ 世界侧中心（用于距离判定/日志）+ 是否主世界。 */
    private record SensorHit(BlockPos pos, Vec3 worldCenter, boolean mainWorld) {
    }

    /**
     * 特殊模式汽笛在红石上升沿起播后调用（服务端、已过去抖且邻接引擎）。永不抛异常到汽笛主流程。
     *
     * @return 本次实际激活的感测体数量（0 = 未激活/未满足条件）
     */
    public static int onSpecialWhistleHorn(ServerLevel level, @Nullable BlockPos whistlePos) {
        if (level == null || whistlePos == null) {
            return 0;
        }
        try {
            return activate(level, whistlePos);
        } catch (RuntimeException | LinkageError failure) {
            return 0;
        }
    }

    private static int activate(ServerLevel level, BlockPos whistlePos) {
        boolean sableLoaded = SableAccess.loaded();
        if (WhistleSculkRules.SABLE_ONLY && !sableLoaded) {
            return 0;
        }
        Object whistleSub = sableLoaded ? SableAccess.subLevelAt(level, whistlePos) : null;
        Center center = resolveCenter(level, whistlePos, whistleSub);
        if (center == null) {
            return 0;
        }
        List<SensorHit> hits = new ArrayList<>();
        collectMainWorldSensors(level, center, hits);
        if (sableLoaded) {
            SableAccess.collectAllSubLevelSensors(level, center, hits);
        }
        if (hits.isEmpty()) {
            return 0;
        }
        Entity source = attributeSource(level, whistleSub, center);
        ServerPlayer sourcePlayer = source instanceof ServerPlayer sp ? sp : null;
        int activated = 0;
        for (SensorHit hit : hits) {
            BlockPos sensorPos = hit.pos();
            // 主世界感测体激活前复核 3×3 邻域仍全部已加载（前一次激活可能改变区块状态）：
            // SculkSensorBlock#activate 的 setBlock/gameEvent 会触及相邻区块，缺一即跳过，绝不触发同步加载。
            // 子世界（plot 坐标）感测体走 plot 已加载区块，不受主世界区块邻域约束。
            if (hit.mainWorld()
                    && !isMainWorldNeighborhoodLoaded(level, sensorPos.getX() >> 4, sensorPos.getZ() >> 4)) {
                continue;
            }
            // 快照后逐个重读：上一次 activate/normalUpdate 可能已把状态或方块改掉（如感测体被拆/进入冷却）
            BlockState current = level.getBlockState(sensorPos);
            if (!(current.getBlock() instanceof SculkSensorBlock sensor)) {
                continue;
            }
            if (WhistleSculkRules.INACTIVE_ONLY && !SculkSensorBlock.canActivate(current)) {
                continue;
            }
            if (level.getBlockEntity(sensorPos) instanceof SculkSensorBlockEntity sensorBe) {
                sensorBe.setLastVibrationFrequency(WhistleSculkRules.ACTIVATE_FREQUENCY);
            }
            if (whistleSub != null) {
                TrainSculkAttribution.recordTrainTrigger(level, hit.worldCenter(), sourcePlayer);
            }
            sensor.activate(source, level, sensorPos, current,
                    WhistleSculkRules.ACTIVATE_POWER, WhistleSculkRules.ACTIVATE_FREQUENCY);
            activated++;
        }
        if (WhistleSculkRules.grantsKeepQuietIi(activated)) {
            for (ServerPlayer recipient : recipients(level, whistleSub, center,
                    WhistleSculkRules.KEEP_QUIET_II_RECIPIENTS)) {
                GuideAdvancements.grant(recipient, GuideAdvancements.id(KEEP_QUIET_II_CARD));
            }
        }
        return activated;
    }

    /**
     * 球心：Sable 子世界上取质心经 {@code logicalPose().transformPosition} 变换到世界坐标；质心为
     * null/非有限时退回姿态原点；都拿不到返回 null（fail-closed，宁可不激活也不在错坐标系乱算）。
     * 不在子世界（或 Sable 未加载）时只有 {@code SABLE_ONLY == false}（现行默认）才退回笛子方块中心。
     */
    @Nullable
    private static Center resolveCenter(ServerLevel level, BlockPos whistlePos, @Nullable Object whistleSub) {
        if (whistleSub != null) {
            Center com = SableAccess.centerOfMass(whistleSub);
            if (com != null) {
                return com;
            }
            return SableAccess.poseOrigin(whistleSub);
        }
        if (WhistleSculkRules.SABLE_ONLY) {
            return null;
        }
        return new Center(whistlePos.getX() + 0.5D, whistlePos.getY() + 0.5D, whistlePos.getZ() + 0.5D);
    }

    /** 主世界 A：球心所在区块范围（±128 格的区块并集，跳过 Sable plot grid 与未加载区块）。 */
    private static void collectMainWorldSensors(ServerLevel level, Center center, List<SensorHit> hits) {
        int minX = WhistleSculkRules.minChunk(center.x());
        int maxX = WhistleSculkRules.maxChunk(center.x());
        int minZ = WhistleSculkRules.minChunk(center.z());
        int maxZ = WhistleSculkRules.maxChunk(center.z());
        boolean sableLoaded = SableAccess.loaded();
        for (int chunkX = minX; chunkX <= maxX; chunkX++) {
            for (int chunkZ = minZ; chunkZ <= maxZ; chunkZ++) {
                if (sableLoaded && SableAccess.isInPlotGrid(level, chunkX, chunkZ)) {
                    continue;
                }
                // 3×3 邻域必须全部已加载：激活感测体会同步波及相邻区块（setBlock 邻更 / 共振 1 格 /
                // gameEvent 半径 16），只判中心区块会同步强制加载未加载的邻块。
                if (!isMainWorldNeighborhoodLoaded(level, chunkX, chunkZ)) {
                    continue;
                }
                LevelChunk chunk = level.getChunkSource().getChunkNow(chunkX, chunkZ);
                if (chunk == null) {
                    continue;
                }
                for (Map.Entry<BlockPos, BlockEntity> entry : chunk.getBlockEntities().entrySet()) {
                    if (!(entry.getValue() instanceof SculkSensorBlockEntity)) {
                        continue;
                    }
                    BlockPos pos = entry.getKey();
                    BlockState state = chunk.getBlockState(pos);
                    if (!(state.getBlock() instanceof SculkSensorBlock)) {
                        continue;
                    }
                    Vec3 worldCenter = Vec3.atCenterOf(pos);
                    if (!within(center, worldCenter)) {
                        continue;
                    }
                    hits.add(new SensorHit(pos.immutable(), worldCenter, true));
                }
            }
        }
    }

    /** 主世界区块 3×3 邻域是否全部已加载（只用 {@code getChunkNow}，绝不触发同步加载）。 */
    private static boolean isMainWorldNeighborhoodLoaded(ServerLevel level, int chunkX, int chunkZ) {
        return WhistleSculkRules.neighborhoodLoaded(chunkX, chunkZ,
                (cx, cz) -> level.getChunkSource().getChunkNow(cx, cz) != null);
    }

    private static boolean within(Center center, Vec3 worldPoint) {
        return WhistleSculkRules.withinRadius(worldPoint.distanceToSqr(center.x(), center.y(), center.z()));
    }

    /** 归属实体给整列编组乘客（优先同编组生存/冒险，车上无人回退 128 格内最近玩家）。 */
    @Nullable
    private static Entity attributeSource(ServerLevel level, @Nullable Object whistleSub, Center center) {
        return TrainSculkAttribution.resolveSourcePlayer(
                level, whistleSub, new Vec3(center.x(), center.y(), center.z()), WhistleSculkRules.RADIUS);
    }

    /**
     * 按 {@link RecipientMode} 选出存活、非旁观的目标玩家。
     * {@code ABOARD_PLAYERS} 用 {@code SableCompanion.INSTANCE.getTrackingOrVehicleSubLevel(player)}
     * 的 UUID 与汽笛所在子世界 UUID 比对（Sable 缺席/不在子世界时为空列表）。
     */
    private static List<ServerPlayer> recipients(ServerLevel level, @Nullable Object whistleSub, Center center,
                                                 RecipientMode mode) {
        List<ServerPlayer> all = new ArrayList<>();
        if (mode == RecipientMode.ABOARD_PLAYERS) {
            Object whistleId = whistleSub == null ? null : SableAccess.subLevelId(whistleSub);
            if (whistleId == null) {
                return all;
            }
            for (ServerPlayer player : level.players()) {
                if (!player.isAlive() || player.isSpectator()) {
                    continue;
                }
                if (WhistleSculkRules.isAboard(SableAccess.attachedSubLevelId(player), whistleId)) {
                    all.add(player);
                }
            }
            return all;
        }
        double[] distancesSq = new double[level.players().size()];
        int count = 0;
        for (ServerPlayer player : level.players()) {
            if (!player.isAlive() || player.isSpectator()) {
                continue;
            }
            all.add(player);
            distancesSq[count++] = player.position().distanceToSqr(center.x(), center.y(), center.z());
        }
        double[] trimmed = new double[count];
        System.arraycopy(distancesSq, 0, trimmed, 0, count);
        int[] picked = WhistleSculkRules.selectRecipients(mode, trimmed);
        List<ServerPlayer> out = new ArrayList<>(picked.length);
        for (int index : picked) {
            out.add(all.get(index));
        }
        return out;
    }

    /**
     * 惰性内部类：所有 Sable 类型只在这里出现。外层类只传 {@code Object}，Sable 缺席时不会解析这里。
     */
    private static final class SableAccess {
        private static boolean loaded() {
            return ModList.get().isLoaded("sable");
        }

        private static boolean isInPlotGrid(ServerLevel level, int chunkX, int chunkZ) {
            try {
                return dev.ryanhcode.sable.companion.SableCompanion.INSTANCE.isInPlotGrid(level, chunkX, chunkZ);
            } catch (RuntimeException | LinkageError failure) {
                return false;
            }
        }

        @Nullable
        private static Object subLevelAt(ServerLevel level, BlockPos whistlePos) {
            try {
                Object containing = dev.ryanhcode.sable.Sable.HELPER.getContaining(level, whistlePos);
                return containing instanceof dev.ryanhcode.sable.sublevel.ServerSubLevel ? containing : null;
            } catch (RuntimeException | LinkageError failure) {
                return null;
            }
        }

        @Nullable
        private static UUID subLevelId(Object subObj) {
            try {
                return subObj instanceof dev.ryanhcode.sable.sublevel.ServerSubLevel sub ? sub.getUniqueId() : null;
            } catch (RuntimeException | LinkageError failure) {
                return null;
            }
        }

        @Nullable
        private static UUID attachedSubLevelId(ServerPlayer player) {
            try {
                dev.ryanhcode.sable.companion.SubLevelAccess attached =
                        dev.ryanhcode.sable.companion.SableCompanion.INSTANCE.getTrackingOrVehicleSubLevel(player);
                return attached == null ? null : attached.getUniqueId();
            } catch (RuntimeException | LinkageError failure) {
                return null;
            }
        }

        /** 子世界质心（plot 坐标）经 {@code logicalPose().transformPosition} 变换到世界坐标。 */
        @Nullable
        private static Center centerOfMass(Object subObj) {
            try {
                if (!(subObj instanceof dev.ryanhcode.sable.sublevel.ServerSubLevel sub)) {
                    return null;
                }
                org.joml.Vector3dc local = sub.getMassTracker().getCenterOfMass();
                if (local == null || !WhistleSculkRules.isFinite3(local.x(), local.y(), local.z())) {
                    return null;
                }
                dev.ryanhcode.sable.companion.math.Pose3dc pose = sub.logicalPose();
                if (pose == null) {
                    return null;
                }
                org.joml.Vector3d world = pose.transformPosition(new org.joml.Vector3d(local));
                if (world == null || !WhistleSculkRules.isFinite3(world.x, world.y, world.z)) {
                    return null;
                }
                return new Center(world.x, world.y, world.z);
            } catch (RuntimeException | LinkageError failure) {
                return null;
            }
        }

        /** 质心缺失时的退路：{@code logicalPose().position()}（子世界世界侧姿态原点）。 */
        @Nullable
        private static Center poseOrigin(Object subObj) {
            try {
                if (!(subObj instanceof dev.ryanhcode.sable.sublevel.ServerSubLevel sub)) {
                    return null;
                }
                dev.ryanhcode.sable.companion.math.Pose3dc pose = sub.logicalPose();
                if (pose == null || pose.position() == null) {
                    return null;
                }
                org.joml.Vector3dc pos = pose.position();
                if (!WhistleSculkRules.isFinite3(pos.x(), pos.y(), pos.z())) {
                    return null;
                }
                return new Center(pos.x(), pos.y(), pos.z());
            } catch (RuntimeException | LinkageError failure) {
                return null;
            }
        }

        /**
         * 子世界 B：遍历当前维度所有已加载且与半径球体 AABB 相交的 {@code ServerSubLevel}（含汽笛自身
         * 所在车厢、同列其它联挂车厢与奖励车厢），扫其已加载 plot 区块里的感测体 BE，
         * 感测体中心经 {@code logicalPose().transformPosition} 换到世界坐标后按世界距离判定。
         */
        private static void collectAllSubLevelSensors(ServerLevel level, Center center, List<SensorHit> hits) {
            try {
                dev.ryanhcode.sable.api.sublevel.SubLevelContainer container =
                        dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(level);
                if (container == null) {
                    return;
                }
                for (dev.ryanhcode.sable.sublevel.SubLevel candidate : container.getAllSubLevels()) {
                    collectSubLevelSensors(candidate, level, center, hits);
                }
            } catch (RuntimeException | LinkageError failure) {
                // Sable 内部状态异常：放弃子世界侧扫描，主世界侧结果保持有效
            }
        }

        private static void collectSubLevelSensors(Object subObj, ServerLevel level, Center center, List<SensorHit> hits) {
            try {
                if (!(subObj instanceof dev.ryanhcode.sable.sublevel.ServerSubLevel sub)
                        || sub.isRemoved() || sub.getLevel() != level) {
                    return;
                }
                dev.ryanhcode.sable.companion.math.BoundingBox3dc bb = sub.boundingBox();
                if (bb == null || !WhistleSculkRules.boundsNearSphere(
                        bb.minX(), bb.minY(), bb.minZ(), bb.maxX(), bb.maxY(), bb.maxZ(),
                        center.x(), center.y(), center.z())) {
                    return;
                }
                dev.ryanhcode.sable.companion.math.Pose3dc pose = sub.logicalPose();
                dev.ryanhcode.sable.sublevel.plot.LevelPlot plot = sub.getPlot();
                if (pose == null || plot == null) {
                    return;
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
                        if (!(state.getBlock() instanceof SculkSensorBlock)) {
                            continue;
                        }
                        Vec3 worldCenter = pose.transformPosition(Vec3.atCenterOf(plotPos));
                        if (worldCenter == null || !within(center, worldCenter)) {
                            continue;
                        }
                        hits.add(new SensorHit(plotPos.immutable(), worldCenter, false));
                    }
                }
            } catch (RuntimeException | LinkageError failure) {
                // Sable 内部状态异常：放弃子世界侧扫描，主世界侧结果保持有效
            }
        }
    }

    private WhistleSculkActivation() {
    }
}