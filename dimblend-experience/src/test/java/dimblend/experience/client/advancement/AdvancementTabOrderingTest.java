package dimblend.experience.client.advancement;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

/**
 * 页签排序：5 个指南页签固定最前，DBL 紧随其后，其余原页签保持输入顺序，
 * PAGE_TWO 固定在最后（逻辑分页由 {@link AdvancementPageLayout} 计算）。
 */
class AdvancementTabOrderingTest {
    private static final List<ResourceLocation> PAGE_TWO = AdvancementPageLayout.PAGE_TWO_TAB_LIST;
    private static final List<ResourceLocation> GUIDE = AdvancementPageLayout.GUIDE_TABS;

    @Test
    void guideTabsFirstThenDblThenOthersThenPageTwo() {
        List<ResourceLocation> input = new ArrayList<>();
        input.add(id("create", "root"));
        input.addAll(PAGE_TWO);
        input.add(AdvancementTabOrdering.DBL_TAB);
        input.add(GUIDE.get(3));
        input.add(GUIDE.get(0));
        input.add(id("minecraft", "story/root"));
        input.addAll(GUIDE.subList(1, 3));
        input.add(GUIDE.get(4));

        List<ResourceLocation> ordered = AdvancementTabOrdering.reorder(input, id -> id);
        assertEquals(GUIDE, ordered.subList(0, 5), "5 个指南页签固定最前且顺序固定");
        assertEquals(AdvancementTabOrdering.DBL_TAB, ordered.get(5), "DBL 紧接指南页签");
        assertEquals(id("create", "root"), ordered.get(6));
        assertEquals(id("minecraft", "story/root"), ordered.get(7));
        assertEquals(Set.copyOf(PAGE_TWO), Set.copyOf(ordered.subList(ordered.size() - 5, ordered.size())));
    }

    @Test
    void reorderIsIdempotentAndKeepsDuplicates() {
        List<ResourceLocation> input = new ArrayList<>(GUIDE);
        input.add(AdvancementTabOrdering.DBL_TAB);
        input.add(id("create", "root"));
        input.add(id("create", "root"));
        input.addAll(PAGE_TWO);
        List<ResourceLocation> once = AdvancementTabOrdering.reorder(input, id -> id);
        List<ResourceLocation> twice = AdvancementTabOrdering.reorder(once, id -> id);
        assertEquals(once, twice);
        assertEquals(input.size(), once.size());
    }

    @Test
    void absentDefaultTabStillOrdersGuidesPresent() {
        List<ResourceLocation> input = new ArrayList<>();
        input.add(id("create", "root"));
        input.addAll(PAGE_TWO);
        List<ResourceLocation> ordered = AdvancementTabOrdering.reorder(input, id -> id);
        assertEquals(id("create", "root"), ordered.get(0));
        assertEquals(PAGE_TWO, ordered.subList(1, 6));
    }

    @Test
    void emptyInputsAreHandled() {
        assertEquals(List.of(), AdvancementTabOrdering.<ResourceLocation>reorder(null, id -> id));
        assertEquals(List.of(), AdvancementTabOrdering.<ResourceLocation>reorder(List.of(), id -> id));
        assertEquals(List.of(), AdvancementTabOrdering.reorderHolders(List.of()));
    }

    @Test
    void genericOverloadPreservesIdsAndGrouping() {
        record Entry(ResourceLocation id) {}
        Entry guide = new Entry(GUIDE.get(0));
        Entry pageTwo = new Entry(PAGE_TWO.get(0));
        Entry middle = new Entry(id("create", "root"));
        Entry dbl = new Entry(AdvancementTabOrdering.DBL_TAB);

        List<Entry> ordered = AdvancementTabOrdering.reorder(
                List.of(pageTwo, middle, dbl, guide), Entry::id);

        assertEquals(4, ordered.size());
        assertEquals(guide, ordered.get(0));
        assertEquals(dbl, ordered.get(1));
        assertEquals(middle, ordered.get(2));
        assertEquals(pageTwo, ordered.get(3));
    }

    private static ResourceLocation id(String namespace, String path) {
        return ResourceLocation.fromNamespaceAndPath(namespace, path);
    }


}
