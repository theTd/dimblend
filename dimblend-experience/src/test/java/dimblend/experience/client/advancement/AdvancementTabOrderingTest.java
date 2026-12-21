package dimblend.experience.client.advancement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.minecraft.SharedConstants;
import net.minecraft.advancements.Advancement;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.AdvancementNode;
import net.minecraft.advancements.AdvancementRequirements;
import net.minecraft.advancements.AdvancementRewards;
import net.minecraft.advancements.AdvancementType;
import net.minecraft.advancements.DisplayInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.loading.LoadingModList;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * 页签排序：5 个指南页签固定最前，DBL 紧随其后，其余原页签保持输入顺序，
 * PAGE_TWO 固定在最后（逻辑分页由 {@link AdvancementPageLayout} 计算）。
 */
class AdvancementTabOrderingTest {
    private static final List<ResourceLocation> PAGE_TWO = AdvancementPageLayout.PAGE_TWO_TAB_LIST;
    private static final List<ResourceLocation> GUIDE = AdvancementPageLayout.GUIDE_TABS;

    @BeforeAll
    static void bootstrapMinecraft() {
        // holder() 会构造 DisplayInfo + ItemStack.EMPTY，触发 BuiltInRegistries 静态初始化；
        // 若本类在 JUnit 的类执行顺序里排在任何 bootstrap 测试之前，未 bootstrap 的注册表会被
        // 永久毒化（同 JVM 后续 90+ 个测试连锁 NoClassDefFoundError）。与其余注册表相关测试同口径先 bootstrap。
        if (LoadingModList.get() == null) {
            LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        }
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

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

    @Test
    void reorderHoldersOnlyReordersAndNeverTouchesPreparedLayout() {
        List<ResourceLocation> roots = mixedRoots();
        AdvancementTabOrdering.prepareFromTreeRoots(treeNodes(roots));
        try {
            Map<ResourceLocation, AdvancementPageLayout.TabSlot> snapshot = snapshotPrepared(roots);

            // 1) 整包同步：重排根（指南在最前、PAGE_TWO 在最后），但布局本身仍由界面 init HEAD 重建。
            List<AdvancementHolder> fullBatch = rootHolders(roots);
            List<AdvancementHolder> ordered = AdvancementTabOrdering.reorderHolders(fullBatch);
            assertEquals(AdvancementPageLayout.orderTabs(idsOf(fullBatch)), idsOf(ordered));
            assertEquals(snapshot, snapshotPrepared(roots));

            // 2) 增量包只带子进度（无根）：旧实现会用空 roots 调 prepare(List.of()) 清空 prepared，
            //    导致下次打开界面所有页签退回 index / 26。现在 prepared 必须原封不动。
            AdvancementHolder child = holder(id("guide", "child"), id("guide", "root"), true);
            List<AdvancementHolder> childBatch = List.of(child);
            assertEquals(childBatch, AdvancementTabOrdering.reorderHolders(childBatch));
            assertEquals(snapshot, snapshotPrepared(roots), "增量非根同步绝不能改写 prepared");
            assertNull(AdvancementPageLayout.preparedSlot(id("guide", "child")),
                    "子进度不是页签根，不应进入布局");

            // 3) 只含无 display 根（隐藏根）的批次同样不能动布局。
            AdvancementHolder hiddenRoot = holder(id("hidden", "root"), null, false);
            AdvancementTabOrdering.reorderHolders(List.of(hiddenRoot));
            assertEquals(snapshot, snapshotPrepared(roots));
            assertNull(AdvancementPageLayout.preparedSlot(id("hidden", "root")));
        } finally {
            AdvancementPageLayout.clearPrepared();
        }
    }

    @Test
    void screenInitRebuildFromLiveTreeRootsKeepsEveryTabOnLogicalPage() {
        List<ResourceLocation> roots = mixedRoots();
        // 模拟此前发生过增量同步（prepared 曾经被清空）后再次打开界面：
        AdvancementPageLayout.clearPrepared();
        AdvancementTabOrdering.reorderHolders(List.of(holder(id("guide", "child"), id("guide", "root"), true)));
        assertNull(AdvancementPageLayout.preparedSlot(roots.get(0)), "前置条件：布局为空");

        List<ResourceLocation> liveIds = AdvancementTabOrdering.prepareFromTreeRoots(treeNodes(roots));
        try {
            assertEquals(roots, liveIds, "收集活体树全部带 display 的根，保持树顺序");
            Map<ResourceLocation, AdvancementPageLayout.TabSlot> expected =
                    AdvancementPageLayout.layoutFor(roots);
            assertEquals(expected, snapshotPrepared(roots));
            for (ResourceLocation rootId : roots) {
                AdvancementPageLayout.TabSlot slot = AdvancementPageLayout.preparedSlot(rootId);
                assertNotNull(slot);
                assertEquals(expected.get(rootId), slot);
                assertEquals(slot.syntheticIndex(), AdvancementPageLayout.syntheticIndex(rootId, 999),
                        "合成下标必须命中预计算槽位，不能退回 fallback index: " + rootId);
            }
            assertEquals(AdvancementPageLayout.maxPage(roots), AdvancementPageLayout.maxPageFor(liveIds));
        } finally {
            AdvancementPageLayout.clearPrepared();
        }
    }

    @Test
    void incrementalNewRootArrivalComputesAllTabsWhenPreparedFromLiveTreeRoots() {
        List<ResourceLocation> base = mixedRoots();
        ResourceLocation newRootId = id("newmod", "root");
        ResourceLocation hiddenId = id("hidden", "root");
        List<ResourceLocation> afterArrival = new ArrayList<>(base);
        afterArrival.add(newRootId);

        // 全量同步后 prepared 只覆盖 base；界面打开期间增量包带来一个新根。
        AdvancementTabOrdering.prepareFromTreeRoots(treeNodes(base));
        try {
            assertNull(AdvancementPageLayout.preparedSlot(newRootId), "新根尚未进入旧布局");

            List<AdvancementNode> liveTree = new ArrayList<>(treeNodes(base));
            liveTree.add(new AdvancementNode(holder(newRootId, null, true), null));
            liveTree.add(new AdvancementNode(holder(hiddenId, null, false), null)); // 无 display 的根不建页签

            List<ResourceLocation> liveIds = AdvancementTabOrdering.prepareFromTreeRoots(liveTree);
            assertEquals(afterArrival, liveIds, "live 树中的隐藏根不得进入布局");
            assertNull(AdvancementPageLayout.preparedSlot(hiddenId));

            Map<ResourceLocation, AdvancementPageLayout.TabSlot> expected =
                    AdvancementPageLayout.layoutFor(afterArrival);
            for (ResourceLocation rootId : afterArrival) {
                AdvancementPageLayout.TabSlot slot = AdvancementPageLayout.preparedSlot(rootId);
                assertNotNull(slot, "每个页签都必须有 (page, slot): " + rootId);
                assertEquals(expected.get(rootId), slot);
                assertTrue(slot.localSlot() >= 0 && slot.localSlot() < AdvancementPageLayout.PAGE_SIZE);
                assertEquals(slot.page(), AdvancementPageLayout.syntheticIndex(rootId, 999)
                        / AdvancementPageLayout.PAGE_SIZE);
                assertEquals(slot.localSlot(), AdvancementPageLayout.syntheticIndex(rootId, 999)
                        % AdvancementPageLayout.PAGE_SIZE);
            }
            AdvancementPageLayout.TabSlot newSlot = AdvancementPageLayout.preparedSlot(newRootId);
            assertEquals(1, newSlot.page(), "新原页签接在原页签末尾（仍属逻辑页 1）");
            assertEquals(2, AdvancementPageLayout.maxPageFor(liveIds), "PAGE_TWO 仍在最后一个逻辑页");
        } finally {
            AdvancementPageLayout.clearPrepared();
        }
    }

    private static List<ResourceLocation> mixedRoots() {
        // 指南 + DBL + 1 个普通原页签 + PAGE_TWO 全量：跨 3 个逻辑页（0 / 1 / 2）。
        List<ResourceLocation> roots = new ArrayList<>(GUIDE);
        roots.add(AdvancementTabOrdering.DBL_TAB);
        roots.add(id("create", "root"));
        roots.addAll(PAGE_TWO);
        return roots;
    }

    private static List<AdvancementNode> treeNodes(List<ResourceLocation> roots) {
        List<AdvancementNode> nodes = new ArrayList<>(roots.size());
        for (ResourceLocation rootId : roots) {
            nodes.add(new AdvancementNode(holder(rootId, null, true), null));
        }
        return nodes;
    }

    private static List<AdvancementHolder> rootHolders(List<ResourceLocation> roots) {
        List<AdvancementHolder> holders = new ArrayList<>(roots.size());
        for (ResourceLocation rootId : roots) {
            holders.add(holder(rootId, null, true));
        }
        return holders;
    }

    private static List<ResourceLocation> idsOf(List<AdvancementHolder> holders) {
        return holders.stream().map(AdvancementHolder::id).toList();
    }

    private static Map<ResourceLocation, AdvancementPageLayout.TabSlot> snapshotPrepared(
            List<ResourceLocation> roots) {
        Map<ResourceLocation, AdvancementPageLayout.TabSlot> snapshot =
                new java.util.LinkedHashMap<>();
        for (ResourceLocation rootId : roots) {
            AdvancementPageLayout.TabSlot slot = AdvancementPageLayout.preparedSlot(rootId);
            if (slot != null) {
                snapshot.put(rootId, slot);
            }
        }
        return snapshot;
    }

    private static AdvancementHolder holder(ResourceLocation holderId, ResourceLocation parent, boolean withDisplay) {
        Optional<DisplayInfo> display = withDisplay
                ? Optional.of(new DisplayInfo(ItemStack.EMPTY, Component.literal("title"),
                        Component.literal("desc"), Optional.empty(), AdvancementType.TASK, true, true, false))
                : Optional.empty();
        Advancement advancement = new Advancement(Optional.ofNullable(parent), display, AdvancementRewards.EMPTY,
                Map.of(), AdvancementRequirements.EMPTY, false);
        return new AdvancementHolder(holderId, advancement);
    }

    private static ResourceLocation id(String namespace, String path) {
        return ResourceLocation.fromNamespaceAndPath(namespace, path);
    }
}
