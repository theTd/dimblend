package dimblend.experience.compat.create.stockkeeperrequest;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.ToIntFunction;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

/**
 * 仓库管理员订货草稿的纯规则层：主键匹配、条目/数量夹取、基线逐项比对。
 *
 * <p>本类刻意不 import 任何 Create 类型（{@code BigItemStack} 只在 codec/网络层出现），
 * 这样单测无需 Bootstrap 注册表也能直接跑规则——沿用 {@code StockKeeperOrderMatcher}
 * 把算法抽成 {@code StackView} 的手法（见 {@code dimblend-dev} §8.81）。
 */
public final class StockKeeperDraftRules {

    /** 订货面板可见槽位上限（Create 面板 3x3 九格）。 */
    public static final int MAX_ENTRIES = 9;

    /** {@code BigItemStack.INF} 的数值，超过它 Create 会当成无限库存，草稿里必须夹住。 */
    public static final int MAX_COUNT = 1_000_000_000;

    /** 客户端两条改动之间最小落盘间隔：10 tick = 500ms，避免拖条每帧刷包。 */
    public static final int SAVE_INTERVAL_TICKS = 10;

    /** 服务端确认面板关闭后，放行一次性关屏补存包的宽限窗口：40 tick = 2 秒。 */
    public static final long CLOSE_FLUSH_TTL_TICKS = 40L;

    private StockKeeperDraftRules() {
    }

    /**
     * 草稿主键匹配：维度 + 坐标 + 物流频率 id 三者都指向同一台仓库管理员才算同一份草稿。
     *
     * <p>维度必须精确相等（{@code ResourceKey} 自带维度类型判定），所以下界/末地/自定义
     * 维度里同坐标的方块不会互相串味。频率 id 任一侧缺失（{@code Optional.empty()}，例如
     * 方块还没建好物流网络，或草稿是频率建立前写的）时视为同一台，避免刚接上物流网络就丢草稿。
     *
     * @return 三个主键全部可用且互相匹配时才为 {@code true}
     */
    public static boolean sameKeeper(ResourceKey<Level> storedDimension, BlockPos storedPos,
            Optional<UUID> storedFrequency, ResourceKey<Level> currentDimension, BlockPos currentPos,
            Optional<UUID> currentFrequency) {
        if (storedDimension == null || currentDimension == null || storedPos == null || currentPos == null) {
            return false;
        }
        if (!storedDimension.equals(currentDimension) || !storedPos.equals(currentPos)) {
            return false;
        }
        UUID stored = storedFrequency == null ? null : storedFrequency.orElse(null);
        UUID current = currentFrequency == null ? null : currentFrequency.orElse(null);
        return stored == null || current == null || stored.equals(current);
    }

    /**
     * 数量夹取：负数/零一律归零，超过 {@link #MAX_COUNT} 压回上限。
     *
     * <p>零值由调用方丢弃（{@code itemsToOrder.removeIf(count <= 0)} 是 Create 自己的收尾）。
     */
    public static int clampCount(int count) {
        if (count <= 0) {
            return 0;
        }
        return Math.min(count, MAX_COUNT);
    }

    /**
     * 条目裁剪：只保留前 {@link #MAX_ENTRIES} 条（面板 3x3 可见槽位）。
     *
     * <p>这是「九格」这条边界的唯一出处：{@code StockKeeperOrderDraft#copyEntries} 净化完数量后
     * 也走这里收尾，所以单测覆盖本方法就等于覆盖了落盘与同步两条链路的九格上限。
     *
     * @return 截断后的只读列表视图；入参为空或 {@code null} 时返回空表
     */
    public static <E> List<E> clampEntries(List<E> entries) {
        if (entries == null || entries.isEmpty()) {
            return List.of();
        }
        return entries.subList(0, Math.min(entries.size(), MAX_ENTRIES));
    }

    /**
     * 基线逐项比对：条目顺序、物品（含组件）、数量全部一致才算「未改动」。
     *
     * <p>顺序也要比：Create 允许玩家拖动重排，重排属于可见改动，横幅随即消失。
     * 用 {@code isSameItemSameComponents} 语义而不是 {@code ItemStack.matches}（后者额外比
     * 堆叠数，而草稿只关心物品+组件）。
     */
    public static boolean sameEntries(List<? extends EntryView> left, List<? extends EntryView> right) {
        if (left == null || right == null) {
            return left == right;
        }
        if (left.size() != right.size()) {
            return false;
        }
        for (int i = 0; i < left.size(); i++) {
            EntryView a = left.get(i);
            EntryView b = right.get(i);
            if (a == null || b == null) {
                if (a != b) {
                    return false;
                }
                continue;
            }
            if (a.draftCount() != b.draftCount() || !a.sameDraftItem(b)) {
                return false;
            }
        }
        return true;
    }

    /**
     * 当前订单是否恰好等于「把上一版按现有库存夹取一次」的结果。
     *
     * <p>Create 的 {@code revalidateOrders()} 会把每条订货数量压到 {@code min(数量, 可用量)}，
     * 可用量为 0 的条目整条丢弃。这一步是<b>系统</b>在改 {@code itemsToOrder}，玩家什么都没动，
     * 「已加载缓存」横幅不该因此撤掉。所以先算出「夹取后应该长什么样」，只有当前订单与之
     * 逐条对齐时才认定这是夹取、把基线降级到夹取后的版本；玩家真改了订单就返回 {@code false}。
     *
     * @param available 每个条目的可用量；{@code BigItemStack.INF} 直接给
     *                  {@link #MAX_COUNT}，{@code min} 自然退化成「不夹」
     */
    public static boolean isInventoryClamp(List<? extends EntryView> previous, List<? extends EntryView> current,
            ToIntFunction<EntryView> available) {
        if (previous == null || current == null || available == null) {
            return false;
        }
        int cursor = 0;
        for (EntryView entry : previous) {
            if (entry == null) {
                continue;
            }
            int capped = Math.min(entry.draftCount(), Math.max(0, available.applyAsInt(entry)));
            if (capped <= 0) {
                continue;
            }
            if (cursor >= current.size()) {
                return false;
            }
            EntryView actual = current.get(cursor++);
            if (actual == null || actual.draftCount() != capped || !entry.sameDraftItem(actual)) {
                return false;
            }
        }
        return cursor == current.size();
    }

    /**
     * 判定关屏后迟到的一次性补存包是否在合法宽限窗口内。
     *
     * <p>宽限期严格从服务端确认该面板关闭（{@code PlayerContainerEvent.Close}）的 serverTick 起算，
     * 因此无论面板打开了 1 秒还是 20 分钟，玩家编辑后立即关闭都不会因超时丢单。</p>
     */
    public static boolean canAcceptCloseFlush(ResourceKey<Level> closedDimension, BlockPos closedPos,
            int closedContainerId, long closedAtServerTick, ResourceKey<Level> currentDimension,
            BlockPos payloadPos, int payloadContainerId, long nowServerTick) {
        if (closedDimension == null || closedPos == null || currentDimension == null || payloadPos == null) {
            return false;
        }
        if (closedContainerId != payloadContainerId
                || !closedDimension.equals(currentDimension)
                || !closedPos.equals(payloadPos)) {
            return false;
        }
        long elapsed = nowServerTick - closedAtServerTick;
        return elapsed >= 0L && elapsed <= CLOSE_FLUSH_TTL_TICKS;
    }

    /**
     * 草稿条目只读视图。实现方可以包 {@code BigItemStack}，也可以在单测里包任意值，
     * 这样规则层不用碰 Create 类型。
     */
    public interface EntryView {

        /** 订货数量（已夹取过的值）。 */
        int draftCount();

        /** 与另一条目是否同物品同组件。 */
        boolean sameDraftItem(EntryView other);
    }
}
