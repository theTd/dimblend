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
    void clampEntriesKeepsSchematicOrdersBeyondTheNineVisibleSlots() {
        List<Entry> twelve = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            twelve.add(new Entry("item" + i, 1));
        }
        List<Entry> kept = StockKeeperDraftRules.clampEntries(twelve);
        assertEquals(12, kept.size(), "蓝图/剪贴板自动填充超过 9 条时绝不能截断");
        assertEquals("item0", kept.get(0).key);
        assertEquals("item11", kept.get(11).key);

        List<Entry> many = new ArrayList<>();
        for (int i = 0; i < 300; i++) {
            many.add(new Entry("item" + i, 1));
        }
        List<Entry> keptMany = StockKeeperDraftRules.clampEntries(many);
        assertEquals(300, keptMany.size(), "300 条蓝图原料（超过旧 256 上限）也必须完整保留，零截断");
        assertEquals("item299", keptMany.get(299).key);
        assertEquals(4096, StockKeeperDraftRules.MAX_ENTRIES);

        List<Entry> oversized = new ArrayList<>();
        for (int i = 0; i < StockKeeperDraftRules.MAX_ENTRIES + 1; i++) {
            oversized.add(new Entry("item" + i, 1));
        }
        List<Entry> capped = StockKeeperDraftRules.clampEntries(oversized);
        assertEquals(StockKeeperDraftRules.MAX_ENTRIES, capped.size(), "只有宽松防畸形上限才截断");

        assertEquals(List.of(), StockKeeperDraftRules.clampEntries(List.of()));
        assertEquals(List.of(), StockKeeperDraftRules.clampEntries(null));
    }

    @Test
    void incomingSyncNeverOverwritesLivePlayerEdits() {
        assertFalse(StockKeeperDraftRules.shouldApplyIncomingSync(true, true, false),
                "玩家已手改时迟到回包不得覆盖实时订单");
        assertFalse(StockKeeperDraftRules.shouldApplyIncomingSync(true, false, true),
                "玩家已手改时即使缓存为空也不走自动填充分支");
        assertTrue(StockKeeperDraftRules.shouldApplyIncomingSync(false, true, false),
                "玩家未改且缓存非空时按缓存恢复");
        assertFalse(StockKeeperDraftRules.shouldApplyIncomingSync(false, false, true),
                "无缓存时保留 Create 自动填充");
        assertFalse(StockKeeperDraftRules.shouldApplyIncomingSync(false, true, true),
                "空缓存不得清空自动填充");
        assertFalse(StockKeeperDraftRules.shouldApplyIncomingSync(false, false, false));
    }

    @Test
    void closeFlushCoversEditsMadeBeforeSyncArrives() {
        assertTrue(StockKeeperDraftRules.shouldFlushOnClose(true, false), "保存已放行时正常补存");
        assertTrue(StockKeeperDraftRules.shouldFlushOnClose(false, true),
                "同步回包未到但玩家已编辑（saveEnabled 仍为 false）关屏也必须补存");
        assertTrue(StockKeeperDraftRules.shouldFlushOnClose(true, true));
        assertFalse(StockKeeperDraftRules.shouldFlushOnClose(false, false), "既未放行也未编辑时不发包");
    }

    @Test
    void schematicAutoFillSuppressedAfterUserEditOrCachedRestore() {
        assertTrue(StockKeeperDraftRules.shouldSuppressSchematicAutoFill(false, true),
                "异步回包未到但玩家已手改，图纸自动填充不得清空重填实时订单");
        assertTrue(StockKeeperDraftRules.shouldSuppressSchematicAutoFill(true, false),
                "已恢复缓存草稿时必须屏蔽图纸自动填充");
        assertTrue(StockKeeperDraftRules.shouldSuppressSchematicAutoFill(true, true));
        assertFalse(StockKeeperDraftRules.shouldSuppressSchematicAutoFill(false, false),
                "首次打开且玩家未编辑时保留 Create 正常图纸自动填充");
        assertFalse(StockKeeperDraftRules.shouldApplyIncomingSync(true, true, false),
                "手改后迟到回包不得覆盖实时订单");
    }

    @Test
    void closeFlushSendsEmptyEditWhenServerStateUnconfirmed() {
        assertTrue(StockKeeperDraftRules.shouldSendCloseFlush(false, true, false, true),
                "服务端状态未确认时，编辑后删空且与初始空基线相同也必须发包清掉服务端旧草稿");
        assertFalse(StockKeeperDraftRules.shouldSendCloseFlush(true, true, true, true),
                "服务端状态已确认且与上次保存一致时不发冗余包");
        assertTrue(StockKeeperDraftRules.shouldSendCloseFlush(true, false, true, false),
                "服务端状态已确认但订单与基线不同时照常补存");
        assertFalse(StockKeeperDraftRules.shouldSendCloseFlush(false, false, false, false),
                "既未放行也未编辑时关屏不发包");
    }

    @Test
    void truncationNoticeDetectsCountsBeyondLimit() {
        assertFalse(StockKeeperDraftRules.wasTruncated(0, 0));
        assertFalse(StockKeeperDraftRules.wasTruncated(300, 0), "300 条蓝图不再截断");
        assertFalse(StockKeeperDraftRules.wasTruncated(
                StockKeeperDraftRules.MAX_ENTRIES, StockKeeperDraftRules.MAX_ENTRIES));
        assertEquals(4096, StockKeeperDraftRules.MAX_ENTRIES);
        assertTrue(StockKeeperDraftRules.wasTruncated(StockKeeperDraftRules.MAX_ENTRIES + 1, 0),
                "订货条目超限必须提示玩家");
        assertTrue(StockKeeperDraftRules.wasTruncated(0, StockKeeperDraftRules.MAX_ENTRIES + 1),
                "配方条目超限同样必须提示");
    }

    @Test
    void cachedDraftOverridesSchematicAutoFillOnlyWhenNonEmpty() {
        assertTrue(StockKeeperDraftRules.cachedDraftOverridesAutoFill(true, false),
                "同管理员有非空缓存时必须清空剪贴板自动填充并恢复缓存");
        assertFalse(StockKeeperDraftRules.cachedDraftOverridesAutoFill(false, true),
                "没有缓存时必须保留 Create 的剪贴板自动填充");
        assertFalse(StockKeeperDraftRules.cachedDraftOverridesAutoFill(true, true),
                "空草稿不得清空剪贴板自动填充");
        assertFalse(StockKeeperDraftRules.cachedDraftOverridesAutoFill(false, false),
                "没有缓存回包时不得恢复任何东西");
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

    @Test
    void requestMenuIdentityRequiresKnownImplementationAndExactRequestType() {
        Object requestType = new Object();
        Object categoryType = new Object();
        assertTrue(StockKeeperDraftRules.isRequestMenu(true, requestType, requestType),
                "已知请求/分类实现类 + STOCK_KEEPER_REQUEST 类型必须放行");
        assertFalse(StockKeeperDraftRules.isRequestMenu(true, categoryType, requestType),
                "STOCK_KEEPER_CATEGORY 分类编辑面板必须排除");
        assertFalse(StockKeeperDraftRules.isRequestMenu(true, null, requestType),
                "空 MenuType 不得放行");
        assertFalse(StockKeeperDraftRules.isRequestMenu(false, requestType, requestType),
                "未知菜单实现即使类型碰巧相同也必须拒绝");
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
