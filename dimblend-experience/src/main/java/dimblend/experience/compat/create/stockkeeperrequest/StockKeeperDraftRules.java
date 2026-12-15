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

    /**
     * 草稿条目/配方条目上限。
     *
     * <p>面板 3x3 九格只限制玩家手动加购的可见槽位；Create 的剪贴板/蓝图模式下
     * {@code requestSchematicList()} 会把图纸里所有配方的原料一次性塞进 {@code itemsToOrder}，
     * 10 条以上是常态，草稿层绝不能截断成 9 条。这里只保留一个防畸形包/损坏存档的宽松上限。</p>
     */
    public static final int MAX_ENTRIES = 4096;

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
     * 条目裁剪：只保留前 {@link #MAX_ENTRIES} 条（4096 条宽松上限，覆盖真实整合包蓝图调色板，不截断蓝图自动填充）。
     *
     * <p>这是草稿条目数量边界的唯一出处：{@code StockKeeperOrderDraft#copyEntries} 与
     * {@code copyRecipes} 净化完后都走这里收尾，所以单测覆盖本方法就等于覆盖了落盘与同步链路的上限。</p>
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
     * 仓库管理员订货面板身份守卫（Create 6.0.10 的服务端菜单实现类是
     * {@code StockKeeperCategoryMenu}，客户端是 {@code StockKeeperRequestMenu}，
     * 两者共用 {@code STOCK_KEEPER_REQUEST} 类型；分类编辑面板则是 {@code STOCK_KEEPER_CATEGORY}）。
     *
     * <p>调用方必须先确认实现类，再决定是否读取 {@code getType()}——原版部分菜单在
     * {@code MenuType} 为空时 {@code getType()} 会抛 {@code UnsupportedOperationException}。</p>
     *
     * @param knownRequestMenuClass 实现类是否为 {@code StockKeeperRequestMenu} 或
     *                              {@code StockKeeperCategoryMenu}
     * @param actualMenuType        已确认实现类后读出的菜单类型（可为 null）
     * @param requestMenuType       注册的 {@code STOCK_KEEPER_REQUEST} 菜单类型
     * @return 只有已知实现类且类型精确等于请求面板类型时才为 true
     */
    public static boolean isRequestMenu(boolean knownRequestMenuClass, Object actualMenuType,
            Object requestMenuType) {
        return knownRequestMenuClass && actualMenuType != null && actualMenuType.equals(requestMenuType);
    }

    /**
     * 重新打开同一台仓库管理员时收到的草稿回包该怎么处理：
     *
     * <p>Create 6.0.10 在持有剪贴板/蓝图时会把图纸配方自动填进 {@code itemsToOrder}（可能早于
     * 草稿回包到达）。同管理员且缓存草稿非空时，缓存必须覆盖这份自动填充并显示「已加载缓存」；
     * 没有缓存或缓存为空时必须原样保留自动填充，不得清空玩家的图纸列表。</p>
     *
     * @param hasCachedDraft 服务端回包是否带有该管理员的缓存草稿
     * @param draftEmpty     草稿的订货条目与配方条目是否都为空
     * @return true = 清空面板当前列表并恢复缓存；false = 保留 Create 的剪贴板自动填充
     */
    public static boolean cachedDraftOverridesAutoFill(boolean hasCachedDraft, boolean draftEmpty) {
        return hasCachedDraft && !draftEmpty;
    }

    /**
     * 服务端草稿同步回包到达时，是否应当用缓存草稿覆盖面板当前列表。
     *
     * <p>玩家在等待回包期间已经手动改过订单（{@code userEdited}）时，迟到回包绝不能用缓存覆盖实时编辑，
     * 否则玩家刚加购/改数量的条目会被悄悄冲掉；此时由界面保留实时订单并立刻回写服务端。</p>
     *
     * @param userEdited     玩家是否已实际修改过订货条目或配方条目
     * @param hasCachedDraft 服务端回包是否带有该管理员的缓存草稿
     * @param draftEmpty     草稿的订货条目与配方条目是否都为空
     * @return true = 恢复缓存草稿；false = 保留玩家实时订单或 Create 自动填充
     */
    public static boolean shouldApplyIncomingSync(boolean userEdited, boolean hasCachedDraft, boolean draftEmpty) {
        return !userEdited && cachedDraftOverridesAutoFill(hasCachedDraft, draftEmpty);
    }

    /**
     * 关屏时是否必须尝试补存草稿。
     *
     * <p>正常链路在收到同步回包（或兜底 tick）后放行 {@code saveEnabled}；但玩家可能在回包到达前就改完并关屏，
     * 此时只要 {@code userEdited} 为真也必须补存，否则玩家的编辑会被整单丢掉。</p>
     */
    public static boolean shouldFlushOnClose(boolean saveEnabled, boolean userEdited) {
        return saveEnabled || userEdited;
    }

    /**
     * Create 触发 {@code requestSchematicList()} 自动填充前，是否必须屏蔽它以免清空重填 {@code itemsToOrder}。
     *
     * <p>恢复缓存草稿后当然要屏蔽；玩家在异步草稿回包到达前就已手改订单（{@code userEdited}）时同样要屏蔽，
     * 否则 Create 会先清掉玩家编辑再填回图纸，随后回包跳过旧草稿并把图纸订单当玩家编辑保存。</p>
     */
    public static boolean shouldSuppressSchematicAutoFill(boolean restoredDraft, boolean userEdited) {
        return restoredDraft || userEdited;
    }

    /**
     * 关屏时是否必须真的发出草稿保存包。
     *
     * <p>服务端草稿状态尚未确认（{@code hasConfirmedSavedState == false}，例如玩家在同步回包到达前就
     * 加购又删空并关屏）时，即使当前订单与初始空基线逐项相同也必须发包，才能把服务端旧草稿清空；
     * 服务端状态已确认时才按基线比对跳过冗余包。</p>
     */
    public static boolean shouldSendCloseFlush(boolean saveEnabled, boolean userEdited,
            boolean hasConfirmedSavedState, boolean matchesLastSaved) {
        if (!shouldFlushOnClose(saveEnabled, userEdited)) {
            return false;
        }
        return !hasConfirmedSavedState || !matchesLastSaved;
    }

    /**
     * 待保存的订货条目或配方条目是否超过 {@link #MAX_ENTRIES} 上限（超出部分会被裁掉，调用方必须给玩家可见提示，绝不静默截断）。
     */
    public static boolean wasTruncated(int itemCount, int recipeCount) {
        return itemCount > MAX_ENTRIES || recipeCount > MAX_ENTRIES;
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
