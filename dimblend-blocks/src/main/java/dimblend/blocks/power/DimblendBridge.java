package dimblend.blocks.power;

import dimblend.api.WorldPositions;
import dimblend.band.BandLaneSync;
import dimblend.time.ServerBandTime;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * 唯一直接引用 {@code dimblend} 主模组 API 的类。
 *
 * <p>只在 {@link PowerCompat#dimblendLoaded()} 为真时由 {@link PowerCompat} 触达；
 * 编译期依赖是 {@code compileOnly project(":dimblend")}，运行期缺席时本类不会被类加载。</p>
 */
public final class DimblendBridge {
    private DimblendBridge() {
    }

    public static Vec3 projectToWorld(Level level, Vec3 position) {
        return WorldPositions.projectToWorld(level, position);
    }

    /** {@code BandLaneSync.laneAt}：旋转维度的分带 lane 名；非旋转维度/非旋转生成器返回 {@code "unknown"}。 */
    public static String laneAt(ServerLevel level, int worldBlockX) {
        return BandLaneSync.laneAt(level, worldBlockX);
    }

    /**
     * 在 {@link ServerBandTime#run(Level, BlockPos, Runnable)} 栈内读取时间。
     * 旋转维度的固定带（暮色/星光/下界/末地等）会读到该带被钉住的时间；地表带没有锁定目标，
     * 读到的仍是世界时钟 {@code level.getDayTime()}。
     */
    public static long dayTimeAt(Level level, BlockPos worldPos) {
        long[] holder = new long[1];
        ServerBandTime.run(level, worldPos, () -> holder[0] = level.getDayTime());
        return holder[0];
    }
}