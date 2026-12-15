package dimblend.experience.compat.cca;

import java.util.UUID;

import javax.annotation.Nullable;

import com.mrh0.createaddition.blocks.connector.ConnectorType;
import com.mrh0.createaddition.energy.IWireNode;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

/**
 * C1：跨 Sable 子层级布线的大接线器（Large Connector）规则。
 *
 * <p>用户口径（2026-12-16，{@code c1_scope = stack_with_coupling}）：
 * <ul>
 *   <li>同域（同一载具内部、或双方都在真实世界）永远允许；</li>
 *   <li>主世界（{@code null}）与任一载具子层级之间的配对一律拒绝，即使直接耦合也不放行；</li>
 *   <li>载具 A ↔ 载具 B 的跨域布线必须先满足原「直接耦合」口径
 *       （{@link SableCoupledWireRules#allowsWire(Level, BlockPos, BlockPos)}），
 *       并且两端接线器都为 {@link ConnectorType#Large} 才放行；</li>
 *   <li>任一端是 Small（含 Redstone Relay：Create: Addition 1.5.10 中
 *       {@code RedstoneRelayBlockEntity#getConnectorType()} 返回 {@code Small}）
 *       即不放行；旧口径下已连出的跨域小接线器线缆由 {@code SubLevelWireDistanceMixin}
 *       返回 {@code Double.MAX_VALUE}，复用 Create: Addition 的 {@code LONG} 判定与
 *       {@code WireBreakLogic} 10 tick 自动断线。</li>
 * </ul>
 * 唯一决策函数为 {@link #allowsWire(UUID, UUID, boolean, EndpointPair)}：运行期
 * {@link #allowsWire(Level, BlockPos, BlockPos)} 与单元测试都只走这一个函数，避免
 * 测试口径与实机路径分叉。</p>
 */
public final class SableLargeConnectorRules {

    /** 两端接线器类型探测结果；{@link #UNLOADED} 表示任一端区块/plot 未加载。 */
    public enum EndpointPair {
        BOTH_LARGE,
        NOT_BOTH_LARGE,
        UNLOADED
    }

    /**
     * 唯一连线判定（纯函数）。
     *
     * <p>同域直接允许（不读取 {@code endpointPair}）；任一端为真实世界（{@code null}）而另一端为
     * 载具子层级时一律返回 {@code false}（即使 {@code directlyCoupled == true}）；载具间跨域要求
     * 直接耦合，并且端点组合不是 {@link EndpointPair#NOT_BOTH_LARGE}：
     * {@link EndpointPair#BOTH_LARGE} 放行，{@link EndpointPair#UNLOADED} fail-open 放行（原因见
     * {@link #classifyEndpointPair(boolean, boolean, IWireNode, IWireNode)}）。</p>
     *
     * @param firstSubLevel   第一端所在子层级 UUID；真实世界为 null
     * @param secondSubLevel  第二端所在子层级 UUID；真实世界为 null
     * @param directlyCoupled 两端所在载具是否被车钩直接耦合
     * @param endpointPair    两端接线器类型探测结果
     */
    public static boolean allowsWire(@Nullable UUID firstSubLevel, @Nullable UUID secondSubLevel,
            boolean directlyCoupled, EndpointPair endpointPair) {
        if (SableCoupledWireRules.isSameWiringDomain(firstSubLevel, secondSubLevel)) {
            return true;
        }
        if (firstSubLevel == null || secondSubLevel == null) {
            return false;
        }
        if (!directlyCoupled) {
            return false;
        }
        return endpointPair != EndpointPair.NOT_BOTH_LARGE;
    }

    /** 单个接线器是否 Large；null 或非 Large 一律 false。 */
    public static boolean isLargeConnector(@Nullable IWireNode node) {
        return node != null && node.getConnectorType() == ConnectorType.Large;
    }

    /**
     * 按加载状态与节点分类两端接线器组合。
     *
     * <p><b>未加载端点（关键安全语义）：</b>只要任一端所在区块/plot 未加载，就无法区分
     * 它是 Large 还是 Small，此时返回 {@link EndpointPair#UNLOADED}，由决策函数按
     * 「视作 Large」放行，让调用方保持原距离计算：{@code WireBreakLogic} 每 10 tick 用
     * {@code wireDistanceSquared > maxLength²} 判过远并自动断线，若把「未知」当 Small
     * 会返回 {@code Double.MAX_VALUE}，在部分区块加载/卸载时会误扯断一条合法的跨域
     * Large-Large 线。连接建立路径（{@code sable_createaddition_compat} 的
     * {@code WireSpoolMixin}）在调距离计算前已确认两端 BlockEntity 都加载且非空，所以
     * 这里的 fail-open 不会放行新的非法连接；等未加载一侧重新加载后，下一次巡检会按
     * 真实类型判定（非 Large 则自动断开）。</p>
     */
    public static EndpointPair classifyEndpointPair(boolean firstLoaded, boolean secondLoaded,
            @Nullable IWireNode firstNode, @Nullable IWireNode secondNode) {
        if (!firstLoaded || !secondLoaded) {
            return EndpointPair.UNLOADED;
        }
        return isLargeConnector(firstNode) && isLargeConnector(secondNode)
                ? EndpointPair.BOTH_LARGE
                : EndpointPair.NOT_BOTH_LARGE;
    }

    /**
     * 运行期连线判定：解析两端子层级 UUID、耦合状态与端点类型后交给唯一决策函数
     * {@link #allowsWire(UUID, UUID, boolean, EndpointPair)}。
     */
    public static boolean allowsWire(Level level, BlockPos pos1, BlockPos pos2) {
        UUID firstSubLevel = SableCoupledWireRules.subLevelId(level, pos1);
        UUID secondSubLevel = SableCoupledWireRules.subLevelId(level, pos2);
        boolean sameDomain = SableCoupledWireRules.isSameWiringDomain(firstSubLevel, secondSubLevel);
        // 同域无需耦合探测/端点探测；跨域时 SableCoupledWireRules.allowsWire 即直接耦合结果。
        boolean directlyCoupled = !sameDomain && SableCoupledWireRules.allowsWire(level, pos1, pos2);
        EndpointPair endpointPair = directlyCoupled
                ? resolveEndpointPair(level, pos1, pos2)
                : EndpointPair.UNLOADED;
        return allowsWire(firstSubLevel, secondSubLevel, directlyCoupled, endpointPair);
    }

    /**
     * 端点类型运行期探测：任一端未加载直接返回 {@link EndpointPair#UNLOADED}，不触碰区块
     * （避免把未加载区块强行加载出来）；否则按两端节点是否都为 Large 分类。
     *
     * <p>端点解析走 {@code level.isLoaded(pos)} + {@code IWireNode.getWireNode(level, pos)}：
     * Sable 把子层级方块存在独立的 plot 区块网格里，其 {@code ServerChunkCacheMixin}
     * 让 {@code Level.isLoaded} / {@code getChunk} 按 plot 坐标直接命中；因此这套解析对
     * 真实世界坐标与子层级 plot 坐标都成立。</p>
     */
    private static EndpointPair resolveEndpointPair(Level level, BlockPos pos1, BlockPos pos2) {
        if (!level.isLoaded(pos1) || !level.isLoaded(pos2)) {
            return EndpointPair.UNLOADED;
        }
        return classifyEndpointPair(true, true,
                IWireNode.getWireNode(level, pos1),
                IWireNode.getWireNode(level, pos2));
    }

    private SableLargeConnectorRules() {
    }
}
