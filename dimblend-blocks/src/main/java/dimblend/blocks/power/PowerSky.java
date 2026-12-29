package dimblend.blocks.power;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

/**
 * 光伏发电板的天光遮挡判定（世界列 + Sable 子层级 plot 列）。
 *
 * <p>两种口径（与 {@code SolarPanelRules.ScheduleMode} 对应）：</p>
 * <ul>
 *   <li>{@code strict == true}（{@code STRICT_ANY_BLOCK_BLOCKS}）：上方出现任意非空气方块即遮挡；</li>
 *   <li>{@code strict == false}（默认 {@code CLOCK_24H_GLASS_OK}）：只有 {@code getLightBlock > 0}
 *       的方块才遮挡——玻璃等透光方块的 {@code getLightBlock} 为 0，天光可以透过去。</li>
 * </ul>
 *
 * <p>列区块未加载（例如投影落点在世界区块之外）按「无遮挡」处理，不触发同步加载。</p>
 */
public final class PowerSky {
    private PowerSky() {
    }

    /** 已投影的世界列 {@code worldPos} 上方是否被世界地形/建筑遮挡。 */
    public static boolean obstructedWorld(ServerLevel level, BlockPos worldPos, boolean strict) {
        if (worldPos.getY() >= level.getMaxBuildHeight()) {
            return false;
        }
        LevelChunk chunk = level.getChunkSource().getChunkNow(worldPos.getX() >> 4, worldPos.getZ() >> 4);
        if (chunk == null) {
            return false;
        }
        return obstructedColumn(level, chunk, worldPos, strict);
    }

    /** 方块若位于 Sable 子层级内，其上方（车厢顶棚）是否遮挡；无 Sable 时恒为 false。 */
    public static boolean obstructedSubLevel(ServerLevel level, BlockPos plotPos, boolean strict) {
        if (!PowerCompat.sableLoaded()) {
            return false;
        }
        return SableBridge.obstructedSubLevelColumn(level, plotPos, strict);
    }

    /** 在给定区块列中扫描 {@code pos} 之上的方块；{@code pos} 自身也算起点之上（从 y+1 起）。 */
    static boolean obstructedColumn(Level level, LevelChunk chunk, BlockPos pos, boolean strict) {
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        int maxY = level.getMaxBuildHeight();
        for (int y = pos.getY() + 1; y < maxY; y++) {
            cursor.set(pos.getX(), y, pos.getZ());
            BlockState state = chunk.getBlockState(cursor);
            if (isSkyTransparent(level, cursor, state)) {
                continue;
            }
            if (strict) {
                return true;
            }
            if (state.getLightBlock(level, cursor) > 0) {
                return true;
            }
        }
        return false;
    }

    /**
     * 空气及不可见的引擎/拟合/光源占位方块（{@code structure_void}、{@code light}）永不算遮挡：
     * {@code SableVoidFit} 会在旋转维度（含天域带）行驶/静置列车周围写入 {@code structure_void}，
     * 动态光源等模组也会写入 {@code minecraft:light}，其 {@code isAir()} 均为 {@code false}。
     */
    public static boolean isSkyTransparent(BlockState state) {
        return state == null || state.isAir() || state.is(Blocks.STRUCTURE_VOID) || state.is(Blocks.LIGHT);
    }

    /**
     * 带上下文的天光透明判定：除 {@link #isSkyTransparent(BlockState)} 外，对任意三方模组写入的
     * “完全不可见 + 无流体 + 零挡光 + 无碰撞箱”的技术占位方块同样不视为实体屋顶遮挡
     * （玻璃为 {@code RenderShape.MODEL}、屏障碰撞箱非空、液体有流体态，三者仍严格遮挡）。
     */
    public static boolean isSkyTransparent(Level level, BlockPos pos, BlockState state) {
        if (isSkyTransparent(state)) {
            return true;
        }
        return state.getRenderShape() == RenderShape.INVISIBLE
                && state.getFluidState().isEmpty()
                && state.getLightBlock(level, pos) == 0
                && state.getCollisionShape(level, pos).isEmpty();
    }
}