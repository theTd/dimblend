package dimblend.radio.client;

import java.util.UUID;

import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.plot.LevelPlot;
import dev.ryanhcode.sable.sublevel.plot.PlotChunkHolder;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.JukeboxBlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;

/**
 * 唯一直接引用 Sable 实现类的适配层。调用方必须先判 {@code ModList.get().isLoaded("sable")}
 * 再进这里，未装 Sable 的客户端就不会解析这些符号，模组运行时仍然只依赖 companion shim。
 *
 * <p>两件事都只读客户端内存、不做区块加载：唱片机 = 该子层级全部已加载 plot 区块的
 * BlockEntity 表；玩家是否还在盒内 = 世界坐标的扫掠盒（{@code SubLevel#boundingBox()}），
 * 盒顶 1.5 格余量见 {@link SableOnboardTracker#insideBounds}。</p>
 */
final class SableJukeboxProbe {

    /** 该子层级里是否至少有一个唱片机（空盘、普通唱片、电台模式、正在播都算）。 */
    static boolean hasJukebox(Level level, UUID subLevelId) {
        SubLevel subLevel = subLevel(level, subLevelId);
        if (subLevel == null) {
            return false;
        }
        LevelPlot plot = subLevel.getPlot();
        if (plot == null) {
            return false;
        }
        for (PlotChunkHolder holder : plot.getLoadedChunks()) {
            LevelChunk chunk = holder == null ? null : holder.getChunk();
            if (chunk == null || chunk.getBlockEntities().isEmpty()) {
                continue;
            }
            for (BlockEntity blockEntity : chunk.getBlockEntities().values()) {
                // 跳过已经 removed 的 BE；只要存在一个唱片机就够，不看盘、模式、播放与红石信号。
                if (blockEntity != null && !blockEntity.isRemoved()
                        && blockEntity instanceof JukeboxBlockEntity) {
                    return true;
                }
            }
        }
        return false;
    }

    /** 玩家脚点是否仍在这个子层级的世界包围盒里（XZ 投影内 + 盒顶 1.5 格余量）。 */
    static boolean containsPlayer(Level level, UUID subLevelId, Vec3 playerPos) {
        SubLevel subLevel = subLevel(level, subLevelId);
        return subLevel != null && SableOnboardTracker.insideBounds(subLevel.boundingBox(), playerPos);
    }

    /** 子层级仍存在且未 removed 才返回它；容器缺失、未装 Sable、已拆除都返回 null。 */
    private static SubLevel subLevel(Level level, UUID subLevelId) {
        SubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) {
            return null;
        }
        SubLevel subLevel = container.getSubLevel(subLevelId);
        return subLevel == null || subLevel.isRemoved() ? null : subLevel;
    }

    private SableJukeboxProbe() {
    }
}
