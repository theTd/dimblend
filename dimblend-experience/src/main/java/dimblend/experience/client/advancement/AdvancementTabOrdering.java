package dimblend.experience.client.advancement;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.resources.ResourceLocation;

/**
 * 成就页签的确定性排序：DBL 根永远第一个，5 个指定页签永远最后。
 *
 * <p><b>为什么必须客户端自己定序。</b>页签顺序 = 客户端 {@code AdvancementTree} 里根节点的
 * 插入序，而插入序来自 {@code ClientboundUpdateAdvancementsPacket.added}——服务端
 * {@code PlayerAdvancements} 用 {@code HashSet<AdvancementHolder>} 收集、{@code AdvancementHolder}
 * 的 {@code hashCode} 就是 {@code ResourceLocation} 的哈希。也就是说页签序是「哈希桶序」，
 * 随整合包增删 mod 漂移，无法静态推导。这里在 {@code AdvancementTree#addAll} 的入参上重排，
 * 后续 {@code AdvancementTab.create(index = tabs.size())} 自然得到正确 index/page，不需要碰
 * {@code AdvancementTab} 的 final index 字段。</p>
 *
 * <p>33 个页签 + {@code AdvancementTabType.MAX_TABS = 26} 时：DBL 落在 index 0（第 1 页），
 * 5 个指定页签落在 index 28..32（第 2 页），其余页签保持原来的相对顺序。</p>
 */
public final class AdvancementTabOrdering {

    /** 默认打开的页签根（{@code DimBlend Advancements} 的根）。 */
    public static final ResourceLocation DEFAULT_TAB =
            ResourceLocation.fromNamespaceAndPath("dimblend_experience", "dbl/root");

    /** 固定挪到第二页的 5 个根页签（顺序不重要，输出保留它们在原集合里的相对顺序）。 */
    public static final Set<ResourceLocation> PAGE_TWO_TABS = Set.of(
            ResourceLocation.fromNamespaceAndPath("fieldnotes", "welcome"),
            ResourceLocation.fromNamespaceAndPath("betterdeserttemples", "root"),
            ResourceLocation.fromNamespaceAndPath("biomesoplenty", "biomesoplenty/root"),
            ResourceLocation.fromNamespaceAndPath("betterdungeons", "root"),
            ResourceLocation.fromNamespaceAndPath("yet_another_thirst", "root"));

    /** 页签列表重排：默认页签 → 其余（保序）→ 第二页名单（保序）。 */
    public static List<AdvancementHolder> reorderHolders(Collection<AdvancementHolder> holders) {
        return reorder(holders, AdvancementHolder::id);
    }

    /**
     * 通用重排（单测用 id 驱动，避免构造 {@code Advancement}）。返回不可变列表；输入为空时
     * 返回 {@link List#of()}，不复制非空集合以外的内容。
     */
    public static <T> List<T> reorder(Collection<T> items, Function<T, ResourceLocation> idOf) {
        if (items == null || items.isEmpty()) {
            return List.of();
        }
        List<T> defaultTabs = new ArrayList<>(1);
        List<T> middle = new ArrayList<>(items.size());
        List<T> pageTwo = new ArrayList<>(PAGE_TWO_TABS.size());
        for (T item : items) {
            ResourceLocation id = idOf.apply(item);
            if (DEFAULT_TAB.equals(id)) {
                defaultTabs.add(item);
            } else if (PAGE_TWO_TABS.contains(id)) {
                pageTwo.add(item);
            } else {
                middle.add(item);
            }
        }
        List<T> ordered = new ArrayList<>(items.size());
        ordered.addAll(defaultTabs);
        ordered.addAll(middle);
        ordered.addAll(pageTwo);
        return List.copyOf(ordered);
    }

    private AdvancementTabOrdering() {
    }
}
