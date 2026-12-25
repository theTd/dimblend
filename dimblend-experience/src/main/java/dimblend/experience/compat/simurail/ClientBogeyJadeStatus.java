package dimblend.experience.compat.simurail;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

/**
 * 客户端侧物理转向架 Jade 状态缓存（对应 {@link BogeyJadeStatusPayload}）。
 *
 * <p>整维度快照替换：{@link #accept} 收到某维度的快照就整体覆盖该维度（空快照 = 清掉该维度），
 * 所以服务端已移除/解散的转向架不会留下幽灵条目。只读、无副作用；断开连接由客户端登出入口调
 * {@link #reset()} 清掉——否则上一个存档 plot 坐标下的状态会留在缓存里。</p>
 *
 * <p>不标 {@code @OnlyIn(Dist.CLIENT)}：本类只引用通用 Minecraft 类型且会被 {@code compat/jade}
 * 的通用 provider 类引用（Jade 插件在专用服务器上也会被扫描加载），不做物理侧裁剪更安全。</p>
 */
public final class ClientBogeyJadeStatus {

    private static final Map<ResourceKey<Level>, Map<BlockPos, BogeyJadeStatus>> STATUS = new ConcurrentHashMap<>();

    /** 收件人入口：安装到 {@code BogeyJadeStatusSync.RECEIVER}（客户端 setup 时）。 */
    public static void accept(BogeyJadeStatusPayload payload) {
        if (payload == null) {
            return;
        }
        if (payload.statuses().isEmpty()) {
            STATUS.remove(payload.dim());
        } else {
            STATUS.put(payload.dim(), payload.statuses());
        }
    }

    /** 返回服务端下发的状态；尚无该维度快照、或该坐标不在快照里时返回 {@code null}（调用方回落本地计算）。 */
    public static BogeyJadeStatus get(Level level, BlockPos pos) {
        if (level == null || pos == null) {
            return null;
        }
        return get(level.dimension(), pos);
    }

    /** 维度键重载（避免调用方为了查表必须持有 {@link Level}，也便于单测）。 */
    public static BogeyJadeStatus get(ResourceKey<Level> dim, BlockPos pos) {
        if (dim == null || pos == null) {
            return null;
        }
        Map<BlockPos, BogeyJadeStatus> statuses = STATUS.get(dim);
        return statuses == null ? null : statuses.get(pos);
    }

    /** 断线/退出存档时清空（与 {@code ClientDeadmanLatch} / {@code ClientMinimumSpeedState} 同一生命周期）。 */
    public static void reset() {
        STATUS.clear();
    }

    private ClientBogeyJadeStatus() {
    }
}