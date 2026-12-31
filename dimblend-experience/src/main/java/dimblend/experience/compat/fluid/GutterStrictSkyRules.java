package dimblend.experience.compat.fluid;

import dimblend.experience.compat.sable.SableWorldPosition;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.jetbrains.annotations.Nullable;

/**
 * 集水器 / 智能集水器收集雨雪的「上方完全无任何遮挡」判定（Batch 1231）。
 *
 * <p>原版 {@link Level#canSeeSky(BlockPos)} 会透穿玻璃、树叶、半砖、栅栏、活板门、地毯、铁轨、线等不阻挡天空光的方块。
 * 本工具严格要求正上方直达建筑上限每一格都必须为空气（仅在 Sable 载具投影到世界空间时跳过 {@code SableVoidFit}
 * 放置的不可见 {@code minecraft:structure_void}，避免车厢自阻挡），且全程只走非阻塞 {@code getChunkNow}（§8.28）。</p>
 */
public final class GutterStrictSkyRules {

    /** 决策页 Q3（Batch 1231）：Sable 列车上的集水器是否同时检查投影后的世界空间正上方遮挡（隧道/桥洞/树冠）。 */
    public static volatile boolean CHECK_SABLE_WORLD_ROOF = true;

    /** 决策页 Q3（Batch 1231）：是否保留暮色森林雨云/雪云联动（要求集水器与云块之间完全无任何遮挡）。 */
    public static volatile boolean ALLOW_UNOBSTRUCTED_TWILIGHT_CLOUDS = true;

    private static final int TWILIGHT_CLOUD_SCAN_HEIGHT = 32;
    private static final ResourceLocation TF_RAINY_CLOUD =
            ResourceLocation.fromNamespaceAndPath("twilightforest", "rainy_cloud");
    private static final ResourceLocation TF_SNOWY_CLOUD =
            ResourceLocation.fromNamespaceAndPath("twilightforest", "snowy_cloud");
    private static final ResourceLocation TF_FLUFFY_CLOUD =
            ResourceLocation.fromNamespaceAndPath("twilightforest", "fluffy_cloud");

    private GutterStrictSkyRules() {
    }

    /** 纯方块状态放行判据（供单测与列扫描共用）。 */
    public static boolean isUnobstructedBlockState(BlockState state, boolean ignoreStructureVoid) {
        if (state == null || state.isAir()) {
            return true;
        }
        return ignoreStructureVoid && state.is(Blocks.STRUCTURE_VOID);
    }

    /** 纯路径判据：判断从集水器上方至天空（或暮色云）的格序列是否完全无遮挡。 */
    public static boolean isPathClearToSky(boolean[] nonAirFlags) {
        if (nonAirFlags == null) {
            return false;
        }
        for (boolean obstructed : nonAirFlags) {
            if (obstructed) {
                return false;
            }
        }
        return true;
    }

    /**
     * 检查集水器 {@code gutterPos} 正上方是否完全无任何遮挡。
     * <ol>
     *   <li>先检查集水器所在列（地面或 Sable plot）从 {@code gutterPos.getY() + 1} 到建筑上限每一格全为空气；</li>
     *   <li>若该集水器位于 Sable 子层级且 {@link #CHECK_SABLE_WORLD_ROOF} 开启，
     *       再检查投影后的世界列（跳过 {@code SableVoidFit} 放置的 {@code structure_void}）全无实体/装饰方块遮挡。</li>
     * </ol>
     */
    public static boolean hasUnobstructedSky(@Nullable Level level, @Nullable BlockPos gutterPos) {
        if (level == null || gutterPos == null) {
            return false;
        }
        BlockPos localStart = gutterPos.above();
        if (!isColumnClearFrom(level, localStart, false)) {
            return false;
        }
        if (!CHECK_SABLE_WORLD_ROOF) {
            return true;
        }
        BlockPos projectedStart = SableWorldPosition.projectBlock(level, localStart);
        if (projectedStart.equals(localStart)) {
            return true;
        }
        return isColumnClearFrom(level, projectedStart, true);
    }

    /**
     * 暮色森林雨云/雪云路径的严格无遮挡校验：
     * <ol>
     *   <li>若 {@link #ALLOW_UNOBSTRUCTED_TWILIGHT_CLOUDS} 为 {@code false} 则直接拒绝；</li>
     *   <li>从 {@code startAbove} 向上最多扫 32 格，在命中暮色云方块之前不得遇到任何非空气方块；</li>
     *   <li>B2：若位于 Sable 子层级且 {@link #CHECK_SABLE_WORLD_ROOF} 开启，同步检查投影到世界空间
     *       {@code [projectedY .. projectedY + cloudDy]} 区间内不得有世界侧实心/玻璃/树叶等遮挡
     *       （跳过 {@code SableVoidFit} 的 {@code structure_void}）。</li>
     * </ol>
     */
    public static boolean isTwilightCloudPathUnobstructed(@Nullable Level level, @Nullable BlockPos startAbove) {
        if (!ALLOW_UNOBSTRUCTED_TWILIGHT_CLOUDS || level == null || startAbove == null) {
            return false;
        }
        int cloudDy = findUnobstructedCloudOffset(level, startAbove);
        if (cloudDy < 0) {
            return false;
        }
        if (!CHECK_SABLE_WORLD_ROOF) {
            return true;
        }
        BlockPos projectedStart = SableWorldPosition.projectBlock(level, startAbove);
        if (projectedStart.equals(startAbove)) {
            return true;
        }
        int worldMaxY = Math.min(level.getMaxBuildHeight() - 1, projectedStart.getY() + cloudDy);
        return isColumnClearInRange(level, projectedStart, worldMaxY, true);
    }

    /** 返回在本地列中命中暮色降水云的相对高度偏移 {@code dy >= 0}；遇到遮挡或 32 格内无云返回 {@code -1}。 */
    private static int findUnobstructedCloudOffset(Level level, BlockPos startAbove) {
        LevelChunk chunk = level.getChunkSource().getChunkNow(startAbove.getX() >> 4, startAbove.getZ() >> 4);
        if (chunk == null) {
            return -1;
        }
        int startY = startAbove.getY();
        int maxY = Math.min(level.getMaxBuildHeight() - 1, startY + TWILIGHT_CLOUD_SCAN_HEIGHT - 1);
        int localX = startAbove.getX() & 15;
        int localZ = startAbove.getZ() & 15;
        for (int y = startY; y <= maxY; y++) {
            int sectionIdx = chunk.getSectionIndex(y);
            if (sectionIdx < 0 || sectionIdx >= chunk.getSectionsCount()) {
                continue;
            }
            LevelChunkSection section = chunk.getSection(sectionIdx);
            if (section.hasOnlyAir()) {
                int nextSectionBottom = ((sectionIdx + chunk.getMinSection()) + 1) << 4;
                y = Math.min(maxY, nextSectionBottom - 1);
                continue;
            }
            BlockState state = section.getBlockState(localX, y & 15, localZ);
            if (state.isAir()) {
                continue;
            }
            return isTwilightPrecipitationCloud(state) ? (y - startY) : -1;
        }
        return -1;
    }

    private static boolean isColumnClearFrom(Level level, BlockPos startPos, boolean ignoreStructureVoid) {
        return isColumnClearInRange(level, startPos, level.getMaxBuildHeight() - 1, ignoreStructureVoid);
    }

    private static boolean isColumnClearInRange(
            Level level, BlockPos startPos, int inclusiveMaxY, boolean ignoreStructureVoid) {
        LevelChunk chunk = level.getChunkSource().getChunkNow(startPos.getX() >> 4, startPos.getZ() >> 4);
        if (chunk == null) {
            return false;
        }
        int minY = level.getMinBuildHeight();
        int maxY = Math.min(level.getMaxBuildHeight() - 1, inclusiveMaxY);
        int startY = Math.max(minY, startPos.getY());
        if (startY > maxY) {
            return true;
        }
        int localX = startPos.getX() & 15;
        int localZ = startPos.getZ() & 15;
        int minSection = chunk.getMinSection();
        int startSectionIdx = chunk.getSectionIndex(startY);
        int endSectionIdx = chunk.getSectionIndex(maxY);
        int sectionCount = chunk.getSectionsCount();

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
                if (!isUnobstructedBlockState(state, ignoreStructureVoid)) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean isTwilightPrecipitationCloud(BlockState state) {
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        return TF_RAINY_CLOUD.equals(id) || TF_SNOWY_CLOUD.equals(id) || TF_FLUFFY_CLOUD.equals(id);
    }
}
