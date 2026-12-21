package dimblend.experience.client.advancement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.experience.advancement.guide.GuideAdvancementData;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * 成就界面「未读卡片导览」纯逻辑单测：
 * <ul>
 *   <li>会话生命周期（快照 / 过滤 / 去重 / 重置）；</li>
 *   <li>自动定时巡览：每 {@code TOUR_DWELL_MS = 2500ms} 自动推进一张，播完最后一张即停并停在最后一张；</li>
 *   <li>用户交互立即停（{@code stopTour()}）且保留待确认高亮；</li>
 *   <li>悬停确认高亮：{@code unseenHighlights} 跨界面保留、仅 {@code !tourActive} 时悬停才清除、登出才清空；</li>
 *   <li>居中滚动、呼吸 alpha、只读巡览徽标布局、打开闸门、迟到 widget 重试。</li>
 * </ul>
 */
class GuideAdvancementFocusTest {

    private static final ResourceLocation CARD_NEWEST = card("survival/ice_making");
    private static final ResourceLocation CARD_MID = card("train/vehicle_armor");
    private static final ResourceLocation CARD_OLDEST = card("regions/coal_surface");
    private static final ResourceLocation CARD_EXTRA = card("power/heat_generator");
    private static final ResourceLocation NOT_GUIDE = ResourceLocation.fromNamespaceAndPath(
            "dimblend_experience", "dbl/scatter_0");
    private static final ResourceLocation GUIDE_ROOT = card("survival/root");

    private static final long T0 = 10_000L;
    private static final long DWELL = GuideAdvancementFocusState.TOUR_DWELL_MS;

    @AfterEach
    void tearDown() {
        // onLogout 才清空 unseenHighlights；每个用例后彻底复位，避免高亮集合跨用例泄漏。
        GuideAdvancementFocusState.onLogout();
        GuideUnreadOpenGate.reset();
    }

    private static ResourceLocation card(String path) {
        return ResourceLocation.fromNamespaceAndPath("dimblend_experience", "guide/" + path);
    }

    // ---- GuideAdvancementFocusState：会话生命周期 -------------------------------------

    @Test
    void beginSessionKeepsNewestFirstOrderAndFiltersNonGuideEntries() {
        GuideAdvancementFocusState.beginSession(Arrays.asList(
                CARD_NEWEST, NOT_GUIDE, CARD_MID, CARD_NEWEST, GUIDE_ROOT, CARD_OLDEST, null), T0);

        assertTrue(GuideAdvancementFocusState.isActive());
        assertEquals(List.of(CARD_NEWEST, CARD_MID, CARD_OLDEST), GuideAdvancementFocusState.cards());
        assertEquals(3, GuideAdvancementFocusState.count());
        assertEquals(0, GuideAdvancementFocusState.index());
        assertEquals(1, GuideAdvancementFocusState.position());
        assertSame(CARD_NEWEST, GuideAdvancementFocusState.current());
        assertTrue(GuideAdvancementFocusState.contains(CARD_NEWEST));
        assertTrue(GuideAdvancementFocusState.contains(CARD_OLDEST));
        assertFalse(GuideAdvancementFocusState.contains(NOT_GUIDE));
        assertFalse(GuideAdvancementFocusState.contains(GUIDE_ROOT));
        assertFalse(GuideAdvancementFocusState.contains(null));

        // N >= 2：从第 0 张（最新）开始自动巡览；当前卡片画明亮金框。
        assertTrue(GuideAdvancementFocusState.isTourActive());
        assertTrue(GuideAdvancementFocusState.showTourBadge());
        assertTrue(GuideAdvancementFocusState.isCurrent(CARD_NEWEST));
        assertFalse(GuideAdvancementFocusState.isCurrent(CARD_MID));
        assertFalse(GuideAdvancementFocusState.isCurrent(null));

        // 本批全部卡片进入待悬停确认集合（过滤掉的非指南条目不得混入）。
        assertEquals(3, GuideAdvancementFocusState.unseenHighlightCount());
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST));
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_MID));
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_OLDEST));
        assertFalse(GuideAdvancementFocusState.isAwaitingHover(NOT_GUIDE));
        assertFalse(GuideAdvancementFocusState.isAwaitingHover(GUIDE_ROOT));
        assertFalse(GuideAdvancementFocusState.isAwaitingHover(null));
    }

    @Test
    void emptyOrAllInvalidSessionFallsBackToInactive() {
        for (List<ResourceLocation> input : Arrays.<List<ResourceLocation>>asList(
                null, List.of(), List.of(NOT_GUIDE, GUIDE_ROOT))) {
            GuideAdvancementFocusState.beginSession(input, T0);
            assertFalse(GuideAdvancementFocusState.isActive());
            assertTrue(GuideAdvancementFocusState.cards().isEmpty());
            assertEquals(0, GuideAdvancementFocusState.count());
            assertEquals(0, GuideAdvancementFocusState.index());
            assertEquals(0, GuideAdvancementFocusState.position());
            assertNull(GuideAdvancementFocusState.current());
            assertFalse(GuideAdvancementFocusState.isTourActive());
            assertFalse(GuideAdvancementFocusState.showTourBadge());
            assertNull(GuideAdvancementFocusState.tickTour(T0 + 10 * DWELL));
            assertFalse(GuideAdvancementFocusState.acknowledgeHover(CARD_NEWEST));
            assertEquals(0, GuideAdvancementFocusState.unseenHighlightCount());
        }
    }

    @Test
    void beginSessionRestartsFromFirstCardAndIsolatesSessionFromPendingHighlights() {
        GuideAdvancementFocusState.beginSession(List.of(CARD_NEWEST, CARD_MID), T0);
        assertSame(CARD_MID, GuideAdvancementFocusState.tickTour(T0 + DWELL));
        assertEquals(1, GuideAdvancementFocusState.index());

        // 再次打开（新会话，尚未悬停确认任何卡片）：从第 0 张重新开始计时，旧的待确认高亮继续保留。
        GuideAdvancementFocusState.beginSession(List.of(CARD_OLDEST, CARD_EXTRA), T0 + 5000L);
        assertEquals(0, GuideAdvancementFocusState.index());
        assertSame(CARD_OLDEST, GuideAdvancementFocusState.current());
        assertTrue(GuideAdvancementFocusState.isTourActive());
        assertNull(GuideAdvancementFocusState.tickTour(T0 + 5000L + DWELL - 1));
        assertSame(CARD_EXTRA, GuideAdvancementFocusState.tickTour(T0 + 5000L + DWELL));
        assertEquals(4, GuideAdvancementFocusState.unseenHighlightCount());
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST));
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_MID));
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_OLDEST));
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_EXTRA));
        assertFalse(GuideAdvancementFocusState.contains(CARD_NEWEST), "旧会话卡片不再属于当前会话");
    }

    // ---- 自动定时巡览（2.5 秒一张） ---------------------------------------------------

    @Test
    void autoTourAdvancesEveryTwoAndAHalfSecondsAndEndsOnLastCard() {
        assertEquals(2500L, GuideAdvancementFocusState.TOUR_DWELL_MS, "自动巡览停留时长必须是 2.5 秒");
        GuideAdvancementFocusState.beginSession(List.of(CARD_NEWEST, CARD_MID, CARD_OLDEST), T0);
        assertTrue(GuideAdvancementFocusState.isTourActive());
        assertTrue(GuideAdvancementFocusState.showTourBadge());
        assertSame(CARD_NEWEST, GuideAdvancementFocusState.current());

        // 未满 2.5 秒：不推进。
        assertNull(GuideAdvancementFocusState.tickTour(T0));
        assertNull(GuideAdvancementFocusState.tickTour(T0 + 1000L));
        assertNull(GuideAdvancementFocusState.tickTour(T0 + DWELL - 1));
        assertEquals(0, GuideAdvancementFocusState.index());
        assertSame(CARD_NEWEST, GuideAdvancementFocusState.current());
        assertTrue(GuideAdvancementFocusState.isCurrent(CARD_NEWEST));
        assertEquals(1, GuideAdvancementFocusState.position());

        // t0 + 2500：推进到第 2 张，返回新卡片 id。
        assertSame(CARD_MID, GuideAdvancementFocusState.tickTour(T0 + DWELL));
        assertEquals(1, GuideAdvancementFocusState.index());
        assertEquals(2, GuideAdvancementFocusState.position());
        assertSame(CARD_MID, GuideAdvancementFocusState.current());
        assertTrue(GuideAdvancementFocusState.isTourActive());
        assertTrue(GuideAdvancementFocusState.showTourBadge());
        assertTrue(GuideAdvancementFocusState.isCurrent(CARD_MID));
        assertFalse(GuideAdvancementFocusState.isCurrent(CARD_NEWEST));

        // 同一时刻重复 tick 不连跳；从推进时刻重新计 2.5 秒。
        assertNull(GuideAdvancementFocusState.tickTour(T0 + DWELL));
        assertNull(GuideAdvancementFocusState.tickTour(T0 + 2 * DWELL - 1));
        assertSame(CARD_OLDEST, GuideAdvancementFocusState.tickTour(T0 + 2 * DWELL));
        assertEquals(2, GuideAdvancementFocusState.index());
        assertEquals(3, GuideAdvancementFocusState.position());

        // 最后一张停留满 2.5 秒：播放完成，停在最后一张，不循环。
        assertTrue(GuideAdvancementFocusState.isTourActive());
        assertNull(GuideAdvancementFocusState.tickTour(T0 + 3 * DWELL - 1));
        assertTrue(GuideAdvancementFocusState.isTourActive());
        assertNull(GuideAdvancementFocusState.tickTour(T0 + 3 * DWELL));
        assertFalse(GuideAdvancementFocusState.isTourActive(), "播完最后一张必须自动结束巡览");
        assertFalse(GuideAdvancementFocusState.showTourBadge(), "播放完成后自动巡览徽标消失");
        assertEquals(2, GuideAdvancementFocusState.index());
        assertSame(CARD_OLDEST, GuideAdvancementFocusState.current());
        assertFalse(GuideAdvancementFocusState.isCurrent(CARD_OLDEST), "播放完成后不再有“巡览当前卡”金框");
        assertNull(GuideAdvancementFocusState.tickTour(T0 + 100 * DWELL), "结束后不再推进");
        assertEquals(2, GuideAdvancementFocusState.index());

        // 三张卡片都播过，全部仍在待悬停确认集合里。
        assertEquals(3, GuideAdvancementFocusState.unseenHighlightCount());
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST));
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_MID));
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_OLDEST));
    }

    @Test
    void singleUnlockCentersImmediatelyWithoutTourAndStaysHighlightedUntilHovered() {
        GuideAdvancementFocusState.beginSession(List.of(CARD_NEWEST), T0);

        assertTrue(GuideAdvancementFocusState.isActive());
        assertEquals(1, GuideAdvancementFocusState.count());
        assertEquals(0, GuideAdvancementFocusState.index());
        assertEquals(1, GuideAdvancementFocusState.position());
        assertSame(CARD_NEWEST, GuideAdvancementFocusState.current());
        // N == 1：首帧直接聚焦居中第 0 张，不进入自动巡览、不显示巡览徽标。
        assertFalse(GuideAdvancementFocusState.isTourActive());
        assertFalse(GuideAdvancementFocusState.showTourBadge());
        assertNull(GuideAdvancementFocusState.tickTour(T0 + 10 * DWELL));
        assertSame(CARD_NEWEST, GuideAdvancementFocusState.current());
        assertFalse(GuideAdvancementFocusState.isCurrent(CARD_NEWEST));

        // 单卡同样进入待悬停确认高亮，悬停后消失。
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST));
        assertTrue(GuideAdvancementFocusState.acknowledgeHover(CARD_NEWEST));
        assertFalse(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST));
        assertEquals(0, GuideAdvancementFocusState.unseenHighlightCount());
        // 会话仍在（卡片仍居中），只是高亮消失。
        assertTrue(GuideAdvancementFocusState.isActive());
        assertSame(CARD_NEWEST, GuideAdvancementFocusState.current());
    }

    // ---- 用户交互立即停 + 悬停确认高亮 ------------------------------------------------

    @Test
    void hoverDuringActiveTourNeverClearsHighlights() {
        GuideAdvancementFocusState.beginSession(List.of(CARD_NEWEST, CARD_MID, CARD_OLDEST), T0);
        assertTrue(GuideAdvancementFocusState.isTourActive());

        // 自动巡览进行中：即使鼠标正停在卡片上（drawHover 被调用），也不确认。
        assertFalse(GuideAdvancementFocusState.acknowledgeHover(CARD_NEWEST));
        assertFalse(GuideAdvancementFocusState.acknowledgeHover(CARD_MID));
        assertFalse(GuideAdvancementFocusState.acknowledgeHover(CARD_OLDEST));
        assertEquals(3, GuideAdvancementFocusState.unseenHighlightCount());

        // 推进到第 2 张后仍在巡览中：依旧不确认。
        GuideAdvancementFocusState.tickTour(T0 + DWELL);
        assertTrue(GuideAdvancementFocusState.isTourActive());
        assertFalse(GuideAdvancementFocusState.acknowledgeHover(CARD_MID));
        assertEquals(3, GuideAdvancementFocusState.unseenHighlightCount());
    }

    @Test
    void hoverAfterPlaybackClearsOnlyTheHoveredCard() {
        GuideAdvancementFocusState.beginSession(List.of(CARD_NEWEST, CARD_MID, CARD_OLDEST), T0);
        GuideAdvancementFocusState.tickTour(T0 + DWELL);
        GuideAdvancementFocusState.tickTour(T0 + 2 * DWELL);
        GuideAdvancementFocusState.tickTour(T0 + 3 * DWELL);
        assertFalse(GuideAdvancementFocusState.isTourActive());

        // 悬停确认第 2 张：只清它自己，其余两张继续高亮。
        assertTrue(GuideAdvancementFocusState.acknowledgeHover(CARD_MID));
        assertFalse(GuideAdvancementFocusState.isAwaitingHover(CARD_MID));
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST));
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_OLDEST));
        assertEquals(2, GuideAdvancementFocusState.unseenHighlightCount());

        // 重复悬停 / 空 id / 不在集合里的卡片：返回 false，不影响其余高亮。
        assertFalse(GuideAdvancementFocusState.acknowledgeHover(CARD_MID));
        assertFalse(GuideAdvancementFocusState.acknowledgeHover(null));
        assertFalse(GuideAdvancementFocusState.acknowledgeHover(CARD_EXTRA));
        assertEquals(2, GuideAdvancementFocusState.unseenHighlightCount());

        assertTrue(GuideAdvancementFocusState.acknowledgeHover(CARD_NEWEST));
        assertTrue(GuideAdvancementFocusState.acknowledgeHover(CARD_OLDEST));
        assertFalse(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST));
        assertFalse(GuideAdvancementFocusState.isAwaitingHover(CARD_OLDEST));
        assertEquals(0, GuideAdvancementFocusState.unseenHighlightCount());
        assertFalse(GuideAdvancementFocusState.acknowledgeHover(CARD_NEWEST));
    }

    @Test
    void stopTourFreezesCurrentIndexAndAllowsHoverConfirmationImmediately() {
        GuideAdvancementFocusState.beginSession(List.of(CARD_NEWEST, CARD_MID, CARD_OLDEST), T0);
        assertSame(CARD_MID, GuideAdvancementFocusState.tickTour(T0 + DWELL));

        // 玩家手动点页签 / 拖动 / 滚轮：立即停止自动巡览。
        GuideAdvancementFocusState.stopTour();
        assertFalse(GuideAdvancementFocusState.isTourActive());
        assertFalse(GuideAdvancementFocusState.showTourBadge());
        assertFalse(GuideAdvancementFocusState.isCurrent(CARD_MID));

        // 时间再久也不推进，停在被打断时正在看的那张。
        assertNull(GuideAdvancementFocusState.tickTour(T0 + 100 * DWELL));
        assertEquals(1, GuideAdvancementFocusState.index());
        assertSame(CARD_MID, GuideAdvancementFocusState.current());

        // 停掉巡览不清除任何高亮；之后鼠标悬停立即按真实悬停确认（只清被悬停的那张）。
        assertEquals(3, GuideAdvancementFocusState.unseenHighlightCount());
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST));
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_MID));
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_OLDEST));
        assertTrue(GuideAdvancementFocusState.acknowledgeHover(CARD_MID));
        assertFalse(GuideAdvancementFocusState.isAwaitingHover(CARD_MID));
        assertEquals(2, GuideAdvancementFocusState.unseenHighlightCount());

        // stopTour 幂等。
        GuideAdvancementFocusState.stopTour();
        assertFalse(GuideAdvancementFocusState.isTourActive());
        assertEquals(2, GuideAdvancementFocusState.unseenHighlightCount());
    }

    @Test
    void unseenHighlightsSurviveScreenCloseAndClearOnlyOnLogout() {
        GuideAdvancementFocusState.beginSession(List.of(CARD_NEWEST, CARD_MID), T0);
        GuideAdvancementFocusState.tickTour(T0 + DWELL);
        GuideAdvancementFocusState.tickTour(T0 + 2 * DWELL);
        assertFalse(GuideAdvancementFocusState.isTourActive());
        assertTrue(GuideAdvancementFocusState.acknowledgeHover(CARD_NEWEST), "先悬停确认一张");

        // 界面关闭（removed）：停掉巡览、结束会话，但未悬停确认的卡片高亮保留。
        GuideAdvancementFocusState.endSession();
        assertFalse(GuideAdvancementFocusState.isActive());
        assertFalse(GuideAdvancementFocusState.isTourActive());
        assertFalse(GuideAdvancementFocusState.showTourBadge());
        assertNull(GuideAdvancementFocusState.current());
        assertEquals(0, GuideAdvancementFocusState.count());
        assertEquals(0, GuideAdvancementFocusState.position());
        assertFalse(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST), "已悬停确认的不能复活");
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_MID), "未悬停确认的卡片重开界面后仍高亮");

        // 重开界面（新会话）：旧的未确认高亮 + 新卡片都在；已确认的仍不在。
        GuideAdvancementFocusState.beginSession(List.of(CARD_EXTRA), T0 + 9000L);
        assertFalse(GuideAdvancementFocusState.isTourActive(), "新会话只有 1 张，不自动巡览");
        assertEquals(2, GuideAdvancementFocusState.unseenHighlightCount());
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_MID));
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_EXTRA));
        assertFalse(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST));

        // 未悬停确认前关闭界面多次也不丢。
        GuideAdvancementFocusState.endSession();
        assertEquals(2, GuideAdvancementFocusState.unseenHighlightCount());

        // 只有登出才整体清空。
        GuideAdvancementFocusState.onLogout();
        assertEquals(0, GuideAdvancementFocusState.unseenHighlightCount());
        assertFalse(GuideAdvancementFocusState.isAwaitingHover(CARD_MID));
        assertFalse(GuideAdvancementFocusState.isAwaitingHover(CARD_EXTRA));
        assertFalse(GuideAdvancementFocusState.isActive());
        assertNull(GuideAdvancementFocusState.current());
    }

    @Test
    void endSessionDuringTourStopsTourAndPreservesAllUnseenHighlights() {
        GuideAdvancementFocusState.beginSession(List.of(CARD_NEWEST, CARD_MID, CARD_OLDEST), T0);
        assertTrue(GuideAdvancementFocusState.isTourActive());

        GuideAdvancementFocusState.endSession();
        assertFalse(GuideAdvancementFocusState.isActive());
        assertFalse(GuideAdvancementFocusState.isTourActive());
        assertNull(GuideAdvancementFocusState.tickTour(T0 + 100 * DWELL));
        assertEquals(3, GuideAdvancementFocusState.unseenHighlightCount());
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST));
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_MID));
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_OLDEST));
    }

    // ---- GuideAdvancementFocusMath.centeredScroll / scroll ---------------------------

    @Test
    void centeredScrollPutsTheWidgetCenterAtViewportCenter() {
        // 视口 234x113 中心 = (117, 56)；widget 中心偏移 = (16, 13)。
        // widgetX=200 -> targetX = 117 - 216 = -99；widgetY=50 -> targetY = 56 - 63 = -7。
        GuideAdvancementFocusMath.Scroll scroll = GuideAdvancementFocusMath.centeredScroll(
                200, 50, 0, 600, 0, 300);
        assertEquals(-99.0D, scroll.x(), 1e-9D);
        assertEquals(-7.0D, scroll.y(), 1e-9D);
        assertEquals(117.0D, 200 + GuideAdvancementFocusMath.WIDGET_CENTER_X + scroll.x(), 1e-9D);
        assertEquals(56.0D, 50 + GuideAdvancementFocusMath.WIDGET_CENTER_Y + scroll.y(), 1e-9D);
    }

    @Test
    void centeredScrollAllowsPositiveScrollForFirstColumnAndLastColumnCards() {
        // 第 0 列（widgetX=0，中心 16）：需要正滚动 +101，绝不能被原版边界 [-(600-234), 0] 钳回 0。
        GuideAdvancementFocusMath.Scroll first = GuideAdvancementFocusMath.centeredScroll(0, 0, 0, 600, 0, 300);
        assertEquals(101.0D, first.x(), 1e-9D);
        assertEquals(43.0D, first.y(), 1e-9D);
        assertEquals(117.0D, 0 + GuideAdvancementFocusMath.WIDGET_CENTER_X + first.x(), 1e-9D);
        assertEquals(56.0D, 0 + GuideAdvancementFocusMath.WIDGET_CENTER_Y + first.y(), 1e-9D);

        // 末列（widgetX=600-28=572）：负滚动 -(572+16-117) = -471，仍在聚焦范围 [117-maxX, 117-minX] 内。
        GuideAdvancementFocusMath.Scroll last = GuideAdvancementFocusMath.centeredScroll(572, 400, 0, 600, 0, 430);
        assertEquals(-471.0D, last.x(), 1e-9D);
        assertEquals(56.0D - 413.0D, last.y(), 1e-9D);
        assertEquals(117.0D, 572 + GuideAdvancementFocusMath.WIDGET_CENTER_X + last.x(), 1e-9D);
        assertEquals(56.0D, 400 + GuideAdvancementFocusMath.WIDGET_CENTER_Y + last.y(), 1e-9D);
    }

    @Test
    void centeredScrollStillCentersOnAnAxisWhoseContentFitsViewport() {
        // 短轴（x 跨度 234 ≤ 234）：原版 scroll() 对该轴什么都不做（恒 0），这里必须真居中。
        GuideAdvancementFocusMath.Scroll scroll = GuideAdvancementFocusMath.centeredScroll(
                120, 20, 0, 234, 0, 200);
        assertEquals(-19.0D, scroll.x(), 1e-9D);
        assertEquals(23.0D, scroll.y(), 1e-9D);
        assertEquals(117.0D, 120 + GuideAdvancementFocusMath.WIDGET_CENTER_X + scroll.x(), 1e-9D);
        assertEquals(56.0D, 20 + GuideAdvancementFocusMath.WIDGET_CENTER_Y + scroll.y(), 1e-9D);
    }

    @Test
    void centeredScrollClampsToFocusBoundsOnlyWhenWidgetLiesOutsideTheBox() {
        // 目标超出聚焦范围 [117-maxX, max(0, 117-minX)] 时钳到边界（对合法卡片目标恒在范围内）。
        GuideAdvancementFocusMath.Scroll upper = GuideAdvancementFocusMath.centeredScroll(
                -500, -500, 0, 600, 0, 300);
        assertEquals(117.0D, upper.x(), 1e-9D); // 117 - minX
        assertEquals(56.0D, upper.y(), 1e-9D);  // 56 - minY
        GuideAdvancementFocusMath.Scroll lower = GuideAdvancementFocusMath.centeredScroll(
                5000, 5000, 0, 600, 0, 300);
        assertEquals(117.0D - 600.0D, lower.x(), 1e-9D); // 117 - maxX
        assertEquals(56.0D - 300.0D, lower.y(), 1e-9D);  // 56 - maxY
        assertEquals(117.0D, GuideAdvancementFocusMath.maxFocusScroll(0, 117), 1e-9D);
        assertEquals(-483.0D, GuideAdvancementFocusMath.minFocusScroll(600, 117), 1e-9D);
        // 内容整体位于原点右侧时上界不小于原版上界 0。
        assertEquals(0.0D, GuideAdvancementFocusMath.maxFocusScroll(140, 117), 1e-9D);
    }

    /** 复刻 AdvancementTab.addWidget 的外接框：root 由 GuideAdvancements.centerRoot 放在 (0,0)。 */
    private record TabBounds(int minX, int maxX, int minY, int maxY) {
    }

    private static String tabOf(ResourceLocation id) {
        // dimblend_experience:guide/<tab>/<card>
        return id.getPath().split("/")[1];
    }

    private static int widgetX(GuideAdvancementData.GridPos pos) {
        return (int) Math.floor(pos.x() * 28.0F); // AdvancementWidget: Mth.floor(display.getX() * 28.0F)
    }

    private static int widgetY(GuideAdvancementData.GridPos pos) {
        return (int) Math.floor(pos.y() * 27.0F); // AdvancementWidget: Mth.floor(display.getY() * 27.0F)
    }

    private static TabBounds tabBounds(String tab) {
        int minX = 0;
        int maxX = 28;
        int minY = 0;
        int maxY = 27;
        for (Map.Entry<ResourceLocation, GuideAdvancementData.GridPos> entry : GuideAdvancementData.GRID.entrySet()) {
            if (!tabOf(entry.getKey()).equals(tab)) {
                continue;
            }
            int wx = widgetX(entry.getValue());
            int wy = widgetY(entry.getValue());
            minX = Math.min(minX, wx);
            maxX = Math.max(maxX, wx + 28);
            minY = Math.min(minY, wy);
            maxY = Math.max(maxY, wy + 27);
        }
        return new TabBounds(minX, maxX, minY, maxY);
    }

    private static java.util.Set<String> tabNames() {
        java.util.Set<String> tabs = new java.util.TreeSet<>();
        for (ResourceLocation id : GuideAdvancementData.GRID.keySet()) {
            tabs.add(tabOf(id));
        }
        return tabs;
    }

    /** 按游戏内口径断言：drawContents 以 Mth.floor(scrollX/Y) 为绘制偏移，卡片中心 (widget + 16/13) 落在 (117, 56)。 */
    private static void assertCardLandsAtViewportCenter(ResourceLocation id) {
        GuideAdvancementData.GridPos pos = GuideAdvancementData.GRID.get(id);
        assertNotNull(pos, "GRID 缺卡片 " + id);
        TabBounds bounds = tabBounds(tabOf(id));
        int wx = widgetX(pos);
        int wy = widgetY(pos);
        GuideAdvancementFocusMath.Scroll scroll = GuideAdvancementFocusMath.centeredScroll(
                wx, wy, bounds.minX(), bounds.maxX(), bounds.minY(), bounds.maxY());
        int screenCenterX = (int) Math.floor(scroll.x()) + wx + GuideAdvancementFocusMath.WIDGET_CENTER_X;
        int screenCenterY = (int) Math.floor(scroll.y()) + wy + GuideAdvancementFocusMath.WIDGET_CENTER_Y;
        assertEquals(117, screenCenterX, id + " 的卡片中心 x 必须落在视口中心");
        assertEquals(56, screenCenterY, id + " 的卡片中心 y 必须落在视口中心");
    }

    @Test
    void centeredScrollPutsColZeroCardAtViewportCenterOnRealSurvivalTab() {
        ResourceLocation id = card("survival/dirty_water");
        GuideAdvancementData.GridPos pos = GuideAdvancementData.GRID.get(id);
        assertNotNull(pos);
        assertEquals(0.0F, pos.x(), 1e-6F, "dirty_water 是第 0 列卡片");
        TabBounds bounds = tabBounds("survival");
        assertTrue(bounds.maxX() - bounds.minX() > GuideAdvancementFocusMath.VIEWPORT_WIDTH, "survival 是长轴页签");
        GuideAdvancementFocusMath.Scroll scroll = GuideAdvancementFocusMath.centeredScroll(
                widgetX(pos), widgetY(pos), bounds.minX(), bounds.maxX(), bounds.minY(), bounds.maxY());
        assertTrue(scroll.x() > 0.0D, "第 0 列必须靠正滚动才能居中（原版边界会钳成 0）");
        assertCardLandsAtViewportCenter(id);
    }

    @Test
    void centeredScrollPutsLastColumnCardsAtViewportCenter() {
        // 全表 widgetX 最大的卡片（末列）
        ResourceLocation lastOverall = null;
        int maxWidgetX = Integer.MIN_VALUE;
        ResourceLocation lastSurvival = null;
        int maxSurvivalX = Integer.MIN_VALUE;
        for (Map.Entry<ResourceLocation, GuideAdvancementData.GridPos> entry : GuideAdvancementData.GRID.entrySet()) {
            int wx = widgetX(entry.getValue());
            if (wx > maxWidgetX) {
                maxWidgetX = wx;
                lastOverall = entry.getKey();
            }
            if (tabOf(entry.getKey()).equals("survival") && wx > maxSurvivalX) {
                maxSurvivalX = wx;
                lastSurvival = entry.getKey();
            }
        }
        assertNotNull(lastOverall);
        assertNotNull(lastSurvival);
        assertEquals(313, maxSurvivalX, "survival 末列 widgetX（col 7 -> floor(7*1.6*28)=313）");
        assertCardLandsAtViewportCenter(lastOverall);
        assertCardLandsAtViewportCenter(lastSurvival);
    }

    @Test
    void centeredScrollPutsShortAxisTabCardsAtViewportCenter() {
        // x 跨度 ≤ 234 的页签（power / threats 等）：原版 scroll() 对短轴恒不动，这里必须真居中。
        java.util.List<String> shortTabs = new java.util.ArrayList<>();
        for (String tab : tabNames()) {
            TabBounds bounds = tabBounds(tab);
            if (bounds.maxX() - bounds.minX() <= GuideAdvancementFocusMath.VIEWPORT_WIDTH) {
                shortTabs.add(tab);
            }
        }
        assertTrue(shortTabs.contains("power"), "power 页签应是 x 短轴（用于覆盖短轴回归），实际短轴页签: " + shortTabs);
        assertTrue(shortTabs.contains("threats"), "threats 页签应是 x 短轴，实际短轴页签: " + shortTabs);
        int checked = 0;
        for (ResourceLocation id : GuideAdvancementData.GRID.keySet()) {
            if (shortTabs.contains(tabOf(id))) {
                assertCardLandsAtViewportCenter(id);
                checked++;
            }
        }
        assertTrue(checked >= 5, "短轴页签卡片数异常: " + checked);
    }

    @Test
    void everyCatalogCardLandsAtViewportCenter() {
        assertTrue(GuideAdvancementData.GRID.size() >= 60, "目录卡片数异常: " + GuideAdvancementData.GRID.size());
        for (ResourceLocation id : GuideAdvancementData.GRID.keySet()) {
            assertCardLandsAtViewportCenter(id);
        }
    }

    @Test
    void scrollContinuesSmoothlyFromFocusedPositionAndWorksOnShortAxes() {
        TabBounds survival = tabBounds("survival");
        GuideAdvancementFocusMath.Scroll focused = GuideAdvancementFocusMath.centeredScroll(
                0, 0, survival.minX(), survival.maxX(), survival.minY(), survival.maxY());
        assertEquals(101.0D, focused.x(), 1e-9D);

        // 从 +101 往左拖 1px -> +100：原版 scroll() 会把新的 scrollX 钳回 [-(maxX-234), 0] → 0（瞬移 101px）。
        GuideAdvancementFocusMath.Scroll step = GuideAdvancementFocusMath.scroll(
                focused.x(), focused.y(), -1.0D, 0.0D,
                survival.minX(), survival.maxX(), survival.minY(), survival.maxY());
        assertEquals(100.0D, step.x(), 1e-9D);
        assertEquals(focused.y(), step.y(), 1e-9D);

        // 聚焦范围上界 = 117 - minX，下界 = 117 - maxX。
        GuideAdvancementFocusMath.Scroll top = GuideAdvancementFocusMath.scroll(
                116.0D, focused.y(), 50.0D, 0.0D,
                survival.minX(), survival.maxX(), survival.minY(), survival.maxY());
        assertEquals(117.0D - survival.minX(), top.x(), 1e-9D);
        GuideAdvancementFocusMath.Scroll bottom = GuideAdvancementFocusMath.scroll(
                117.0D - survival.maxX() + 10.0D, focused.y(), -50.0D, 0.0D,
                survival.minX(), survival.maxX(), survival.minY(), survival.maxY());
        assertEquals(117.0D - survival.maxX(), bottom.x(), 1e-9D);

        // 短轴页签（x 跨度 ≤ 234）：原版 scroll() 在 x 上完全不动，聚焦范围下可连续拖动。
        TabBounds power = tabBounds("power");
        assertTrue(power.maxX() - power.minX() <= GuideAdvancementFocusMath.VIEWPORT_WIDTH, "power 是 x 短轴");
        GuideAdvancementFocusMath.Scroll shortDrag = GuideAdvancementFocusMath.scroll(
                0.0D, 0.0D, -10.0D, 7.0D,
                power.minX(), power.maxX(), power.minY(), power.maxY());
        assertEquals(-10.0D, shortDrag.x(), 1e-9D);
        assertEquals(7.0D, shortDrag.y(), 1e-9D);
    }

    // ---- 呼吸 alpha / 颜色 -----------------------------------------------------------

    @Test
    void pulseIsASmoothSinePeriodBetweenZeroAndOne() {
        long period = GuideAdvancementFocusMath.PULSE_PERIOD_MS;
        assertEquals(0.0F, GuideAdvancementFocusMath.pulse(0L), 1e-5F);
        assertEquals(1.0F, GuideAdvancementFocusMath.pulse(period / 2), 1e-5F);
        assertEquals(0.5F, GuideAdvancementFocusMath.pulse(period / 4), 1e-5F);
        assertEquals(0.5F, GuideAdvancementFocusMath.pulse(period * 3 / 4), 1e-5F);
        assertEquals(0.0F, GuideAdvancementFocusMath.pulse(period), 1e-5F);
        assertEquals(GuideAdvancementFocusMath.pulse(1234L), GuideAdvancementFocusMath.pulse(1234L + period * 7), 1e-5F);

        float previous = -1.0F;
        for (long t = 0; t <= period / 2; t += period / 40) {
            float value = GuideAdvancementFocusMath.pulse(t);
            assertTrue(value >= 0.0F && value <= 1.0F, "pulse in [0,1] at " + t);
            assertTrue(value >= previous, "monotonic rise during first half-period at " + t);
            previous = value;
        }
    }

    @Test
    void highlightAlphasStayWithinTheirBands() {
        long period = GuideAdvancementFocusMath.PULSE_PERIOD_MS;
        assertEquals(150, GuideAdvancementFocusMath.currentHighlightAlpha(0L));
        assertEquals(255, GuideAdvancementFocusMath.currentHighlightAlpha(period / 2));
        assertTrue(GuideAdvancementFocusMath.currentHighlightAlpha(0L) >= 150);
        assertTrue(GuideAdvancementFocusMath.currentHighlightAlpha(0L) <= 255);

        // 等待悬停确认的高亮环：170..255，始终明亮醒目。
        assertEquals(170, GuideAdvancementFocusMath.awaitingHighlightAlpha(0L));
        assertEquals(255, GuideAdvancementFocusMath.awaitingHighlightAlpha(period / 2));
        for (long t = 0; t < period * 2; t += 53L) {
            int current = GuideAdvancementFocusMath.currentHighlightAlpha(t);
            int awaiting = GuideAdvancementFocusMath.awaitingHighlightAlpha(t);
            assertTrue(current >= 150 && current <= 255, "current alpha in [150,255]: " + current);
            assertTrue(awaiting >= 170 && awaiting <= 255, "awaiting alpha in [170,255]: " + awaiting);
            assertTrue(awaiting >= current, "等待悬停确认的高亮环不低于巡览金框的亮度");
        }
        assertTrue(GuideAdvancementFocusMath.awaitingHighlightAlpha(period / 4)
                > GuideAdvancementFocusMath.currentHighlightAlpha(period / 4),
                "同一相位下等待悬停确认的高亮环比巡览金框更醒目");
        // 边界钳制
        assertEquals(70, GuideAdvancementFocusMath.pulseAlpha(0L, 70, 200));
        assertEquals(200, GuideAdvancementFocusMath.pulseAlpha(period / 2, 70, 200));
        assertEquals(0, GuideAdvancementFocusMath.pulseAlpha(0L, -20, 300));
        assertEquals(255, GuideAdvancementFocusMath.pulseAlpha(period / 2, 300, 400));
    }

    @Test
    void withAlphaPacksArgb() {
        assertEquals(0x80E2B44A, GuideAdvancementFocusMath.withAlpha(0xE2B44A, 0x80));
        assertEquals(0xFF000000, GuideAdvancementFocusMath.withAlpha(0x000000, 255));
        assertEquals(0x00FFFFFF, GuideAdvancementFocusMath.withAlpha(0xFFFFFF, 0));
        // 允许传入带高位 alpha 的基色，输出只由传入 alpha 决定
        assertEquals(0x40FFFFFF, GuideAdvancementFocusMath.withAlpha(0xAAFFFFFF, 0x40));
    }

    // ---- 只读巡览徽标布局 ------------------------------------------------------------

    @Test
    void tourBadgeLayoutAnchorsInsideTheWindowHeaderOnTheRight() {
        // 窗口 252x140，左上角 (100, 50)；文本宽 60 → width = 5 + 60 + 5 = 70；
        // x = 100 + 252 - 5 - 70 = 277；y = 50 + 3 = 53；height = 13。
        GuideAdvancementFocusMath.BadgeLayout layout = GuideAdvancementFocusMath.tourBadgeLayout(100, 50, 60);
        assertEquals(70, layout.width());
        assertEquals(13, layout.height());
        assertEquals(277, layout.x());
        assertEquals(53, layout.y());
        // 完全落在窗口内且在 234x113 内容视口（y = 50+18 = 68 起）之上：不会遮挡居中的卡片
        assertTrue(layout.x() >= 100 && layout.x() + layout.width() <= 100 + 252);
        assertTrue(layout.y() >= 50 && layout.y() + layout.height() <= 50 + 18);
        // 右对齐间距恰好 5px
        assertEquals(5, 100 + 252 - (layout.x() + layout.width()));
        // 负宽度文本宽按 0 兜底，不把徽标撑出窗口右缘
        GuideAdvancementFocusMath.BadgeLayout clamped = GuideAdvancementFocusMath.tourBadgeLayout(100, 50, -20);
        assertEquals(10, clamped.width());
        assertEquals(100 + 252 - 5 - 10, clamped.x());
    }

    // ---- GuideUnreadOpenGate：未读清空的打开确认闸门（Blocking #5） --------------------

    @Test
    void canceledScreenOpenNeverCommitsUnreadClear() {
        GuideUnreadOpenGate.reset();
        Object screen = new Object();
        // 没有任何打开请求：AdvancementsScreen.init() 没有运行 → 绝不能结算未读。
        assertFalse(GuideUnreadOpenGate.confirmInit(screen));
        assertFalse(GuideUnreadOpenGate.isCommitted());

        // ScreenEvent.Opening 登记后，事件被其它模组取消（或 Opening 直接看到 isCanceled）：
        // 没有 init() 来 confirm，且撤销后 confirm 恒 false —— 未读快照/清空不会发生。
        GuideUnreadOpenGate.openRequested(screen);
        assertTrue(GuideUnreadOpenGate.isPending());
        GuideUnreadOpenGate.openAbandoned();
        assertFalse(GuideUnreadOpenGate.isPending());
        assertFalse(GuideUnreadOpenGate.confirmInit(screen), "被取消的打开不能结算未读");
        assertFalse(GuideUnreadOpenGate.isCommitted());
    }

    @Test
    void replacedScreenOpenDoesNotConsumeUnreadAndNextRealOpenStillCommits() {
        GuideUnreadOpenGate.reset();
        Object first = new Object();
        Object second = new Object();
        Object third = new Object();
        // Opening：newScreen 是 AdvancementsScreen → 登记
        GuideUnreadOpenGate.openRequested(first);
        // 另一个监听器把 newScreen 换成别的界面 → Init.Post 看到实际界面不是成就界面 → 撤销
        GuideUnreadOpenGate.openAbandoned();
        assertFalse(GuideUnreadOpenGate.confirmInit(first), "被替换的打开没有走成就界面 init，不能结算");
        assertFalse(GuideUnreadOpenGate.isCommitted(), "被替换的打开不能把未读清掉");

        // 下一次真正打开的成就界面照常结算一次；窗口改尺寸 re-init 不重复结算
        GuideUnreadOpenGate.openRequested(second);
        assertTrue(GuideUnreadOpenGate.confirmInit(second));
        assertTrue(GuideUnreadOpenGate.isCommitted());
        assertFalse(GuideUnreadOpenGate.confirmInit(second), "resize re-init 不得重复清空/重启会话");

        // 关闭后再次打开：重新结算
        GuideUnreadOpenGate.openRequested(third);
        assertTrue(GuideUnreadOpenGate.confirmInit(third));
        assertFalse(GuideUnreadOpenGate.confirmInit(third));
    }

    @Test
    void canceledOpenForAnotherScreenInstanceDoesNotConsumeUnreadOnExistingScreenResize() {
        GuideUnreadOpenGate.reset();
        Object existingScreen = new Object(); // 已经打开的成就界面 screen1
        Object canceledScreen = new Object(); // Opening(screen2) 被其它模组取消
        Object realScreen = new Object();     // 下一次真正打开的 screen3

        GuideUnreadOpenGate.openRequested(canceledScreen);
        assertTrue(GuideUnreadOpenGate.isPending());

        // screen2 的 Opening 被取消 → 没有 init(screen2)；已有 screen1 因窗口改尺寸 re-init：
        // 不是登记的同一实例 → 绝不能消费未读。
        assertFalse(GuideUnreadOpenGate.confirmInit(existingScreen), "不同实例的 re-init 不能消费陈旧登记");
        assertTrue(GuideUnreadOpenGate.isPending(), "陈旧登记保持原样，直到真正 init 或下一次打开覆盖");
        assertFalse(GuideUnreadOpenGate.isCommitted(), "未读不能被旧界面的 resize 清掉");

        // 下一次真实 Opening(screen3) + init(screen3)：照常结算一次
        GuideUnreadOpenGate.openRequested(realScreen);
        assertTrue(GuideUnreadOpenGate.confirmInit(realScreen), "真实打开的 screen3 必须正常结算");
        assertTrue(GuideUnreadOpenGate.isCommitted());
        assertFalse(GuideUnreadOpenGate.confirmInit(realScreen), "同一实例 resize re-init 不得重复结算");
        assertFalse(GuideUnreadOpenGate.confirmInit(existingScreen));
    }

    @Test
    void openGateResetsOnLogout() {
        Object screen = new Object();
        GuideUnreadOpenGate.openRequested(screen);
        GuideUnreadOpenGate.reset();
        assertFalse(GuideUnreadOpenGate.isPending());
        assertFalse(GuideUnreadOpenGate.isCommitted());
        assertFalse(GuideUnreadOpenGate.confirmInit(screen), "登出清空后残留的 confirm 不能误触发");
    }

    // ---- GuideAdvancementFocusTracker：迟到 widget 的待定位重试（Blocking #5） ----------

    @Test
    void focusTrackerRetriesUntilLateWidgetArrives() {
        GuideAdvancementFocusTracker tracker = new GuideAdvancementFocusTracker();
        assertFalse(tracker.isPending());
        assertEquals(GuideAdvancementFocusTracker.Step.IDLE, tracker.tryStep(true), "未武装时不做任何定位");
        assertEquals(0, tracker.attempts());

        tracker.arm(); // init() RETURN
        assertTrue(tracker.isPending());
        // 首帧 / 后续帧：页签或 widget 还没到客户端 → 保持 pending 持续重试（旧实现一次失败就放弃）
        assertEquals(GuideAdvancementFocusTracker.Step.RETRY, tracker.tryStep(false));
        assertEquals(GuideAdvancementFocusTracker.Step.RETRY, tracker.tryStep(false));
        assertEquals(2, tracker.attempts());
        assertTrue(tracker.isPending(), "定位失败不能一次就放弃");
        // 迟到的 onAddAdvancementTask 到达，widget 就位 → 定位成功，之后不再抢选中页签
        assertEquals(GuideAdvancementFocusTracker.Step.RESOLVED, tracker.tryStep(true));
        assertFalse(tracker.isPending());
        assertEquals(3, tracker.attempts());
        assertEquals(GuideAdvancementFocusTracker.Step.IDLE, tracker.tryStep(true), "成功后不再重复定位");

        // 窗口改尺寸 re-init：重新武装、尝试计数归零
        tracker.arm();
        assertTrue(tracker.isPending());
        assertEquals(0, tracker.attempts());
        assertEquals(GuideAdvancementFocusTracker.Step.RESOLVED, tracker.tryStep(true));

        // 用户手动点页签 / 界面关闭：放弃待定位，迟到的树更新不再把用户拽回当前卡片
        tracker.arm();
        assertEquals(GuideAdvancementFocusTracker.Step.RETRY, tracker.tryStep(false));
        tracker.cancel();
        assertFalse(tracker.isPending());
        assertEquals(GuideAdvancementFocusTracker.Step.IDLE, tracker.tryStep(true));
    }

    /**
     * 回归：卡片 A 已定位成功后 tracker 已清 pending；自动巡览 2.5 秒后推进到卡片 B 时若 B 的 widget
     * 还没到客户端，界面 mixin 必须重新 {@link GuideAdvancementFocusTracker#arm()}（focusCard 返回 false）。
     * B 到达后 retry 立即解析并选中 B；B 仍是巡览当前卡（亮金框），A 转为待悬停确认高亮。
     */
    @Test
    void tourAdvancingToMissingCardRearmsTrackerUntilWidgetArrives() {
        GuideAdvancementFocusState.beginSession(List.of(CARD_NEWEST, CARD_MID), T0);
        GuideAdvancementFocusTracker tracker = new GuideAdvancementFocusTracker();

        // 卡片 A（CARD_NEWEST）已定位成功：tracker 清除 pending，render / 树更新不再重试。
        tracker.arm();
        assertEquals(GuideAdvancementFocusTracker.Step.RESOLVED, tracker.tryStep(true));
        assertFalse(tracker.isPending());
        assertSame(CARD_NEWEST, GuideAdvancementFocusState.current());

        // 2.5 秒后自动推进到卡片 B（CARD_MID）：widget 还没到客户端，focusCard 返回 false → 重新武装。
        assertNull(GuideAdvancementFocusState.tickTour(T0 + DWELL - 1));
        assertSame(CARD_MID, GuideAdvancementFocusState.tickTour(T0 + DWELL));
        assertSame(CARD_MID, GuideAdvancementFocusState.current());
        tracker.arm();
        assertTrue(tracker.isPending(), "自动推进到尚未到达的卡片必须重新武装待定位");

        // 下一帧 render HEAD 仍找不到 B：保持 pending，不会一次失败就放弃。
        assertEquals(GuideAdvancementFocusTracker.Step.RETRY, tracker.tryStep(false));
        assertTrue(tracker.isPending());

        // 迟到的卡片 B 到达（onAddAdvancementTask TAIL）：重试立即成功 → 结算并清除 pending。
        assertEquals(GuideAdvancementFocusTracker.Step.RESOLVED, tracker.tryStep(true));
        assertFalse(tracker.isPending(), "卡片 B 到达并定位成功后不再重试");
        assertSame(CARD_MID, GuideAdvancementFocusState.current());
        assertTrue(GuideAdvancementFocusState.isCurrent(CARD_MID), "选中/居中/高亮都按 current() 切到 B");
        assertFalse(GuideAdvancementFocusState.isCurrent(CARD_NEWEST), "A 不再是巡览当前卡");
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST), "A 已播过，转为待悬停确认高亮");
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_MID));

        // B 停留满 2.5 秒：播放完成；若 B 的 widget 在这之后才到，仍应解除“当前卡”金框、保留待悬停高亮环。
        assertNull(GuideAdvancementFocusState.tickTour(T0 + 2 * DWELL));
        assertFalse(GuideAdvancementFocusState.isTourActive());
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_MID));
        assertTrue(GuideAdvancementFocusState.acknowledgeHover(CARD_MID), "播放完成后悬停确认生效");
    }

    /**
     * 回归（Wave-2 Blocking #2）：两卡自动巡览播完 + 指针固定在视口中心（每次自动居中都会把卡片压到
     * 静止指针下方）。巡览到期当帧及后续多帧静止悬停都不能清除最后一张；指针移出（某帧无 hover）
     * 后仍保留高亮；再移入最后一张时只清除最后一张，第一张仍保留高亮。
     */
    @Test
    void stationaryPointerAtViewportCenterNeverClearsLastCardWhenTwoCardTourFinishes() {
        GuideAdvancementFocusState.beginSession(List.of(CARD_NEWEST, CARD_MID), T0);

        // 首帧：自动居中第 0 张（dimblend$focusCard 成功 → markProgrammaticFocus），静止指针压在 CARD_NEWEST 上。
        GuideAdvancementFocusState.beginRenderFrame();
        GuideAdvancementFocusState.markProgrammaticFocus();
        GuideAdvancementFocusState.onHover(CARD_NEWEST);
        GuideAdvancementFocusState.endRenderFrame();
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST), "巡览中静止指针不能清除高亮");

        // 2.5 秒：巡览推进到第 1 张并居中，静止指针现在压在 CARD_MID 上。
        GuideAdvancementFocusState.beginRenderFrame();
        assertSame(CARD_MID, GuideAdvancementFocusState.tickTour(T0 + DWELL));
        GuideAdvancementFocusState.markProgrammaticFocus(); // dimblend$focusCard(CARD_MID) 成功
        GuideAdvancementFocusState.onHover(CARD_MID);
        GuideAdvancementFocusState.endRenderFrame();
        assertTrue(GuideAdvancementFocusState.isTourActive());
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_MID), "巡览中静止指针不能清除高亮");

        // 最后一张停留满 2.5 秒：HEAD 由 active -> inactive；同帧 drawTooltips 仍命中静止指针下的最后一张。
        GuideAdvancementFocusState.beginRenderFrame();
        assertNull(GuideAdvancementFocusState.tickTour(T0 + 2 * DWELL));
        assertFalse(GuideAdvancementFocusState.isTourActive());
        GuideAdvancementFocusState.onHover(CARD_MID);
        GuideAdvancementFocusState.endRenderFrame();
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_MID), "巡览到期当帧静止指针不能清除最后一张");
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST));

        // 后续多帧保持静止悬停：仍不清除最后一张。
        for (int i = 1; i <= 5; i++) {
            GuideAdvancementFocusState.beginRenderFrame();
            assertNull(GuideAdvancementFocusState.tickTour(T0 + (2 + i) * DWELL));
            GuideAdvancementFocusState.onHover(CARD_MID);
            GuideAdvancementFocusState.endRenderFrame();
            assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_MID),
                    "静止悬停第 " + i + " 帧不得清除最后一张");
        }
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST), "第一张从未被悬停确认，仍应高亮");

        // 模拟指针移出（某帧没有任何 hover）：高亮仍保留。
        GuideAdvancementFocusState.beginRenderFrame();
        GuideAdvancementFocusState.endRenderFrame();
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_MID), "指针移出不应清除高亮");
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST));

        // 再移入最后一张：只清除最后一张，第一张仍保留高亮。
        GuideAdvancementFocusState.beginRenderFrame();
        GuideAdvancementFocusState.onHover(CARD_MID);
        GuideAdvancementFocusState.endRenderFrame();
        assertFalse(GuideAdvancementFocusState.isAwaitingHover(CARD_MID), "移出再移入后最后一张应被悬停确认清除");
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST), "第一张仍保留高亮");
    }

    /**
     * 回归（Wave-2 Blocking #2）：单卡打开自动居中（不进入巡览）+ 指针固定在视口中心。
     * 首帧及后续静止悬停都不会清除该卡；指针移出再移入后该卡才被清除。
     */
    @Test
    void stationaryPointerAtViewportCenterNeverClearsSingleCardOnOpenUntilPointerLeavesAndReenters() {
        GuideAdvancementFocusState.beginSession(List.of(CARD_NEWEST), T0);
        assertFalse(GuideAdvancementFocusState.isTourActive());

        // 首帧：单卡自动居中（dimblend$focusCard 成功 → markProgrammaticFocus），静止指针正好在卡片中心。
        GuideAdvancementFocusState.beginRenderFrame();
        GuideAdvancementFocusState.markProgrammaticFocus();
        GuideAdvancementFocusState.onHover(CARD_NEWEST);
        GuideAdvancementFocusState.endRenderFrame();
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST), "单卡打开首帧静止指针不得清除高亮");

        // 后续多帧静止悬停：仍不清除。
        for (int i = 0; i < 5; i++) {
            GuideAdvancementFocusState.beginRenderFrame();
            GuideAdvancementFocusState.onHover(CARD_NEWEST);
            GuideAdvancementFocusState.endRenderFrame();
            assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST),
                    "单卡静止悬停第 " + i + " 帧不得清除高亮");
        }

        // 指针移出：仍保留高亮。
        GuideAdvancementFocusState.beginRenderFrame();
        GuideAdvancementFocusState.endRenderFrame();
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST), "指针移出不应清除单卡高亮");

        // 移出后再移入：该卡被清除。
        GuideAdvancementFocusState.beginRenderFrame();
        GuideAdvancementFocusState.onHover(CARD_NEWEST);
        GuideAdvancementFocusState.endRenderFrame();
        assertFalse(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST), "移出再移入后单卡应被悬停确认清除");
        assertEquals(0, GuideAdvancementFocusState.unseenHighlightCount());
    }

    /** 程序定位首帧指针本来不在任何卡上时，首帧结束后 suppressedUntilLeave 为空：下一帧直接移入该高亮卡立即清除。 */
    @Test
    void hoverEnteringAfterProgrammaticFocusFrameClearsImmediatelyWhenPointerWasNotOnCard() {
        GuideAdvancementFocusState.beginSession(List.of(CARD_NEWEST), T0);

        // 首帧单卡自动居中，但指针不在卡片上（无任何 drawHover 调用）。
        GuideAdvancementFocusState.beginRenderFrame();
        GuideAdvancementFocusState.markProgrammaticFocus();
        GuideAdvancementFocusState.endRenderFrame();
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST));

        // 下一帧指针直接移入该高亮卡：立即确认并清除。
        GuideAdvancementFocusState.beginRenderFrame();
        GuideAdvancementFocusState.onHover(CARD_NEWEST);
        GuideAdvancementFocusState.endRenderFrame();
        assertFalse(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST), "指针原本不在卡上时直接移入应立即确认");
    }

    /**
     * 巡览结束静止指针停在最后一张（仅最后一张被抑制）：直接移去另一张高亮卡可立即清除另一张，
     * 原最后一张继续高亮；再移回最后一张时只清除最后一张。
     */
    @Test
    void afterTourEndsOnStationaryPointerMovingDirectlyToAnotherCardClearsOnlyThatCard() {
        GuideAdvancementFocusState.beginSession(List.of(CARD_NEWEST, CARD_MID), T0);

        // 首帧定位 CARD_NEWEST（指针静止在中心）。
        GuideAdvancementFocusState.beginRenderFrame();
        GuideAdvancementFocusState.markProgrammaticFocus();
        GuideAdvancementFocusState.onHover(CARD_NEWEST);
        GuideAdvancementFocusState.endRenderFrame();

        // 2.5 秒切到 CARD_MID，静止指针跟着压到 CARD_MID 上。
        GuideAdvancementFocusState.beginRenderFrame();
        assertSame(CARD_MID, GuideAdvancementFocusState.tickTour(T0 + DWELL));
        GuideAdvancementFocusState.markProgrammaticFocus();
        GuideAdvancementFocusState.onHover(CARD_MID);
        GuideAdvancementFocusState.endRenderFrame();

        // 2.5 秒后播完：同帧静止指针在最后一张上，进入 suppressedUntilLeave。
        GuideAdvancementFocusState.beginRenderFrame();
        assertNull(GuideAdvancementFocusState.tickTour(T0 + 2 * DWELL));
        GuideAdvancementFocusState.onHover(CARD_MID);
        GuideAdvancementFocusState.endRenderFrame();
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_MID));
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST));

        // 直接移去另一张高亮卡（CARD_NEWEST）：立即清除 CARD_NEWEST；CARD_MID 未被悬停仍保留。
        GuideAdvancementFocusState.beginRenderFrame();
        GuideAdvancementFocusState.onHover(CARD_NEWEST);
        GuideAdvancementFocusState.endRenderFrame();
        assertFalse(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST), "直接移去另一张卡应立即清除该卡");
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_MID), "最后一张未被移出再移入，仍应高亮");

        // 再移回最后一张：此时它已不在 suppressedUntilLeave 中，只清除它自己。
        GuideAdvancementFocusState.beginRenderFrame();
        GuideAdvancementFocusState.onHover(CARD_MID);
        GuideAdvancementFocusState.endRenderFrame();
        assertFalse(GuideAdvancementFocusState.isAwaitingHover(CARD_MID), "重新移入最后一张才清除最后一张");
        assertEquals(0, GuideAdvancementFocusState.unseenHighlightCount());
    }

    /**
     * 回归（Wave-2 Blocking #3）：两卡自动巡览中分别按下左键（0）、右键（1）、中键（2）都必须立即停止巡览；
     * 之后推进时间超过 2.5 秒断言不再自动切页签/切卡，且停在卡片上的静止指针不会误清高亮。
     */
    @Test
    void leftRightAndMiddleClickAllStopTwoCardTourWithoutSwitchingCards() {
        for (int button : new int[]{0, 1, 2}) {
            GuideAdvancementFocusState.onLogout();
            GuideAdvancementFocusState.beginSession(List.of(CARD_NEWEST, CARD_MID), T0);
            assertTrue(GuideAdvancementFocusState.isTourActive(), "button=" + button);

            // 首帧定位第 0 张（CARD_NEWEST），静止指针压在其上。
            GuideAdvancementFocusState.beginRenderFrame();
            GuideAdvancementFocusState.markProgrammaticFocus();
            GuideAdvancementFocusState.onHover(CARD_NEWEST);
            GuideAdvancementFocusState.endRenderFrame();

            // 巡览进行中按下鼠标：任意按键（0 左 / 1 右 / 2 中）都必须停止自动巡览。
            assertTrue(GuideAdvancementFocusState.stopTourOnMouseClick(button),
                    "button " + button + " 必须停止正在进行的自动巡览");
            assertFalse(GuideAdvancementFocusState.isTourActive(), "button=" + button + " 后巡览应已停止");

            // 推进时间超过 2.5 秒（多帧）：不再自动切卡/切页签。
            for (int frame = 1; frame <= 4; frame++) {
                GuideAdvancementFocusState.beginRenderFrame();
                assertNull(GuideAdvancementFocusState.tickTour(T0 + DWELL + frame * DWELL),
                        "已停止的巡览不得再推进，button=" + button);
                // 静止指针仍压在第 0 张上：按任务 1 机制，点击停巡览当帧不误清高亮。
                GuideAdvancementFocusState.onHover(CARD_NEWEST);
                GuideAdvancementFocusState.endRenderFrame();
            }
            assertEquals(0, GuideAdvancementFocusState.index(), "button=" + button + " 不得自动切卡");
            assertSame(CARD_NEWEST, GuideAdvancementFocusState.current(), "button=" + button);
            assertFalse(GuideAdvancementFocusState.isTourActive(), "button=" + button);
            assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST),
                    "点击停巡览后静止指针不能误清高亮，button=" + button);
            assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_MID));

            // 已停止后再次点击不再返回 true，也不影响状态。
            assertFalse(GuideAdvancementFocusState.stopTourOnMouseClick(button));
        }
    }

    /** 屏闭 / 重开 / 登出必须清空跨帧瞬态悬停守卫，不能残留旧帧的 suppressedUntilLeave。 */
    @Test
    void endSessionAndLogoutResetTransientHoverSuppression() {
        GuideAdvancementFocusState.beginSession(List.of(CARD_NEWEST), T0);
        GuideAdvancementFocusState.beginRenderFrame();
        GuideAdvancementFocusState.markProgrammaticFocus();
        GuideAdvancementFocusState.onHover(CARD_NEWEST);
        GuideAdvancementFocusState.endRenderFrame();
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST));

        // 关闭界面：结束会话但保留未确认高亮；瞬态抑制状态被清空。
        GuideAdvancementFocusState.endSession();
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST), "关闭界面不清除待确认高亮");

        // 残留的旧帧 suppressedUntilLeave / capture 不得继续拦截新帧悬停确认。
        GuideAdvancementFocusState.beginRenderFrame();
        GuideAdvancementFocusState.onHover(CARD_NEWEST);
        GuideAdvancementFocusState.endRenderFrame();
        assertFalse(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST), "endSession 必须清空旧帧抑制状态");

        // 登出：全部清空且瞬态状态复位。
        GuideAdvancementFocusState.beginSession(List.of(CARD_NEWEST, CARD_MID), T0);
        GuideAdvancementFocusState.markProgrammaticFocus(); // 模拟帧间树更新定位留下的捕获标记
        GuideAdvancementFocusState.onLogout();
        assertEquals(0, GuideAdvancementFocusState.unseenHighlightCount());
        GuideAdvancementFocusState.beginSession(List.of(CARD_NEWEST), T0 + DWELL);
        GuideAdvancementFocusState.beginRenderFrame();
        GuideAdvancementFocusState.onHover(CARD_NEWEST);
        GuideAdvancementFocusState.endRenderFrame();
        assertFalse(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST),
                "登出清空后新会话无残留捕获标记，指针移入直接确认");
    }
}