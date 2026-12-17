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

    /** 页签列表重排并预计算逻辑分页。 */
    public static List<AdvancementHolder> reorderHolders(Collection<AdvancementHolder> holders) {
        if (holders == null || holders.isEmpty()) {
            return List.of();
        }
        List<ResourceLocation> roots = new ArrayList<>();
        for (AdvancementHolder holder : holders) {
            if (holder.value().parent().isEmpty() && holder.value().display().isPresent()) {
                roots.add(holder.id());
            }
        }
        AdvancementPageLayout.prepare(roots);
        return reorder(holders, AdvancementHolder::id);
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
