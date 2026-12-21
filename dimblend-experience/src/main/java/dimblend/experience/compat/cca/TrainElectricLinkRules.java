package dimblend.experience.compat.cca;

import com.mrh0.createaddition.energy.IWireNode;
import dimblend.experience.advancement.GuideAdvancements;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.neoforged.fml.ModList;

/**
 * 列车「列车电力跨接」的判定核心：只有**两个不同 Sable 子层级上的大型接线器（Large Connector）
 * 之间、本次点击真正新建了连接**才算数。
 *
 * <p>「真正新建了连接」只看 {@code WireSpool.useOn} 里 {@code IWireNode.connect(...)} 的<b>返回值
 * </b> {@code WireConnectResult.isLinked()}（仅 LINKED / LINKED_IN / LINKED_OUT）。不能再用
 * {@code getTypeOfConnection(level, pos1, pos2) != null} 从世界状态反推：端点被拆掉一端后
 * 另一端可能残留单向连接记录（{@code connect} 返回 EXISTS、isLinked=false），这种残留连接会被
 * 误判成「刚连上成功」。</p>
 *
 * <p>判定用 createaddition {@code WireConnectResult} 的枚举名（{@link #isFreshLinkResult(String)}）
 * 传递结果，本类因此仍是纯逻辑：单测不需要加载 CCA / Sable 类。所有 CCA / Sable 类型引用都收在惰性
 * 内部类 {@link CcaAccess} 里，createaddition 或 sable 缺席时本类可在普通 JVM 里加载。</p>
 */
public final class TrainElectricLinkRules {
    /** 卡片路径（{@code dimension:path} 的 path 部分）。 */
    public static final String CARD_PATH = "guide/train/train_electric_link";

    /** {@code WireConnectResult.isLinked()} 认的三种「新建连接成功」枚举名（probe: createaddition 1.5.10）。 */
    public static final String RESULT_LINKED = "LINKED";
    public static final String RESULT_LINKED_IN = "LINKED_IN";
    public static final String RESULT_LINKED_OUT = "LINKED_OUT";

    private TrainElectricLinkRules() {
    }

    /**
     * {@code WireConnectResult} 枚举名 → 本次点击是否真正新建了连接（与 {@code result.isLinked()} 等价：
     * 仅 LINKED / LINKED_IN / LINKED_OUT）。LONG（超距变长线）、EXISTS（目标端还挂着残留的单向连接记录）、
     * REMOVED（拆线）、REQUIRES_HIGH_CURRENT、OBSTRUCTED、INVALID、NO_CONNECTION 等一律不算。
     */
    public static boolean isFreshLinkResult(@Nullable String resultName) {
        return RESULT_LINKED.equals(resultName)
                || RESULT_LINKED_IN.equals(resultName)
                || RESULT_LINKED_OUT.equals(resultName);
    }

    /**
     * 纯判定：本次点击真正新建连接 && 两端都在载具子层级 && 两端不是同一子层级 && 两端都是大型接线器。
     */
    public static boolean countsForCard(@Nullable String resultName, @Nullable UUID firstSubLevel,
                                        @Nullable UUID secondSubLevel, boolean firstLarge, boolean secondLarge) {
        return isFreshLinkResult(resultName)
                && firstSubLevel != null
                && secondSubLevel != null
                && !firstSubLevel.equals(secondSubLevel)
                && firstLarge
                && secondLarge;
    }

    /**
     * 服务端：pos1（线轴里存的已选端点）与 pos2（本次点击的接线器）在本次点击返回 {@code resultName}
     * 之后，是否构成一次跨载具大型接线器连接。拆线 / 超距 / 残留 EXISTS 在碰 CCA / Sable 类之前就返回 false。
     */
    public static boolean isCrossSubLevelLargeConnectorLink(Level level, @Nullable BlockPos pos1,
                                                            @Nullable BlockPos pos2, @Nullable String resultName) {
        if (level == null || level.isClientSide || pos1 == null || pos2 == null || resultName == null
                || !ModList.get().isLoaded("createaddition") || !ModList.get().isLoaded("sable")) {
            return false;
        }
        if (!isFreshLinkResult(resultName)) {
            return false;
        }
        UUID first = SableCoupledWireRules.subLevelId(level, pos1);
        UUID second = SableCoupledWireRules.subLevelId(level, pos2);
        if (first == null || second == null || first.equals(second)) {
            return false;
        }
        boolean firstLarge = CcaAccess.isLargeConnector(level, pos1);
        boolean secondLarge = CcaAccess.isLargeConnector(level, pos2);
        return countsForCard(resultName, first, second, firstLarge, secondLarge);
    }

    /**
     * {@code WireSpool.useOn} 捕获到本次点击真实的 {@code WireConnectResult}（连接/拆除已写入节点、
     * 线轴 NBT 尚未清空）之后的授予入口。
     */
    public static void onWireSpoolUsed(ServerPlayer player, ServerLevel level, BlockPos firstPos, BlockPos secondPos,
                                       @Nullable String resultName) {
        if (player == null || level == null || firstPos == null || secondPos == null) {
            return;
        }
        if (!GuideAdvancements.isPending(player, GuideAdvancements.id(CARD_PATH))) {
            return;
        }
        if (isCrossSubLevelLargeConnectorLink(level, firstPos, secondPos, resultName)) {
            GuideAdvancements.grant(player, GuideAdvancements.id(CARD_PATH));
        }
    }

    /** CCA / Sable 类的惰性隔离：createaddition 未加载时本内部类不会被加载。 */
    private static final class CcaAccess {
        private static boolean isLargeConnector(Level level, BlockPos pos) {
            return SableLargeConnectorRules.isLargeConnector(IWireNode.getWireNode(level, pos));
        }
    }
}