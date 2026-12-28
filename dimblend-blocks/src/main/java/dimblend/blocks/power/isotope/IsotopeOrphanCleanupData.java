package dimblend.blocks.power.isotope;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * 同位素发电机跨区块拆除待清理队列（R2-3）：
 * 当 3×3×3 多方块跨区块交界拆除、且部分角点区块尚未加载时，登记其核心坐标；
 * 待对应区块通过 {@code ChunkEvent.Load} 恢复加载后自动清掉残余结构块（零掉落），
 * 全部 27 格清空后移除记录。
 */
public final class IsotopeOrphanCleanupData extends SavedData {
    private static final String DATA_NAME = "dimblend_isotope_orphan_cleanup";
    private static final String TAG_CORES = "OrphanCores";

    private final Set<BlockPos> pendingCores = new LinkedHashSet<>();

    public IsotopeOrphanCleanupData() {
    }

    public static IsotopeOrphanCleanupData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(
                new SavedData.Factory<>(IsotopeOrphanCleanupData::new, IsotopeOrphanCleanupData::load, null),
                DATA_NAME);
    }

    public static IsotopeOrphanCleanupData load(CompoundTag tag, HolderLookup.Provider registries) {
        IsotopeOrphanCleanupData data = new IsotopeOrphanCleanupData();
        long[] longs = tag.getLongArray(TAG_CORES);
        for (long packed : longs) {
            data.pendingCores.add(BlockPos.of(packed));
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        long[] longs = new long[pendingCores.size()];
        int i = 0;
        for (BlockPos pos : pendingCores) {
            longs[i++] = pos.asLong();
        }
        tag.putLongArray(TAG_CORES, longs);
        return tag;
    }

    public boolean isEmpty() {
        return pendingCores.isEmpty();
    }

    public void add(BlockPos corePos) {
        if (pendingCores.add(corePos.immutable())) {
            setDirty();
        }
    }

    public void remove(BlockPos corePos) {
        if (pendingCores.remove(corePos)) {
            setDirty();
        }
    }

    /** 找出 3×3×3 占地触及目标区块 (chunkX, chunkZ) 的全部待清理核心坐标快照。 */
    public List<BlockPos> coresTouchingChunk(int chunkX, int chunkZ) {
        if (pendingCores.isEmpty()) {
            return List.of();
        }
        List<BlockPos> hits = new ArrayList<>();
        for (BlockPos corePos : pendingCores) {
            if (footprintTouchesChunk(corePos, chunkX, chunkZ)) {
                hits.add(corePos);
            }
        }
        return hits;
    }

    /** 纯几何判定：以 {@code corePos} 为中心的 3×3×3（±1 格）占地是否与区块 (chunkX, chunkZ) 相交。 */
    public static boolean footprintTouchesChunk(BlockPos corePos, int chunkX, int chunkZ) {
        int minCx = (corePos.getX() - 1) >> 4;
        int maxCx = (corePos.getX() + 1) >> 4;
        int minCz = (corePos.getZ() - 1) >> 4;
        int maxCz = (corePos.getZ() + 1) >> 4;
        return chunkX >= minCx && chunkX <= maxCx && chunkZ >= minCz && chunkZ <= maxCz;
    }
}
