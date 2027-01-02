package dimblend.experience.compat.tacz;

import dimblend.experience.compat.sable.SableWorldPosition;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * TaCZ 枪声引怪的非阻塞精确结构构件查询与室内/开阔地判定（批次 0102b · Q2 + Q3）。
 *
 * <p>严格遵守 {@code dimblend-dev §8.28}：全链路仅使用 {@code ServerChunkCache#getChunkNow}
 * 读取已处于 {@code ChunkStatus.FULL} 的区块，<b>绝不调用</b>会触发阻塞区块加载的
 * {@code StructureManager#getAllStructuresAt}、{@code ServerLevel#getChunk(..., false)}
 * 或 {@code Level#hasChunkAt}。</p>
 *
 * <ul>
 *   <li><b>精确构件边界（Q3）</b>：从已加载区块的 {@code chunk.getAllReferences()} 解析并缓存
 *       有效 {@code StructureStart}（经 {@code getChunkNow} 读取起点区块），先粗筛整体包围盒，再逐件校验
 *       {@code piece.getBoundingBox().isInside(pos)}，以 {@link StructureKey}
 *       {@code (Structure, startChunkPos)} 唯一标识同一座结构。</li>
 *   <li><b>室内 vs 开阔地（Q2）</b>：从射击者眼睛上方一格起向上非阻塞扫描至多
 *       {@link TaczGunshotAttractRules#ROOF_SCAN_HEIGHT}（16）格；在世界列上避开有顶棚维度（如下界）的
 *       顶部基岩层；排除树叶与下界菌疣树冠；Sable 载具上的射击者经惰性桥 {@link SableRoofBridge}
 *       同时检查世界列（忽略 {@code SableVoidFit} 的 {@code structure_void}）与载具 plot 局部列
 *       （覆盖常规世界坐标乘员 {@code getTrackingOrVehicleSubLevel}、跳起瞬时与悬挑车棚
 *       {@code getAllIntersecting}、以及 plot 驻留实体，且 plot 虚空列不套用下界基岩顶夹紧）。</li>
 * </ul>
 */
final class TaczGunshotStructureLocator {

    /** 唯一标识一座结构实例：结构类型 + 起点区块打包坐标（同一座下界要塞的不同房间共享同一键）。 */
    record StructureKey(Structure structure, long startChunkPos) {
    }

    private record ResolvedStart(StructureKey key, StructureStart start) {
    }

    /** 单次开枪扫描期间复用的非阻塞结构/屋顶查询上下文（缓存已访问区块与每区块已解析结构起点）。 */
    static final class ScanContext {
        private final ServerLevel level;
        private final TaczGunshotAttractRules.StructureIndoorPolicy policy;
        private final Long2ObjectOpenHashMap<LevelChunk> chunkCache = new Long2ObjectOpenHashMap<>();
        private final Long2ObjectOpenHashMap<List<ResolvedStart>> chunkStartsCache = new Long2ObjectOpenHashMap<>();
        private final boolean shooterIndoors;
        private final Set<StructureKey> shooterStructures;

        ScanContext(ServerLevel level, LivingEntity shooter, Vec3 soundWorld, boolean sable,
                    TaczGunshotAttractRules.StructureIndoorPolicy policy) {
            this.level = level;
            this.policy = policy != null ? policy : TaczGunshotAttractRules.DEFAULT_STRUCTURE_INDOOR_POLICY;
            this.shooterIndoors = isShooterIndoors(shooter, sable);
            this.shooterStructures = structuresAt(BlockPos.containing(soundWorld));
        }

        boolean isShooterIndoors() {
            return shooterIndoors;
        }

        boolean isOpenAir() {
            return !shooterIndoors;
        }

        boolean isShooterInStructure() {
            return !shooterStructures.isEmpty();
        }

        boolean shouldSkipLargeAreaScan() {
            return TaczGunshotAttractRules.shouldSkipLargeAreaScan(
                    policy, isShooterInStructure(), shooterIndoors);
        }

        boolean allowsMobReaction(BlockPos mobWorldPos) {
            Set<StructureKey> mobStructures = structuresAt(mobWorldPos);
            boolean mobInStructure = !mobStructures.isEmpty();
            boolean sharesStructure = mobInStructure && isShooterInStructure()
                    && sharesAny(shooterStructures, mobStructures);
            return TaczGunshotAttractRules.allowsStructureReaction(
                    policy, isShooterInStructure(), shooterIndoors, mobInStructure, sharesStructure);
        }

        private Set<StructureKey> structuresAt(BlockPos worldPos) {
            List<ResolvedStart> resolvedStarts = resolvedStartsForChunk(worldPos.getX() >> 4, worldPos.getZ() >> 4);
            if (resolvedStarts.isEmpty()) {
                return Set.of();
            }
            Set<StructureKey> hits = null;
            for (ResolvedStart entry : resolvedStarts) {
                StructureStart start = entry.start();
                if (!start.getBoundingBox().isInside(worldPos)) {
                    continue;
                }
                if (hasPieceContaining(start, worldPos)) {
                    if (hits == null) {
                        hits = new LinkedHashSet<>(2);
                    }
                    hits.add(entry.key());
                }
            }
            return hits != null ? hits : Set.of();
        }

        private List<ResolvedStart> resolvedStartsForChunk(int chunkX, int chunkZ) {
            long chunkKey = ChunkPos.asLong(chunkX, chunkZ);
            List<ResolvedStart> cached = chunkStartsCache.get(chunkKey);
            if (cached != null) {
                return cached;
            }
            LevelChunk chunk = getLoadedChunk(chunkX, chunkZ);
            if (chunk == null) {
                chunkStartsCache.put(chunkKey, List.of());
                return List.of();
            }
            Map<Structure, LongSet> references = chunk.getAllReferences();
            if (references.isEmpty()) {
                chunkStartsCache.put(chunkKey, List.of());
                return List.of();
            }
            List<ResolvedStart> resolved = null;
            for (Map.Entry<Structure, LongSet> entry : references.entrySet()) {
                Structure structure = entry.getKey();
                LongSet startChunks = entry.getValue();
                if (structure == null || startChunks == null || startChunks.isEmpty()) {
                    continue;
                }
                LongIterator iterator = startChunks.iterator();
                while (iterator.hasNext()) {
                    long packedStart = iterator.nextLong();
                    LevelChunk startChunk = getLoadedChunk(ChunkPos.getX(packedStart), ChunkPos.getZ(packedStart));
                    if (startChunk == null) {
                        continue;
                    }
                    StructureStart start = startChunk.getStartForStructure(structure);
                    if (start == null || !start.isValid()) {
                        continue;
                    }
                    if (resolved == null) {
                        resolved = new ArrayList<>(2);
                    }
                    resolved.add(new ResolvedStart(new StructureKey(structure, packedStart), start));
                }
            }
            List<ResolvedStart> result = resolved != null ? resolved : List.of();
            chunkStartsCache.put(chunkKey, result);
            return result;
        }

        private boolean isShooterIndoors(LivingEntity shooter, boolean sable) {
            Vec3 rawEye = shooter.getEyePosition();
            if (!sable) {
                return hasRoofAbove(BlockPos.containing(rawEye).above(), false, true);
            }
            return SableRoofBridge.isShooterIndoors(this, level, shooter, rawEye);
        }

        boolean hasRoofAbove(BlockPos startAbove, boolean ignoreStructureVoid, boolean applyDimensionCeilingClamp) {
            int startY = Math.max(level.getMinBuildHeight(), startAbove.getY());
            boolean hasCeiling = applyDimensionCeilingClamp && level.dimensionType().hasCeiling();
            int logicalHeight = level.dimensionType().logicalHeight();
            int maxY = TaczGunshotAttractRules.roofScanMaxY(
                    startY, level.getMaxBuildHeight(), hasCeiling, logicalHeight);
            if (startY > maxY) {
                return false;
            }
            LevelChunk chunk = getLoadedChunk(startAbove.getX() >> 4, startAbove.getZ() >> 4);
            if (chunk == null) {
                return false;
            }
            int localX = startAbove.getX() & 15;
            int localZ = startAbove.getZ() & 15;
            int minSection = chunk.getMinSection();
            int startSectionIdx = chunk.getSectionIndex(startY);
            int endSectionIdx = chunk.getSectionIndex(maxY);
            int sectionCount = chunk.getSectionsCount();
            BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos(
                    startAbove.getX(), startY, startAbove.getZ());

            for (int sectionIdx = Math.max(0, startSectionIdx);
                    sectionIdx <= Math.min(sectionCount - 1, endSectionIdx);
                    sectionIdx++) {
                LevelChunkSection section = chunk.getSection(sectionIdx);
                if (section.hasOnlyAir()) {
                    continue;
                }
                int sectionMinY = (sectionIdx + minSection) << 4;
                int yFrom = Math.max(startY, sectionMinY);
                int yTo = Math.min(maxY, sectionMinY + 15);
                for (int y = yFrom; y <= yTo; y++) {
                    BlockState state = section.getBlockState(localX, y & 15, localZ);
                    if (state.isAir()) {
                        continue;
                    }
                    boolean structureVoid = state.is(Blocks.STRUCTURE_VOID);
                    if (structureVoid && ignoreStructureVoid) {
                        continue;
                    }
                    boolean foliage = state.is(BlockTags.LEAVES) || state.is(BlockTags.WART_BLOCKS);
                    if (foliage) {
                        continue;
                    }
                    cursor.setY(y);
                    boolean sturdyDown = state.isFaceSturdy(chunk, cursor, Direction.DOWN);
                    boolean sturdyUp = !sturdyDown && state.isFaceSturdy(chunk, cursor, Direction.UP);
                    if (TaczGunshotAttractRules.isRoofCandidate(
                            false, structureVoid, ignoreStructureVoid, false, sturdyDown, sturdyUp)) {
                        return true;
                    }
                }
            }
            return false;
        }

        @Nullable
        private LevelChunk getLoadedChunk(int chunkX, int chunkZ) {
            long key = ChunkPos.asLong(chunkX, chunkZ);
            if (chunkCache.containsKey(key)) {
                return chunkCache.get(key);
            }
            LevelChunk chunk = level.getChunkSource().getChunkNow(chunkX, chunkZ);
            chunkCache.put(key, chunk);
            return chunk;
        }
    }

    /**
     * 惰性 Sable 车厢屋顶桥：仅在 {@code sable == true} 时触达，缺 Sable 时 JVM 不会加载任何 Sable 类型。
     *
     * <p>Sable 2.0.5 服务端上，站在或乘坐载具的常规玩家 {@code entity.position()} 仍是<b>世界坐标</b>
     * （车厢方块存储在远端 plot 区块中）。因此必须：</p>
     * <ol>
     *   <li>先区分 plot 驻留实体（{@code getContaining != null}）与常规世界坐标实体，得到世界眼位 {@code worldEye}；</li>
     *   <li>始终扫描世界列（忽略 {@code SableVoidFit} 放置的 {@code structure_void}，套用维度顶棚夹紧）；</li>
     *   <li>再经 {@code getTrackingOrVehicleSubLevel(shooter)} 及 {@code getAllIntersecting}（§8.67 车内跳跃瞬时/
     *       悬挑车棚兜底）把 {@code worldEye} 经 {@code logicalPose().transformPositionInverse} 映射进 plot 空间，
     *       扫描车厢屋顶（plot 虚空区块不套用下界基岩顶夹紧）。</li>
     * </ol>
     */
    private static final class SableRoofBridge {
        private static boolean isShooterIndoors(ScanContext ctx, ServerLevel level, LivingEntity shooter, Vec3 rawEye) {
            BlockPos rawEyeBlock = BlockPos.containing(rawEye);
            dev.ryanhcode.sable.companion.SubLevelAccess containing =
                    dev.ryanhcode.sable.companion.SableCompanion.INSTANCE.getContaining(level, rawEyeBlock);
            Vec3 worldEye = containing != null ? SableWorldPosition.project(level, rawEye) : rawEye;

            // 1. World-space roof column (tunnels, bridges, buildings; skips SableVoidFit structure_void).
            if (ctx.hasRoofAbove(BlockPos.containing(worldEye).above(), true, true)) {
                return true;
            }

            // 2a. Plot-resident entity: rawEye is already in plot coordinates.
            if (containing != null) {
                return ctx.hasRoofAbove(rawEyeBlock.above(), false, false);
            }

            // 2b. Normal world-coordinate rider/passenger on a Sable carriage.
            dev.ryanhcode.sable.companion.SubLevelAccess attached =
                    dev.ryanhcode.sable.companion.SableCompanion.INSTANCE.getTrackingOrVehicleSubLevel(shooter);
            if (attached != null && hasCarriageRoofAbove(ctx, attached.logicalPose(), worldEye)) {
                return true;
            }

            // 2c. §8.67 fallback: player jumping mid-air inside a carriage (tracking transiently null)
            //     or standing directly beneath an overhanging Sable carriage roof.
            AABB overheadWorldBox = new AABB(
                    worldEye.x - 0.5D, worldEye.y, worldEye.z - 0.5D,
                    worldEye.x + 0.5D, worldEye.y + TaczGunshotAttractRules.ROOF_SCAN_HEIGHT, worldEye.z + 0.5D);
            Iterable<dev.ryanhcode.sable.sublevel.SubLevel> intersecting =
                    dev.ryanhcode.sable.Sable.HELPER.getAllIntersecting(
                            level, new dev.ryanhcode.sable.companion.math.BoundingBox3d(overheadWorldBox));
            UUID attachedId = attached != null ? attached.getUniqueId() : null;
            for (dev.ryanhcode.sable.sublevel.SubLevel sub : intersecting) {
                if (sub == null || sub.isRemoved()) {
                    continue;
                }
                if (attachedId != null && attachedId.equals(sub.getUniqueId())) {
                    continue;
                }
                if (hasCarriageRoofAbove(ctx, sub.logicalPose(), worldEye)) {
                    return true;
                }
            }
            return false;
        }

        private static boolean hasCarriageRoofAbove(ScanContext ctx,
                @Nullable dev.ryanhcode.sable.companion.math.Pose3dc pose, Vec3 worldEye) {
            if (pose == null) {
                return false;
            }
            org.joml.Vector3d plotEye = new org.joml.Vector3d(worldEye.x, worldEye.y, worldEye.z);
            pose.transformPositionInverse(plotEye, plotEye);
            if (!Double.isFinite(plotEye.x) || !Double.isFinite(plotEye.y) || !Double.isFinite(plotEye.z)) {
                return false;
            }
            BlockPos plotEyeBlock = BlockPos.containing(plotEye.x, plotEye.y, plotEye.z);
            return ctx.hasRoofAbove(plotEyeBlock.above(), false, false);
        }
    }

    private static boolean hasPieceContaining(StructureStart start, BlockPos worldPos) {
        for (StructurePiece piece : start.getPieces()) {
            if (piece.getBoundingBox().isInside(worldPos)) {
                return true;
            }
        }
        return false;
    }

    private static boolean sharesAny(Set<StructureKey> a, Set<StructureKey> b) {
        Set<StructureKey> smaller = a.size() <= b.size() ? a : b;
        Set<StructureKey> larger = smaller == a ? b : a;
        for (StructureKey key : smaller) {
            if (larger.contains(key)) {
                return true;
            }
        }
        return false;
    }

    private TaczGunshotStructureLocator() {
    }
}
