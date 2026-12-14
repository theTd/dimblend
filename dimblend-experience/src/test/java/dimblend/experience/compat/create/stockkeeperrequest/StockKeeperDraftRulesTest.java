package dimblend.experience.compat.create.stockkeeperrequest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.Test;

/**
 * 草稿主键 / 条目夹取 / 基线比对三条纯规则的边界。
 *
 * <p>这些规则决定「重新打开能不能恢复」「换管理员会不会串味」「库存夹取会不会误撤横幅」，
 * 全部不碰 Create 类型，所以单测不需要 Bootstrap 注册表。
 */
class StockKeeperDraftRulesTest {

    private static final ResourceKey<Level> OVERWORLD =
            ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse("minecraft:overworld"));
    private static final ResourceKey<Level> NETHER =
            ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse("minecraft:the_nether"));
    private static final BlockPos POS = new BlockPos(120, 64, -30);
    private static final UUID FREQ_A = UUID.fromString("00000000-0000-0000-0000-0000000000aa");
    private static final UUID FREQ_B = UUID.fromString("00000000-0000-0000-0000-0000000000bb");

    @Test
    void sameKeeperRequiresExactDimensionPosAndFrequency() {
        assertTrue(StockKeeperDraftRules.sameKeeper(OVERWORLD, POS, Optional.of(FREQ_A),
                OVERWORLD, POS, Optional.of(FREQ_A)), "三维全同必须命中");
        assertFalse(StockKeeperDraftRules.sameKeeper(OVERWORLD, POS, Optional.of(FREQ_A),
                OVERWORLD, POS, Optional.of(FREQ_B)), "同坐标但换了物流频率是另一台管理员");
        assertFalse(StockKeeperDraftRules.sameKeeper(NETHER, POS, Optional.of(FREQ_A),
                OVERWORLD, POS, Optional.of(FREQ_A)), "同坐标不同维度不能串（下界/末地/自定义维度）");
        assertFalse(StockKeeperDraftRules.sameKeeper(OVERWORLD, POS, Optional.of(FREQ_A),
                OVERWORLD, POS.offset(0, 1, 0), Optional.of(FREQ_A)), "坐标必须精确相等");
    }

    @Test
    void sameKeeperTreatsMissingFrequencyAsWildcard() {
        assertTrue(StockKeeperDraftRules.sameKeeper(OVERWORLD, POS, Optional.empty(),
                OVERWORLD, POS, Optional.of(FREQ_A)), "草稿没记频率时算同一台，否则刚接上物流网络就丢草稿");
        assertTrue(StockKeeperDraftRules.sameKeeper(OVERWORLD, POS, Optional.of(FREQ_A),
                OVERWORLD, POS, Optional.empty()), "方块还没接入网络时也算同一台");
        assertFalse(StockKeeperDraftRules.sameKeeper(null, POS, Optional.of(FREQ_A),
                OVERWORLD, POS, Optional.of(FREQ_A)), "空维度一律不命中");
        assertFalse(StockKeeperDraftRules.sameKeeper(OVERWORLD, null, Optional.of(FREQ_A),
                OVERWORLD, POS, Optional.of(FREQ_A)), "空坐标一律不命中");
    }

    @Test
    void clampCountBendsIntoBigItemStackRange() {
        assertEquals(0, StockKeeperDraftRules.clampCount(0));
        assertEquals(0, StockKeeperDraftRules.clampCount(-7));
        assertEquals(5, StockKeeperDraftRules.clampCount(5));
        assertEquals(StockKeeperDraftRules.MAX_COUNT, StockKeeperDraftRules.clampCount(StockKeeperDraftRules.MAX_COUNT));
        assertEquals(StockKeeperDraftRules.MAX_COUNT,
                StockKeeperDraftRules.clampCount(StockKeeperDraftRules.MAX_COUNT + 1), "超过 INF 会变成无限库存，必须压回");
    }

    @Test
    void clampEntriesKeepsOnlyTheNineVisibleSlots() {
        List<Entry> twelve = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            twelve.add(new Entry("item" + i, 1));
        }
        List<Entry> kept = StockKeeperDraftRules.clampEntries(twelve);
        assertEquals(9, kept.size(), "面板只有 3x3 九格");
        assertEquals("item0", kept.get(0).key);
        assertEquals("item8", kept.get(8).key);

        assertEquals(List.of(), StockKeeperDraftRules.clampEntries(List.of()));
        assertEquals(List.of(), StockKeeperDraftRules.clampEntries(null));
    }

    @Test
    void sameEntriesComparesItemCountAndOrder() {
        List<Entry> one = List.of(new Entry("iron", 4), new Entry("zinc", 2));
        assertTrue(StockKeeperDraftRules.sameEntries(one, List.of(new Entry("iron", 4), new Entry("zinc", 2))));
        assertFalse(StockKeeperDraftRules.sameEntries(one, List.of(new Entry("iron", 5), new Entry("zinc", 2))),
                "数量变了就是玩家改动");
        assertFalse(StockKeeperDraftRules.sameEntries(one, List.of(new Entry("zinc", 4), new Entry("iron", 2))),
                "顺序变了也算可见改动");
        assertFalse(StockKeeperDraftRules.sameEntries(one, List.of(new Entry("iron", 4))), "条目数不同");
        assertFalse(StockKeeperDraftRules.sameEntries(one, List.of()), "清空订单要撤横幅");
        assertTrue(StockKeeperDraftRules.sameEntries(List.of(), List.of()));
    }

    @Test
    void sameEntriesDoesNotDisturbTheDegradedBaseline() {
        // 库存夹取后的订单（数量被压到 2）与夹取后采信的基线同值：横幅必须留着
        List<Entry> afterClamp = List.of(new Entry("iron", 2));
        assertTrue(StockKeeperDraftRules.sameEntries(afterClamp, List.of(new Entry("iron", 2))));
        // 而与夹取前的原始草稿（数量 8）不同——这正是不能拿原始草稿当基线的原因
        assertFalse(StockKeeperDraftRules.sameEntries(afterClamp, List.of(new Entry("iron", 8))));
    }

    @Test
    void inventoryClampIsNotAPlayerEdit() {
        List<Entry> draft = List.of(new Entry("iron", 8), new Entry("zinc", 3));
        // 库存只够 2 个铁、锌管够：Create 把 8 夹成 2，条目与顺序都没动
        assertTrue(StockKeeperDraftRules.isInventoryClamp(draft,
                List.of(new Entry("iron", 2), new Entry("zinc", 3)),
                view -> ((Entry) view).key().equals("iron") ? 2 : StockKeeperDraftRules.MAX_COUNT),
                "数量被库存夹小属于系统改动，横幅必须留着");
        // 锌一个都没有：整条被 removeIf 掉
        assertTrue(StockKeeperDraftRules.isInventoryClamp(draft,
                List.of(new Entry("iron", 2)),
                view -> ((Entry) view).key().equals("iron") ? 2 : 0),
                "可用量为 0 的条目被丢弃也属于夹取");
    }

    @Test
    void realEditsAreNotMistakenForClamping() {
        List<Entry> draft = List.of(new Entry("iron", 8));
        assertFalse(StockKeeperDraftRules.isInventoryClamp(draft,
                List.of(new Entry("iron", 5)), entry -> 2),
                "数量既不是原值也不是夹取上限——是玩家手动改的");
        assertFalse(StockKeeperDraftRules.isInventoryClamp(draft,
                List.of(new Entry("iron", 2), new Entry("zinc", 1)), entry -> 2),
                "夹取只会删条目，不会加条目");
        assertFalse(StockKeeperDraftRules.isInventoryClamp(draft,
                List.of(new Entry("copper", 2)), entry -> 2),
                "换了物品不是夹取");
        assertFalse(StockKeeperDraftRules.isInventoryClamp(draft,
                List.of(new Entry("iron", 2)), entry -> StockKeeperDraftRules.MAX_COUNT),
                "无限库存时 8 不该被夹成 2");
        assertTrue(StockKeeperDraftRules.isInventoryClamp(draft,
                List.of(new Entry("iron", 8)), entry -> StockKeeperDraftRules.MAX_COUNT),
                "库存充足时夹取是恒等变换");
    }

    @Test
    void closeFlushWindowCountsFromMenuCloseAndEnforcesSessionIdentity() {
        long closedAt = 12_000L; // 面板已经打开 10 分钟后才关闭
        assertTrue(StockKeeperDraftRules.canAcceptCloseFlush(
                OVERWORLD, POS, 7, closedAt, OVERWORLD, POS, 7, closedAt),
                "同 tick 关屏补存必须放行");
        assertTrue(StockKeeperDraftRules.canAcceptCloseFlush(
                OVERWORLD, POS, 7, closedAt, OVERWORLD, POS, 7,
                closedAt + StockKeeperDraftRules.CLOSE_FLUSH_TTL_TICKS),
                "关闭后恰好第 40 tick 仍在宽限内");
        assertFalse(StockKeeperDraftRules.canAcceptCloseFlush(
                OVERWORLD, POS, 7, closedAt, OVERWORLD, POS, 7,
                closedAt + StockKeeperDraftRules.CLOSE_FLUSH_TTL_TICKS + 1L),
                "超过关闭后 40 tick 必须拒绝");
        assertFalse(StockKeeperDraftRules.canAcceptCloseFlush(
                OVERWORLD, POS, 7, closedAt, OVERWORLD, POS, 7, closedAt - 1L),
                "时钟倒退必须拒绝");
        assertFalse(StockKeeperDraftRules.canAcceptCloseFlush(
                OVERWORLD, POS, 7, closedAt, OVERWORLD, POS, 8, closedAt + 1L),
                "containerId 不同必须拒绝");
        assertFalse(StockKeeperDraftRules.canAcceptCloseFlush(
                OVERWORLD, POS, 7, closedAt, NETHER, POS, 7, closedAt + 1L),
                "维度不同必须拒绝");
        assertFalse(StockKeeperDraftRules.canAcceptCloseFlush(
                OVERWORLD, POS, 7, closedAt, OVERWORLD, POS.above(), 7, closedAt + 1L),
                "坐标不同必须拒绝");
    }

    /** 只读条目：规则层不认 Create 的 {@code BigItemStack}。 */
    private record Entry(String key, int count) implements StockKeeperDraftRules.EntryView {

        @Override
        public int draftCount() {
            return count;
        }

        @Override
        public boolean sameDraftItem(StockKeeperDraftRules.EntryView other) {
            return other instanceof Entry entry && key.equals(entry.key);
        }
    }
}
