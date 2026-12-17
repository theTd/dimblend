package dimblend.experience.client.advancement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

class AdvancementPageLayoutTest {
    private static final List<ResourceLocation> GUIDE = AdvancementPageLayout.GUIDE_TABS;
    private static final List<ResourceLocation> PAGE_TWO = AdvancementPageLayout.PAGE_TWO_TAB_LIST;

    @Test
    void guideTabsAreFixedFirstPageInExactOrder() {
        List<ResourceLocation> input = new ArrayList<>();
        input.add(id("create", "root"));
        input.add(PAGE_TWO.get(0));
        input.addAll(List.of(GUIDE.get(4), GUIDE.get(2), GUIDE.get(0), GUIDE.get(3), GUIDE.get(1)));
        input.add(AdvancementPageLayout.FALLBACK_TAB);
        List<ResourceLocation> ordered = AdvancementPageLayout.orderTabs(input);
        assertEquals(GUIDE, ordered.subList(0, 5), "5 个指南页签固定为第 1 页且顺序固定");
        assertEquals(AdvancementPageLayout.FALLBACK_TAB, ordered.get(5), "DBL 紧随指南页签");
    }

    @Test
    void pageOneIsGuideAndOriginalTabsMoveToPageTwo() {
        List<ResourceLocation> roots = rootsWithOriginals(33);
        Map<ResourceLocation, AdvancementPageLayout.TabSlot> layout = AdvancementPageLayout.layoutFor(roots);

        assertEquals(roots.size(), layout.size(), "不得制造任何空占位页签");
        for (int i = 0; i < 5; i++) {
            AdvancementPageLayout.TabSlot slot = layout.get(GUIDE.get(i));
            assertNotNull(slot);
            assertEquals(0, slot.page());
            assertEquals(i, slot.localSlot());
        }
        AdvancementPageLayout.TabSlot dbl = layout.get(AdvancementPageLayout.FALLBACK_TAB);
        assertNotNull(dbl);
        assertEquals(1, dbl.page(), "原本第一页从第 2 页开始");
        assertEquals(0, dbl.localSlot(), "DBL 是原第一页的第一个");

        // original group = DBL + 27 others = 28 -> page1 26 slots, overflow 2 on page2
        int overflowOnPage2 = 0;
        for (ResourceLocation id : roots) {
            if (GUIDE.contains(id) || PAGE_TWO.contains(id)) {
                continue;
            }
            AdvancementPageLayout.TabSlot slot = layout.get(id);
            assertTrue(slot.localSlot() >= 0 && slot.localSlot() < AdvancementPageLayout.PAGE_SIZE);
            if (slot.page() == 2) {
                overflowOnPage2++;
            }
        }
        assertEquals(2, overflowOnPage2, "超过 26 的真实页签自然溢出到额外子页，无空占位");
        // PAGE_TWO after overflow: page 3
        for (ResourceLocation id : PAGE_TWO) {
            AdvancementPageLayout.TabSlot slot = layout.get(id);
            assertNotNull(slot, "PAGE_TWO 页签必须存在: " + id);
            assertEquals(3, slot.page(), "溢出子页后，PAGE_TWO 顺延到最后一个逻辑页");
        }
        assertEquals(3, AdvancementPageLayout.maxPage(roots));
    }

    @Test
    void pageTwoStartsOnLogicalPageThreeWithNoOverflow() {
        List<ResourceLocation> roots = new ArrayList<>(GUIDE);
        roots.add(AdvancementPageLayout.FALLBACK_TAB);
        roots.add(id("create", "root"));
        roots.addAll(PAGE_TWO);
        Map<ResourceLocation, AdvancementPageLayout.TabSlot> layout = AdvancementPageLayout.layoutFor(roots);
        assertEquals(1, layout.get(AdvancementPageLayout.FALLBACK_TAB).page());
        assertEquals(1, layout.get(id("create", "root")).page());
        for (ResourceLocation id : PAGE_TWO) {
            assertEquals(2, layout.get(id).page(), "原第二页页签固定落在第 3 页（逻辑页 2）");
        }
        assertEquals(2, AdvancementPageLayout.maxPage(roots));
    }

    @Test
    void tinyServerStillKeepsPageTwoSemantics() {
        List<ResourceLocation> roots = new ArrayList<>(GUIDE);
        roots.addAll(PAGE_TWO);
        Map<ResourceLocation, AdvancementPageLayout.TabSlot> layout = AdvancementPageLayout.layoutFor(roots);
        assertEquals(GUIDE.size() + PAGE_TWO.size(), layout.size());
        for (ResourceLocation id : PAGE_TWO) {
            assertEquals(2, layout.get(id).page(), "没有原页签时 PAGE_TWO 仍从逻辑页 2 开始");
        }
        assertEquals(2, AdvancementPageLayout.maxPage(roots));
    }

    @Test
    void overflowRespectsSlotBoundsAndNoDuplicates() {
        List<ResourceLocation> roots = new ArrayList<>(GUIDE);
        roots.add(AdvancementPageLayout.FALLBACK_TAB);
        for (int i = 0; i < 60; i++) {
            roots.add(id("pack" + i, "root"));
        }
        roots.addAll(PAGE_TWO);
        Map<ResourceLocation, AdvancementPageLayout.TabSlot> layout = AdvancementPageLayout.layoutFor(roots);
        assertEquals(5 + 1 + 60 + 5, layout.size());
        Map<Integer, Set<Integer>> used = new java.util.HashMap<>();
        for (AdvancementPageLayout.TabSlot slot : layout.values()) {
            assertTrue(slot.localSlot() < AdvancementPageLayout.PAGE_SIZE);
            assertTrue(used.computeIfAbsent(slot.page(), k -> new HashSet<>()).add(slot.localSlot()),
                    "同一页槽位不得重复");
        }
        // original group 61 -> pages 1,2,3 (26+26+9); PAGE_TWO on page 4
        int maxOriginalPage = 0;
        for (ResourceLocation id : roots) {
            if (GUIDE.contains(id) || PAGE_TWO.contains(id)) continue;
            maxOriginalPage = Math.max(maxOriginalPage, layout.get(id).page());
        }
        assertEquals(3, maxOriginalPage);
        for (ResourceLocation id : PAGE_TWO) {
            assertEquals(4, layout.get(id).page());
        }
    }

    @Test
    void syntheticIndexMatchesPageAndSlotAndPrepareWorks() {
        List<ResourceLocation> roots = rootsWithOriginals(33);
        AdvancementPageLayout.prepare(roots);
        try {
            for (ResourceLocation id : roots) {
                AdvancementPageLayout.TabSlot slot = AdvancementPageLayout.layoutFor(roots).get(id);
                int synthetic = AdvancementPageLayout.syntheticIndex(id, 999);
                assertEquals(slot.syntheticIndex(), synthetic);
                assertEquals(slot.page(), synthetic / AdvancementPageLayout.PAGE_SIZE);
                assertEquals(slot.localSlot(), synthetic % AdvancementPageLayout.PAGE_SIZE);
            }
            assertEquals(999, AdvancementPageLayout.syntheticIndex(id("unknown", "root"), 999));
        } finally {
            AdvancementPageLayout.clearPrepared();
        }
    }

    @Test
    void reorderPreservesDuplicatesAndIdempotence() {
        List<ResourceLocation> input = new ArrayList<>();
        input.add(id("create", "root"));
        input.add(PAGE_TWO.get(0));
        input.add(GUIDE.get(0));
        input.add(id("create", "root"));
        List<ResourceLocation> ordered = AdvancementTabOrdering.reorder(input, id -> id);
        assertEquals(4, ordered.size());
        assertEquals(GUIDE.get(0), ordered.get(0));
        assertEquals(id("create", "root"), ordered.get(1));
        assertEquals(PAGE_TWO.get(0), ordered.get(3));
        assertEquals(ordered, AdvancementTabOrdering.reorder(ordered, id -> id));
        assertFalse(AdvancementPageLayout.orderTabs(null).iterator().hasNext());
    }

    private static List<ResourceLocation> rootsWithOriginals(int originalCount) {
        List<ResourceLocation> roots = new ArrayList<>(GUIDE);
        roots.add(AdvancementPageLayout.FALLBACK_TAB);
        for (int i = 1; i < originalCount - PAGE_TWO.size(); i++) {
            roots.add(id("pack" + i, "root"));
        }
        roots.addAll(PAGE_TWO);
        return roots;
    }

    private static ResourceLocation id(String ns, String path) {
        return ResourceLocation.fromNamespaceAndPath(ns, path);
    }
}
