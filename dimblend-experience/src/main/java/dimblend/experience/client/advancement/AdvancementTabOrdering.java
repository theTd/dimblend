package dimblend.experience.client.advancement;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.AdvancementNode;
import net.minecraft.resources.ResourceLocation;

/**
 * 成就页签的确定性排序（委托 {@link AdvancementPageLayout}）：
 * 5 个 Excel 指南页签固定最前（生存、区域、列车、动力、威胁），DBL 紧随其后，
 * 其余原页签保持输入相对顺序，5 个指定页签固定最后。
 *
 * <p>{@code AdvancementTree#addAll} 的输入序决定了根节点的插入序，也就决定了客户端
 * {@code AdvancementTab} 的创建序；排序后 {@link AdvancementPageLayout} 再为每个真实页签
 * 计算逻辑页与槽位，不引入任何空占位页签。</p>
 */
public final class AdvancementTabOrdering {

    /** 默认打开的页签根：第 1 页的「生存」指南。 */
    public static final ResourceLocation DEFAULT_TAB = AdvancementPageLayout.DEFAULT_TAB;

    /** 原 DBL 根页签，排序中紧随 5 个指南页签之后。 */
    public static final ResourceLocation DBL_TAB = AdvancementPageLayout.FALLBACK_TAB;

    /** 固定挪到最后一页的 5 个根页签。 */
    public static final Set<ResourceLocation> PAGE_TWO_TABS = AdvancementPageLayout.PAGE_TWO_TABS;

    /**
     * 页签列表重排（仅重排，绝不改写 {@link AdvancementPageLayout} 的预计算布局）。
     *
     * <p>本方法挂在 {@code AdvancementTree#addAll} 上，而 {@code addAll} 不只收到整包同步，
     * 还会收到增量包（{@code reset=false}，例如玩家解锁成就后服务端补发 1~N 个新子进度，
     * 其中往往不含任何根节点）。若在这里用「本批次的根」调用
     * {@link AdvancementPageLayout#prepare}，空 roots 会把全量布局清空成空表，下一次打开
     * 成就界面时所有页签都会退回 NeoForge 的 {@code index / 26} 朴素分页。布局只由
     * {@code AdvancementsScreen#init} HEAD 与界面打开期间新根到达时按活体成就树的全部可见根
     * 重建（见 {@link #prepareFromTreeRoots(Iterable)}）。</p>
     */
    public static List<AdvancementHolder> reorderHolders(Collection<AdvancementHolder> holders) {
        if (holders == null || holders.isEmpty()) {
            return List.of();
        }
        return reorder(holders, AdvancementHolder::id);
    }

    /**
     * 从活体成就树收集「带 display 的根」的 id（无 display 的根不会创建页签）。
     * 顺序即树的根插入序，逻辑页/槽位由 {@link AdvancementPageLayout#prepare} 内的
     * {@link AdvancementPageLayout#orderTabs} 再定序。
     */
    public static List<ResourceLocation> displayRootIds(Iterable<AdvancementNode> roots) {
        if (roots == null) {
            return List.of();
        }
        List<ResourceLocation> ids = new ArrayList<>();
        for (AdvancementNode node : roots) {
            if (node != null && node.advancement().display().isPresent()) {
                ids.add(node.holder().id());
            }
        }
        return List.copyOf(ids);
    }

    /**
     * 用活体成就树的全部可见根重建 {@link AdvancementPageLayout#prepare} 布局，
     * 返回参与布局的根 id 列表（供调用方计算 {@code maxPageFor}）。
     */
    public static List<ResourceLocation> prepareFromTreeRoots(Iterable<AdvancementNode> roots) {
        List<ResourceLocation> ids = displayRootIds(roots);
        AdvancementPageLayout.prepare(ids);
        return ids;
    }

    /**
     * 通用重排（单测用 id 驱动，避免构造 {@code Advancement}）。返回不可变列表；输入为空时
     * 返回 {@link List#of()}。
     */
    public static <T> List<T> reorder(Collection<T> items, Function<T, ResourceLocation> idOf) {
        if (items == null || items.isEmpty()) {
            return List.of();
        }
        List<ResourceLocation> ids = new ArrayList<>(items.size());
        Map<ResourceLocation, Deque<T>> byId = new LinkedHashMap<>();
        for (T item : items) {
            ResourceLocation id = idOf.apply(item);
            ids.add(id);
            byId.computeIfAbsent(id, k -> new ArrayDeque<>()).add(item);
        }
        List<T> ordered = new ArrayList<>(items.size());
        for (ResourceLocation id : AdvancementPageLayout.orderTabs(ids)) {
            Deque<T> bucket = byId.get(id);
            if (bucket != null && !bucket.isEmpty()) {
                ordered.add(bucket.removeFirst());
            }
        }
        return List.copyOf(ordered);
    }

    private AdvancementTabOrdering() {
    }
}
