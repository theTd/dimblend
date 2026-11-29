package dimblend.blocks.compat.rail.client;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.jetbrains.annotations.Nullable;

import dev.ryanhcode.sable.companion.SableCompanion;
import dev.ryanhcode.sable.companion.SubLevelAccess;
import dimblend.blocks.compat.rail.TrainTubeLinksPayload;
import dimblend.blocks.compat.rail.TrainTubeNetworkManager;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.fluids.FluidStack;

/**
 * 客户端持有的"每个管道节点当前池里是什么流体"（服务端推快照，客户端整体替换）。
 *
 * <p>池只存在服务端 {@code TrainTubeSavedData}，客户端原本拿不到：护目镜要看"这条管道里是什么液体"
 * 就必须有一条数据通道。通道跟随 {@link TrainTubeLinksPayload} 的快照一起走（同一份包、同一次广播、
 * 同一个维度键），因此不需要额外的请求/响应往返，也不会出现"线缆已连但护目镜还是空"的时序窗口。</p>
 *
 * <p><b>键是节点键</b>（{@link TrainTubeNetworkManager#nodeKey(BlockPos, UUID)}，= 子层级 UUID + plot 坐标）：
 * 服务端把<b>整个分量里每个节点</b>都以同一份流体登记进来——池的规范锚点是分量内字典序最小的节点，
 * 若只发锚点，玩家看管道中段就永远查不到。分量内节点数是几十的量级，只在流体身份变化时发一次。</p>
 *
 * <p>{@link #accept} 由载荷处理在主线程调用（{@code enqueueWork}）；维度键同样由载荷携带
 * （理由见 {@link ClientTrainTubeLinks}），登出与断线清空（{@link TrainTubeClient#onLoggingOut}）。</p>
 */
public final class ClientTrainTubePools {

    private static ResourceKey<Level> dimension;
    private static Map<String, FluidStack> pools = Map.of();

    private ClientTrainTubePools() {
    }

    public static void accept(ResourceKey<Level> receivedDimension, List<TrainTubeLinksPayload.PoolEntry> entries) {
        dimension = receivedDimension;
        if (entries == null || entries.isEmpty()) {
            pools = Map.of();
            return;
        }
        Map<String, FluidStack> map = new HashMap<>();
        for (TrainTubeLinksPayload.PoolEntry entry : entries) {
            if (entry != null && entry.fluid() != null && !entry.fluid().isEmpty()) {
                map.put(entry.nodeKey(), entry.fluid().copy());
            }
        }
        pools = Map.copyOf(map);
    }

    /** 该方块实体所在节点的池内容；空管 / 不在本维度 / 尚无快照一律 {@code null}。 */
    @Nullable
    public static FluidStack fluidFor(ResourceKey<Level> currentDimension, BlockEntity blockEntity) {
        if (!matches(currentDimension)) {
            return null;
        }
        SubLevelAccess subLevel = SableCompanion.INSTANCE.getContainingClient(blockEntity);
        UUID subLevelId = subLevel == null ? null : subLevel.getUniqueId();
        return pools.get(TrainTubeNetworkManager.nodeKey(blockEntity.getBlockPos(), subLevelId));
    }

    public static void clear() {
        dimension = null;
        pools = Map.of();
    }

    private static boolean matches(ResourceKey<Level> currentDimension) {
        // 与 ClientTrainTubeLinks 同口径：按 location 比，避开对 ResourceKey 实例同一性的依赖
        return dimension != null && currentDimension != null
                && dimension.location().equals(currentDimension.location());
    }
}
