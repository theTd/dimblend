package dimblend.blocks.power;

import dev.ryanhcode.sable.companion.SableCompanion;
import dev.ryanhcode.sable.companion.SubLevelAccess;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.plot.LevelPlot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;

/**
 * 唯一直接引用 Sable 类型的类（编译期 {@code compileOnly}）。
 *
 * <p>只在 {@link PowerCompat#sableLoaded()} 为真时触达。Sable 的子层级方块仍存放在父维度
 * 的区块网格里（远离主世界的 plot 坐标区），因此检查「车厢顶棚」就是检查所在 plot 区块列里
 * 该方块上方的方块。任何 Sable 运行期异常（载具拆解/正在组装的瞬间）都按「无遮挡」兜底，
 * 不让单个面板的每秒评估打断服务端 tick。</p>
 */
public final class SableBridge {
    private SableBridge() {
    }

    public static Vec3 projectToWorld(Level level, Vec3 position) {
        try {
            return SableCompanion.INSTANCE.projectOutOfSubLevel(level, position);
        } catch (RuntimeException failure) {
            return position;
        }
    }

    /**
     * 该位置若位于 Sable 子层级内，扫描 plot 列中 {@code pos} 上方直到世界最高处的方块：
     * {@code strict} 下任意非空气方块都算遮挡；否则按 {@code getLightBlock > 0} 判定（玻璃不挡）。
     */
    public static boolean obstructedSubLevelColumn(Level level, BlockPos plotPos, boolean strict) {
        try {
            SubLevelAccess access = SableCompanion.INSTANCE.getContaining(level, (Vec3i) plotPos);
            if (!(access instanceof SubLevel subLevel) || subLevel.isRemoved()) {
                return false;
            }
            LevelPlot plot = subLevel.getPlot();
            if (plot == null) {
                return false;
            }
            ChunkPos localChunk = plot.toLocal(new ChunkPos(plotPos));
            LevelChunk chunk = plot.getChunk(localChunk);
            if (chunk == null) {
                return false;
            }
            return PowerSky.obstructedColumn(level, chunk, plotPos, strict);
        } catch (RuntimeException | LinkageError failure) {
            return false;
        }
    }
}