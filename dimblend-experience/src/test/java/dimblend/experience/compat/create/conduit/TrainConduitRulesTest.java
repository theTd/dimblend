package dimblend.experience.compat.create.conduit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.junit.jupiter.api.Test;

/**
 * 车载潮涌核心的纯规则：框架/内部的格数几何、状态机优先级、水费与周期常量、同步键。
 *
 * <p>只碰不依赖世界的部分（{@link TrainConduitRules#resolve} 与两套偏移表）；世界相关
 * 路径（扫描/扣水/效果）由 {@code TrainConduitGameTests} 在 GameTest 里跑。</p>
 */
class TrainConduitRulesTest {

    @Test
    void frameGeometryMatchesVanillaSixBySixRing() {
        List<BlockPos> frame = TrainConduitRules.FRAME_OFFSETS;
        assertEquals(42, frame.size(), "原版门槛是 42 格（6×6 环带，不含角点与轴线）");
        assertEquals(TrainConduitRules.FRAME_COUNT, frame.size());

        Set<BlockPos> unique = new HashSet<>(frame);
        assertEquals(42, unique.size(), "42 格不能有重复偏移（重复会让 countFrames 双算）");

        // 原版 42 = 三个「5×5 环」的周长（16×3）减去 6 个被两个面重复计入的轴线端点。
        // 所以下面这几个点的归属容易写错，逐个钉死。
        assertTrue(unique.contains(new BlockPos(2, 0, 0)), "(2,0,0) 是 y=0 环的角，在框架上");
        assertTrue(unique.contains(new BlockPos(0, 0, 2)), "(0,0,2) 是 x=0 环的角，在框架上");
        assertTrue(unique.contains(new BlockPos(2, 2, 0)), "(2,2,0) 是 5×5 环的边中点，在框架上（不是角点）");
        assertTrue(unique.contains(new BlockPos(2, 1, 0)), "环边上的中间格也在框架上");
        assertFalse(unique.contains(new BlockPos(1, 0, 0)),
                "(1,0,0) 是轴线上的洞内格，不在框架上——框架是三个环的周长，不是实心壳");
        assertFalse(unique.contains(new BlockPos(2, 2, 2)), "12 个立方体角点不在框架上");
        assertFalse(unique.contains(new BlockPos(0, 0, 0)), "核心自身不是框架");
        assertFalse(unique.contains(new BlockPos(0, -1, 0)), "正下方一格属于内部（分液池的位置）");
        assertFalse(unique.contains(new BlockPos(2, 1, 1)), "轴向棱中点不在任何环的周长上");
    }

    @Test
    void interiorGeometryIsThreeByThreeMinusCore() {
        List<BlockPos> interior = TrainConduitRules.INTERIOR_OFFSETS;
        assertEquals(26, interior.size(), "3×3×3 去掉核心自身 = 26");
        assertEquals(TrainConduitRules.INTERIOR_COUNT, interior.size());

        Set<BlockPos> unique = new HashSet<>(interior);
        assertEquals(26, unique.size());
        assertTrue(unique.contains(new BlockPos(0, -1, 0)), "分液池正下方必须在内部白名单检查范围内");
        assertTrue(unique.contains(new BlockPos(1, 1, 1)), "角点属于内部");
        assertFalse(unique.contains(new BlockPos(0, 0, 0)));
    }

    @Test
    void frameAndInteriorAreDisjoint() {
        Set<BlockPos> overlap = new HashSet<>(TrainConduitRules.FRAME_OFFSETS);
        overlap.retainAll(new HashSet<>(TrainConduitRules.INTERIOR_OFFSETS));
        assertTrue(overlap.isEmpty(), "框架与内部不能有交集：overlap=" + overlap);
    }

    @Test
    void statusPriorityIsFrameThenDrainThenObstructedThenWater() {
        assertSame(TrainConduitStatus.NO_FRAME, TrainConduitRules.resolve(41, true, false, 0));
        assertSame(TrainConduitStatus.NO_FRAME, TrainConduitRules.resolve(0, false, true, 500));
        assertSame(TrainConduitStatus.NO_DRAIN, TrainConduitRules.resolve(42, true, false, 0),
                "框架满但没有分液池：必须先报缺池子，内圈被挡也得等池子装上再说");
        assertSame(TrainConduitStatus.NO_DRAIN, TrainConduitRules.resolve(42, true, false, 100_000),
                "池子缺失压过一切后续条件（内圈、水位都不该先报）");
        assertSame(TrainConduitStatus.NO_DRAIN, TrainConduitRules.resolve(42, false, false, 0),
                "没分液池就说缺水会误导（先修池子）");
        assertSame(TrainConduitStatus.OBSTRUCTED, TrainConduitRules.resolve(42, true, true, 100),
                "池子装好了才轮到内圈遮挡（水够也要先清障碍）");
        assertSame(TrainConduitStatus.OBSTRUCTED, TrainConduitRules.resolve(42, true, true, 0),
                "内圈遮挡压过缺水：先报能看见的那一项");
        assertSame(TrainConduitStatus.NO_WATER, TrainConduitRules.resolve(42, false, true, 9),
                "9 mB 不够一次 10 mB 的整付");
        assertSame(TrainConduitStatus.ACTIVE, TrainConduitRules.resolve(42, false, true, 10),
                "刚好 10 mB 就能激活（整付不拆零）");
        assertSame(TrainConduitStatus.ACTIVE, TrainConduitRules.resolve(42, false, true, 100_000));
    }

    @Test
    void waterContractConstants() {
        assertEquals(10, TrainConduitRules.WATER_COST_MB);
        assertEquals(20, TrainConduitRules.WATER_PERIOD_TICKS, "续费 1 秒一次，与原版 40 tick 的增益刷新错开");
        assertEquals(40, TrainConduitRules.EFFECT_PERIOD_TICKS);
        assertEquals(260, TrainConduitRules.EFFECT_DURATION_TICKS, "与原版 CONDUIT_POWER 时长一致");
        assertTrue(TrainConduitRules.EFFECT_DURATION_TICKS > TrainConduitRules.EFFECT_PERIOD_TICKS,
                "效果必须比刷新周期长，否则掉水时会闪断");
    }

    @Test
    void statusOrdinalsAreStableForSync() {
        // 这一段钉的是「同步编码」，不是判定优先级：resolve 的顺序已改成
        // NO_FRAME → NO_DRAIN → OBSTRUCTED → NO_WATER，而常量声明顺序必须保持原样。
        TrainConduitStatus[] values = TrainConduitStatus.values();
        assertEquals(5, values.length);
        assertEquals(TrainConduitStatus.NO_FRAME, values[0]);
        assertEquals(TrainConduitStatus.OBSTRUCTED, values[1]);
        assertEquals(TrainConduitStatus.NO_DRAIN, values[2]);
        assertEquals(TrainConduitStatus.NO_WATER, values[3]);
        assertEquals(TrainConduitStatus.ACTIVE, values[4]);
        for (TrainConduitStatus status : values) {
            assertSame(status, TrainConduitStatus.fromOrdinal(status.ordinal()),
                    "ordinal 是 getUpdateTag 的传输编码，顺序不许乱动");
        }
        assertSame(TrainConduitStatus.NO_FRAME, TrainConduitStatus.fromOrdinal(-1), "越界必须回落到 NO_FRAME");
        assertSame(TrainConduitStatus.NO_FRAME, TrainConduitStatus.fromOrdinal(99), "越界必须回落到 NO_FRAME");
    }

    @Test
    void goggleLinesCarryTranslationKeysAndStatusColor() {
        List<Component> lines = TrainConduitStatus.ACTIVE.goggleLines(true);
        assertFalse(lines.isEmpty());
        List<String> firstKeys = collectTranslationKeys(lines.get(0));
        assertTrue(firstKeys.contains("hud.dimblend_experience.conduit.header"),
                "第一行是标题键，实际键=" + firstKeys);
        List<Component> needFrame = TrainConduitStatus.NO_FRAME.goggleLines(false);
        List<String> needFrameKeys = new ArrayList<>();
        for (Component line : needFrame) {
            needFrameKeys.addAll(collectTranslationKeys(line));
        }
        assertTrue(needFrameKeys.contains("hud.dimblend_experience.conduit.need_full_frame"),
                "缺框架必须给可操作提示，实际键=" + needFrameKeys);
    }

    /**
     * 递归收集组件树里的翻译键，不解引用任何翻译文本。
     *
     * <p>单元测试没有 bootstrap，{@code Component#getString()} 会去初始化
     * {@code net.minecraft.locale.Language} 并直接 NPE；这里只比对
     * {@link TranslatableContents#getKey() 键名}，标题行本身是 literal + 兄弟组件，
     * 所以必须同时下钻 {@link Component#getSiblings()}。</p>
     */
    private static List<String> collectTranslationKeys(Component component) {
        List<String> keys = new ArrayList<>();
        collectTranslationKeys(component, keys);
        return keys;
    }

    private static void collectTranslationKeys(Component component, List<String> keys) {
        if (component.getContents() instanceof TranslatableContents translatable) {
            keys.add(translatable.getKey());
        }
        for (Component sibling : component.getSiblings()) {
            collectTranslationKeys(sibling, keys);
        }
    }

    @Test
    void syncTagKeysAreNamespaced() {
        assertEquals("dimblend_experience:train_conduit", TrainConduitRules.SYNC_TAG);
        assertEquals("status", TrainConduitRules.TAG_STATUS);
        assertEquals("active", TrainConduitRules.TAG_ACTIVE);
        assertEquals("hunting", TrainConduitRules.TAG_HUNTING);
    }
}
