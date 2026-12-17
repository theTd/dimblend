package dimblend.experience.client.advancement;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.resources.ResourceLocation;

/**
 * 成就页签的邏輯分頁：5 个 Excel 指南页签固定在第 1 页，原本的页签按原顺序从第 2 页开始，
 * 原本的 {@code PAGE_TWO_TABS} 固定排在最后（第 3 页，或在原页签溢出后顺延）。
 *
 * <p>NeoForge 的 {@code AdvancementTab.create(index)} 用 {@code index / 26} 算页、{@code index % 26}
 * 算槽位；本类不制造任何空占位页签，只给真实页签分配 {@code logicalPage * 26 + localSlot}
 * 的合成 index，再由客户端 mixin 写入 {@code AdvancementTab#page/#index} 和 {@code maxPages}。</p>
 */
public final class AdvancementPageLayout {
    /** {@code AdvancementTabType} 的槽位总数（8 + 8 + 5 + 5）。 */
    public static final int PAGE_SIZE = 26;

    public static final ResourceLocation DEFAULT_TAB =
            ResourceLocation.fromNamespaceAndPath("dimblend_experience", "guide/survival/root");
    public static final ResourceLocation FALLBACK_TAB =
            ResourceLocation.fromNamespaceAndPath("dimblend_experience", "dbl/root");

    /** 第 1 页的 5 个指南页签，顺序即 UI 展示顺序。 */
    public static final List<ResourceLocation> GUIDE_TABS = List.of(
            DEFAULT_TAB,
            ResourceLocation.fromNamespaceAndPath("dimblend_experience", "guide/regions/root"),
            ResourceLocation.fromNamespaceAndPath("dimblend_experience", "guide/train/root"),
            ResourceLocation.fromNamespaceAndPath("dimblend_experience", "guide/power/root"),
            ResourceLocation.fromNamespaceAndPath("dimblend_experience", "guide/threats/root"));

    public static final List<ResourceLocation> PAGE_TWO_TAB_LIST = List.of(
            ResourceLocation.fromNamespaceAndPath("fieldnotes", "welcome"),
            ResourceLocation.fromNamespaceAndPath("betterdeserttemples", "root"),
            ResourceLocation.fromNamespaceAndPath("biomesoplenty", "biomesoplenty/root"),
            ResourceLocation.fromNamespaceAndPath("betterdungeons", "root"),
            ResourceLocation.fromNamespaceAndPath("yet_another_thirst", "root"));

    public static final Set<ResourceLocation> PAGE_TWO_TABS = Set.copyOf(PAGE_TWO_TAB_LIST);

    public record TabSlot(int page, int localSlot) {
        public TabSlot {
            if (page < 0) {
                throw new IllegalArgumentException("page must be >= 0");
            }
            if (localSlot < 0 || localSlot >= PAGE_SIZE) {
                throw new IllegalArgumentException("localSlot out of range: " + localSlot);
            }
        }

        /** 交给 {@code AdvancementTab.create} 的合成下标：page = index/26，slot = index%26。 */
        public int syntheticIndex() {
            return page * PAGE_SIZE + localSlot;
        }
    }

    private static volatile Map<ResourceLocation, TabSlot> prepared = Map.of();

    private AdvancementPageLayout() {
    }

    /**
     * 页签排序：指南 5 页签（固定顺序）→ DBL → 其余（保持输入相对顺序）→ PAGE_TWO 名单（保持输入顺序）。
     * 重复 id 不丢失，方便纯函数测试覆盖边界。
     */
    public static List<ResourceLocation> orderTabs(Collection<ResourceLocation> input) {
        if (input == null || input.isEmpty()) {
            return List.of();
        }
        List<ResourceLocation> ordered = new ArrayList<>(input.size());
        for (ResourceLocation guide : GUIDE_TABS) {
            for (ResourceLocation id : input) {
                if (guide.equals(id)) {
                    ordered.add(id);
                }
            }
        }
        for (ResourceLocation id : input) {
            if (FALLBACK_TAB.equals(id)) {
                ordered.add(id);
            }
        }
        for (ResourceLocation id : input) {
            if (GUIDE_TABS.contains(id) || FALLBACK_TAB.equals(id) || PAGE_TWO_TABS.contains(id)) {
                continue;
            }
            ordered.add(id);
        }
        for (ResourceLocation id : input) {
            if (PAGE_TWO_TABS.contains(id)) {
                ordered.add(id);
            }
        }
        return List.copyOf(ordered);
    }

    /**
     * 计算每个真实页签的 (logicalPage, localSlot)。
     *
     * <p>页 0：指南 5 页签；页 1 起：原页签（DBL 第一，其余保序，每页 26 个，溢出顺延）；
     * 原页签之后：{@code PAGE_TWO_TABS}（每页 26 个）。即使原页签为空也保留页 1 的语义，
     * PAGE_TWO 仍从页 2 开始，保证「原第 1 页 → 第 2 页、原第 2 页 → 第 3 页」的固定含义。</p>
     */
    public static Map<ResourceLocation, TabSlot> layoutFor(Collection<ResourceLocation> rootIds) {
        List<ResourceLocation> ordered = orderTabs(rootIds);
        Map<ResourceLocation, TabSlot> layout = new LinkedHashMap<>();
        int guideSlot = 0;
        for (ResourceLocation id : ordered) {
            if (GUIDE_TABS.contains(id) && guideSlot < PAGE_SIZE) {
                layout.putIfAbsent(id, new TabSlot(0, guideSlot++));
            }
        }
        List<ResourceLocation> original = new ArrayList<>();
        for (ResourceLocation id : ordered) {
            if (!GUIDE_TABS.contains(id) && !PAGE_TWO_TABS.contains(id)) {
                original.add(id);
            }
        }
        int page = 1;
        int slot = 0;
        for (ResourceLocation id : original) {
            if (slot >= PAGE_SIZE) {
                page++;
                slot = 0;
            }
            layout.putIfAbsent(id, new TabSlot(page, slot++));
        }
        int originalPages = Math.max(1, (original.size() + PAGE_SIZE - 1) / PAGE_SIZE);
        int pageTwoStart = 1 + originalPages;
        int pageTwoSlot = 0;
        int pageTwoPage = pageTwoStart;
        for (ResourceLocation id : ordered) {
            if (!PAGE_TWO_TABS.contains(id)) {
                continue;
            }
            if (pageTwoSlot >= PAGE_SIZE) {
                pageTwoPage++;
                pageTwoSlot = 0;
            }
            layout.putIfAbsent(id, new TabSlot(pageTwoPage, pageTwoSlot++));
        }
        return Map.copyOf(layout);
    }

    public static int maxPage(Collection<ResourceLocation> rootIds) {
        int max = 0;
        for (TabSlot slot : layoutFor(rootIds).values()) {
            max = Math.max(max, slot.page());
        }
        return max;
    }

    public static int maxPageFor(Collection<ResourceLocation> rootIds) {
        return maxPage(rootIds);
    }

    /** 保存当前世界所有可见根的布局，供 {@code AdvancementTab.create} 同步查询。 */
    public static void prepare(Collection<ResourceLocation> rootIds) {
        prepared = layoutFor(rootIds);
    }

    public static TabSlot preparedSlot(ResourceLocation id) {
        return id == null ? null : prepared.get(id);
    }

    /** 客户端 {@code AdvancementTab.create} 调用：命中预计算布局则返回合成 index，否则保持原值。 */
    public static int syntheticIndex(ResourceLocation id, int fallbackIndex) {
        TabSlot slot = preparedSlot(id);
        return slot == null ? fallbackIndex : slot.syntheticIndex();
    }

    public static void clearPrepared() {
        prepared = Map.of();
    }
}
