package dimblend.experience.client.advancement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.experience.advancement.guide.GuideAdvancementData;
import dimblend.experience.advancement.guide.GuideUnreadData;
import dimblend.experience.advancement.guide.GuideUnreadNetwork;
import dimblend.experience.advancement.guide.GuideUnreadSyncPayload;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * 成就界面「未读指南卡」会话 / 页签未读标记 / 纯数学单测：
 * <ul>
 *   <li>会话生命周期（快照 / 过滤 / 去重 / 重置）：多张未读打开只把当前最新未看（unseenHighlights 最前）
 *       作为 {@code current()}，没有任何自动轮播；重开界面（含服务端未读已清空）仍跳当时最新的未看卡，
 *       悬停确认一张后重开跳下一张最新未看，全部确认后重开不跳转；</li>
 *   <li>静止指针悬停守卫：程序定位首帧不误清、指针离开再移入才清除单卡高亮；</li>
 *   <li>待确认高亮跨界面保留、登出清空；页签未读判定 {@code isTabUnread} / {@code unseenCountInTab}
 *       随悬停确认逐张收敛，某页签最后一张确认后只该页签标记消失；</li>
 *   <li>居中滚动、呼吸 alpha、页签未读标记坐标与配色、打开闸门、迟到 widget 重试。</li>
 * </ul>
 */
class GuideAdvancementFocusTest {

    private static final ResourceLocation CARD_NEWEST = card("survival/ice_making");
    private static final ResourceLocation CARD_SURVIVAL_SECOND = card("survival/dirty_water");
    private static final ResourceLocation CARD_MID = card("train/vehicle_armor");
    private static final ResourceLocation CARD_OLDEST = card("regions/coal_surface");
    private static final ResourceLocation CARD_EXTRA = card("power/heat_generator");
    private static final ResourceLocation CARD_THREATS = card("threats/night_guard");
    private static final ResourceLocation NOT_GUIDE = ResourceLocation.fromNamespaceAndPath(
            "dimblend_experience", "dbl/scatter_0");
    private static final ResourceLocation GUIDE_ROOT = card("survival/root");

    @AfterEach
    void tearDown() {
        // onLogout 才清空 unseenHighlights；每个用例后彻底复位，避免高亮集合跨用例泄漏。
        GuideAdvancementFocusState.onLogout();
        GuideAdvancementFocusState.setAcknowledgeCallback(null);
        GuideUnreadOpenGate.reset();
    }

    private static ResourceLocation card(String path) {
        return ResourceLocation.fromNamespaceAndPath("dimblend_experience", "guide/" + path);
    }

    // ---- GuideAdvancementFocusState：会话生命周期 -------------------------------------

    @Test
    void beginSessionKeepsNewestFirstOrderAndFiltersNonGuideEntries() {
        GuideAdvancementFocusState.beginSession(Arrays.asList(
                CARD_NEWEST, NOT_GUIDE, CARD_MID, CARD_NEWEST, GUIDE_ROOT, CARD_OLDEST, null));

        assertTrue(GuideAdvancementFocusState.isActive());
        assertEquals(List.of(CARD_NEWEST, CARD_MID, CARD_OLDEST), GuideAdvancementFocusState.cards());
        assertEquals(3, GuideAdvancementFocusState.count());
        assertSame(CARD_NEWEST, GuideAdvancementFocusState.current(), "current() 必须是当前最新未看（unseenHighlights 最前）");
        assertTrue(GuideAdvancementFocusState.contains(CARD_NEWEST));
        assertTrue(GuideAdvancementFocusState.contains(CARD_OLDEST));
        assertFalse(GuideAdvancementFocusState.contains(NOT_GUIDE));
        assertFalse(GuideAdvancementFocusState.contains(GUIDE_ROOT));
        assertFalse(GuideAdvancementFocusState.contains(null));

        // 本批全部卡片进入待悬停确认集合（过滤掉的非指南条目不得混入）。
        assertEquals(3, GuideAdvancementFocusState.unseenHighlightCount());
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST));
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_MID));
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_OLDEST));
        assertFalse(GuideAdvancementFocusState.isAwaitingHover(NOT_GUIDE));
        assertFalse(GuideAdvancementFocusState.isAwaitingHover(GUIDE_ROOT));
        assertFalse(GuideAdvancementFocusState.isAwaitingHover(null));

        // 页签未读判定直接由 unseenHighlights 派生。
        assertTrue(GuideAdvancementFocusState.isTabUnread("survival"));
        assertTrue(GuideAdvancementFocusState.isTabUnread("train"));
        assertTrue(GuideAdvancementFocusState.isTabUnread("regions"));
        assertEquals(1, GuideAdvancementFocusState.unseenCountInTab("survival"));
        assertEquals(1, GuideAdvancementFocusState.unseenCountInTab("train"));
        assertEquals(1, GuideAdvancementFocusState.unseenCountInTab("regions"));
        assertFalse(GuideAdvancementFocusState.isTabUnread("power"));
        assertFalse(GuideAdvancementFocusState.isTabUnread("threats"));
        assertEquals(0, GuideAdvancementFocusState.unseenCountInTab("power"));
    }

    @Test
    void emptyOrAllInvalidSessionFallsBackToInactive() {
        for (List<ResourceLocation> input : Arrays.<List<ResourceLocation>>asList(
                null, List.of(), List.of(NOT_GUIDE, GUIDE_ROOT))) {
            GuideAdvancementFocusState.beginSession(input);
            assertFalse(GuideAdvancementFocusState.isActive());
            assertTrue(GuideAdvancementFocusState.cards().isEmpty());
            assertEquals(0, GuideAdvancementFocusState.count());
            assertNull(GuideAdvancementFocusState.current());
            assertFalse(GuideAdvancementFocusState.acknowledgeHover(CARD_NEWEST));
            assertEquals(0, GuideAdvancementFocusState.unseenHighlightCount());
            assertFalse(GuideAdvancementFocusState.isTabUnread("survival"));
            assertEquals(0, GuideAdvancementFocusState.unseenCountInTab("survival"));
        }
    }

    @Test
    void multipleUnreadCardsOnlyFocusNewestAndNeverAutoAdvance() {
        // 三张未读（跨三个页签）打开：current() 永远是最新解锁的 cards[0]，不会随时间/帧推进到下一张。
        GuideAdvancementFocusState.beginSession(List.of(CARD_NEWEST, CARD_MID, CARD_OLDEST));

        assertTrue(GuideAdvancementFocusState.isActive());
        assertEquals(List.of(CARD_NEWEST, CARD_MID, CARD_OLDEST), GuideAdvancementFocusState.cards());
        assertSame(CARD_NEWEST, GuideAdvancementFocusState.current());

        // 首帧自动居中最新卡（静止指针压在 CARD_NEWEST 上）。
        GuideAdvancementFocusState.beginRenderFrame();
        GuideAdvancementFocusState.markProgrammaticFocus();
        GuideAdvancementFocusState.onHover(CARD_NEWEST);
        GuideAdvancementFocusState.endRenderFrame();

        // 之后大量帧（远超旧版 2.5 秒一张的轮播节奏）：current() 不变、全部未读卡仍待悬停确认。
        for (int frame = 0; frame < 300; frame++) {
            GuideAdvancementFocusState.beginRenderFrame();
            GuideAdvancementFocusState.onHover(CARD_NEWEST);
            GuideAdvancementFocusState.endRenderFrame();
            assertSame(CARD_NEWEST, GuideAdvancementFocusState.current(), "第 " + frame + " 帧仍只定位最新解锁卡");
            assertEquals(List.of(CARD_NEWEST, CARD_MID, CARD_OLDEST), GuideAdvancementFocusState.cards());
        }
        assertEquals(3, GuideAdvancementFocusState.unseenHighlightCount());
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST));
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_MID));
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_OLDEST));
    }

    @Test
    void beginSessionPrependsNewCardsBeforeOlderUnseenCardsNewestFirst() {
        GuideAdvancementFocusState.beginSession(List.of(CARD_NEWEST, CARD_MID));
        assertSame(CARD_NEWEST, GuideAdvancementFocusState.current());
        assertEquals(List.of(CARD_NEWEST, CARD_MID), GuideAdvancementFocusState.cards());

        // 再次打开（新会话，尚未悬停确认任何卡片）：新解锁的卡（最新在前）插在旧未看卡前面，
        // 去重后整体仍保持最新在前；current() 指向新的最新未看卡。
        GuideAdvancementFocusState.beginSession(List.of(CARD_OLDEST, CARD_EXTRA, CARD_MID));
        assertSame(CARD_OLDEST, GuideAdvancementFocusState.current());
        assertSame(CARD_OLDEST, GuideAdvancementFocusState.cards().get(0));
        assertEquals(List.of(CARD_OLDEST, CARD_EXTRA, CARD_MID, CARD_NEWEST),
                GuideAdvancementFocusState.cards());
        assertEquals(List.of(CARD_OLDEST, CARD_EXTRA, CARD_MID, CARD_NEWEST),
                List.copyOf(GuideAdvancementFocusState.unseenHighlights()));
        assertEquals(4, GuideAdvancementFocusState.unseenHighlightCount());
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST));
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_MID));
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_OLDEST));
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_EXTRA));
        assertTrue(GuideAdvancementFocusState.contains(CARD_NEWEST), "旧未看卡跨会话保留在未看集合中");
        assertTrue(GuideAdvancementFocusState.contains(CARD_MID), "重复的新卡去重后只保留一份（最新位置）");
        assertTrue(GuideAdvancementFocusState.isTabUnread("survival"), "旧会话未确认的页签仍有未读标记");
        assertTrue(GuideAdvancementFocusState.isTabUnread("train"));
        assertTrue(GuideAdvancementFocusState.isTabUnread("regions"));
        assertTrue(GuideAdvancementFocusState.isTabUnread("power"));
    }

    // ---- 重开界面：有未看时每次都跳最新未看（未确认的卡跨界面保留） -----------------------

    @Test
    void reopenAfterUnconfirmedCloseStillFocusesNewestUnseenAndStationaryPointerGuardHolds() {
        // 解锁 [Card2(最新)=survival, Card1=train] → 首次打开。
        GuideAdvancementFocusState.beginSession(List.of(CARD_NEWEST, CARD_MID));
        assertSame(CARD_NEWEST, GuideAdvancementFocusState.current());
        assertTrue(GuideAdvancementFocusState.isTabUnread("survival"));
        assertTrue(GuideAdvancementFocusState.isTabUnread("train"));
        assertEquals(List.of(CARD_NEWEST, CARD_MID), GuideAdvancementFocusState.cards());

        // 首帧：自动居中 Card2（程序定位帧），静止指针压在 Card2 上不误清。
        GuideAdvancementFocusState.beginRenderFrame();
        GuideAdvancementFocusState.markProgrammaticFocus();
        GuideAdvancementFocusState.onHover(CARD_NEWEST);
        GuideAdvancementFocusState.endRenderFrame();
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST), "首帧静止指针不得误清最新未看卡");

        // 玩家没悬停 Card2 直接关闭界面；服务端未读已清空（重开时 unreadNewestFirst 为空）。
        GuideAdvancementFocusState.endSession();
        GuideAdvancementFocusState.beginSession(List.of());
        assertTrue(GuideAdvancementFocusState.isActive(), "服务端未读清空后仍有旧未看卡，重开仍激活聚焦");
        assertSame(CARD_NEWEST, GuideAdvancementFocusState.current(), "重开仍跳最新未看 Card2");
        assertEquals(List.of(CARD_NEWEST, CARD_MID), GuideAdvancementFocusState.cards());
        assertEquals(2, GuideAdvancementFocusState.unseenHighlightCount());
        assertTrue(GuideAdvancementFocusState.isTabUnread("survival"));
        assertTrue(GuideAdvancementFocusState.isTabUnread("train"));

        // 重开首帧：再次自动居中 Card2（markProgrammaticFocus），静止指针首帧不得误清。
        GuideAdvancementFocusState.beginRenderFrame();
        GuideAdvancementFocusState.markProgrammaticFocus();
        GuideAdvancementFocusState.onHover(CARD_NEWEST);
        GuideAdvancementFocusState.endRenderFrame();
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST), "重开首帧静止指针守卫必须生效");

        // 静止滞留多帧仍不清；指针离开再移入才清除 Card2。
        for (int i = 0; i < 5; i++) {
            GuideAdvancementFocusState.beginRenderFrame();
            GuideAdvancementFocusState.onHover(CARD_NEWEST);
            GuideAdvancementFocusState.endRenderFrame();
            assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST), "静止滞留第 " + i + " 帧不得清除");
        }
        GuideAdvancementFocusState.beginRenderFrame();
        GuideAdvancementFocusState.endRenderFrame();
        GuideAdvancementFocusState.beginRenderFrame();
        assertTrue(GuideAdvancementFocusState.onHover(CARD_NEWEST), "移出再移入后 Card2 应被悬停确认清除");
        GuideAdvancementFocusState.endRenderFrame();
        assertFalse(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST));
        assertSame(CARD_MID, GuideAdvancementFocusState.current(), "清掉最新未看后 current() 变为下一张最新未看");
    }

    @Test
    void reopenAfterClearingNewestJumpsToNextNewestUnseenAndUpdatesTabMarkers() {
        // Card2=survival/ice_making 最新，Card1=train/vehicle_armor 次之。
        GuideAdvancementFocusState.beginSession(List.of(CARD_NEWEST, CARD_MID));
        // 玩家悬停确认 Card2（unseenHighlights 剩 [Card1]）。
        GuideAdvancementFocusState.beginRenderFrame();
        assertTrue(GuideAdvancementFocusState.onHover(CARD_NEWEST));
        GuideAdvancementFocusState.endRenderFrame();
        assertEquals(1, GuideAdvancementFocusState.unseenHighlightCount());
        assertEquals(List.of(CARD_MID), GuideAdvancementFocusState.cards());
        assertSame(CARD_MID, GuideAdvancementFocusState.current());
        assertFalse(GuideAdvancementFocusState.isTabUnread("survival"), "Card2 所属页签标记已消");
        assertTrue(GuideAdvancementFocusState.isTabUnread("train"), "Card1 所属页签标记仍在");

        // 关闭界面后重开（服务端未读为空）：自动跳下一张最新未看 Card1；页签标记维持。
        GuideAdvancementFocusState.endSession();
        GuideAdvancementFocusState.beginSession(List.of());
        assertTrue(GuideAdvancementFocusState.isActive());
        assertSame(CARD_MID, GuideAdvancementFocusState.current(), "重开自动跳转到 Card1（当前最新未看）");
        assertEquals(List.of(CARD_MID), GuideAdvancementFocusState.cards());
        assertFalse(GuideAdvancementFocusState.isTabUnread("survival"));
        assertTrue(GuideAdvancementFocusState.isTabUnread("train"));

        // 重开首帧居中的是 Card1：静止指针守卫作用于 Card1，移出再移入后清除。
        GuideAdvancementFocusState.beginRenderFrame();
        GuideAdvancementFocusState.markProgrammaticFocus();
        GuideAdvancementFocusState.onHover(CARD_MID);
        GuideAdvancementFocusState.endRenderFrame();
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_MID), "重开首帧静止指针不得误清 Card1");
        GuideAdvancementFocusState.beginRenderFrame();
        GuideAdvancementFocusState.endRenderFrame();
        GuideAdvancementFocusState.beginRenderFrame();
        assertTrue(GuideAdvancementFocusState.onHover(CARD_MID));
        GuideAdvancementFocusState.endRenderFrame();
        assertFalse(GuideAdvancementFocusState.isAwaitingHover(CARD_MID));
        assertEquals(0, GuideAdvancementFocusState.unseenHighlightCount());
        assertNull(GuideAdvancementFocusState.current());
        assertFalse(GuideAdvancementFocusState.isActive());
    }

    @Test
    void reopenAfterAllClearedDoesNotFocusAndAllTabMarkersAreGone() {
        GuideAdvancementFocusState.beginSession(List.of(CARD_NEWEST, CARD_MID));
        // 依次悬停清除全部未看卡：Card2 -> Card1。
        GuideAdvancementFocusState.beginRenderFrame();
        assertTrue(GuideAdvancementFocusState.onHover(CARD_NEWEST));
        GuideAdvancementFocusState.endRenderFrame();
        GuideAdvancementFocusState.beginRenderFrame();
        assertTrue(GuideAdvancementFocusState.onHover(CARD_MID));
        GuideAdvancementFocusState.endRenderFrame();
        assertEquals(0, GuideAdvancementFocusState.unseenHighlightCount());
        assertNull(GuideAdvancementFocusState.current());
        assertFalse(GuideAdvancementFocusState.isActive());

        // 关闭界面后重开（服务端未读为空）：没有未看卡 → 不激活聚焦（界面停留在默认生存选项卡）。
        GuideAdvancementFocusState.endSession();
        GuideAdvancementFocusState.beginSession(List.of());
        assertFalse(GuideAdvancementFocusState.isActive(), "全清完后重开不再激活聚焦");
        assertNull(GuideAdvancementFocusState.current(), "全清完后重开 current() 为 null（不跳转）");
        assertEquals(0, GuideAdvancementFocusState.count());
        assertTrue(GuideAdvancementFocusState.cards().isEmpty());
        for (String tab : List.of("survival", "train", "regions", "power", "threats")) {
            assertFalse(GuideAdvancementFocusState.isTabUnread(tab), "全清完后 " + tab + " 标记必须消失");
            assertEquals(0, GuideAdvancementFocusState.unseenCountInTab(tab));
        }

        // 之后新解锁一张，重开照常跳这张新的最新未看卡。
        GuideAdvancementFocusState.endSession();
        GuideAdvancementFocusState.beginSession(List.of(CARD_EXTRA));
        assertTrue(GuideAdvancementFocusState.isActive());
        assertSame(CARD_EXTRA, GuideAdvancementFocusState.current());
        assertTrue(GuideAdvancementFocusState.isTabUnread("power"));
    }

    @Test
    void logoutClearsUnseenHighlightsSoReopenDoesNotFocus() {
        GuideAdvancementFocusState.beginSession(List.of(CARD_NEWEST, CARD_MID));
        assertTrue(GuideAdvancementFocusState.isActive());
        GuideAdvancementFocusState.endSession();
        GuideAdvancementFocusState.onLogout();
        assertEquals(0, GuideAdvancementFocusState.unseenHighlightCount());
        assertTrue(GuideAdvancementFocusState.cards().isEmpty());
        assertNull(GuideAdvancementFocusState.current());
        assertFalse(GuideAdvancementFocusState.isActive());
        assertFalse(GuideAdvancementFocusState.isTabUnread("survival"));
        assertFalse(GuideAdvancementFocusState.isTabUnread("train"));
        // 登出后重开（无未读）：不跳转。
        GuideAdvancementFocusState.beginSession(List.of());
        assertFalse(GuideAdvancementFocusState.isActive());
        assertNull(GuideAdvancementFocusState.current());
    }

    // ---- 悬停确认高亮（静止指针守卫） ----------------------------------------------------

    @Test
    void newestCardHighlightSurvivesStationaryPointerAtViewportCenterUntilLeaveAndReenter() {
        GuideAdvancementFocusState.beginSession(List.of(CARD_NEWEST, CARD_MID, CARD_OLDEST));

        // 首帧：打开自动居中最新解锁卡（dimblend$focusCard 成功 → markProgrammaticFocus），静止指针正好在卡片中心。
        GuideAdvancementFocusState.beginRenderFrame();
        GuideAdvancementFocusState.markProgrammaticFocus();
        GuideAdvancementFocusState.onHover(CARD_NEWEST);
        GuideAdvancementFocusState.endRenderFrame();
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST), "定位首帧静止指针不得误清最新卡高亮");

        // 后续多帧保持静止悬停：仍不清除。
        for (int i = 0; i < 10; i++) {
            GuideAdvancementFocusState.beginRenderFrame();
            GuideAdvancementFocusState.onHover(CARD_NEWEST);
            GuideAdvancementFocusState.endRenderFrame();
            assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST),
                    "静止悬停第 " + i + " 帧不得清除最新卡高亮");
        }
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_MID));
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_OLDEST));

        // 指针移出（某帧没有任何 hover）：高亮仍保留。
        GuideAdvancementFocusState.beginRenderFrame();
        GuideAdvancementFocusState.endRenderFrame();
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST), "指针移出不应清除高亮");

        // 移出后再移入：只清除被移入的这一张；其它未读卡及其页签标记继续保留。
        GuideAdvancementFocusState.beginRenderFrame();
        assertTrue(GuideAdvancementFocusState.onHover(CARD_NEWEST), "移出再移入后最新卡应被悬停确认清除");
        GuideAdvancementFocusState.endRenderFrame();
        assertFalse(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST));
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_MID));
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_OLDEST));
        assertEquals(2, GuideAdvancementFocusState.unseenHighlightCount());
        assertFalse(GuideAdvancementFocusState.isTabUnread("survival"));
        assertTrue(GuideAdvancementFocusState.isTabUnread("train"));
        assertTrue(GuideAdvancementFocusState.isTabUnread("regions"));
    }

    /**
     * 单卡打开自动居中 + 指针固定在视口中心：首帧及后续静止悬停都不会清除该卡；指针移出再移入后该卡才被清除。
     */
    @Test
    void stationaryPointerAtViewportCenterNeverClearsSingleCardOnOpenUntilPointerLeavesAndReenters() {
        GuideAdvancementFocusState.beginSession(List.of(CARD_NEWEST));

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
        assertFalse(GuideAdvancementFocusState.isTabUnread("survival"));
    }

    /** 程序定位首帧指针本来不在任何卡上时，首帧结束后 suppressedUntilLeave 为空：下一帧直接移入该高亮卡立即清除。 */
    @Test
    void hoverEnteringAfterProgrammaticFocusFrameClearsImmediatelyWhenPointerWasNotOnCard() {
        GuideAdvancementFocusState.beginSession(List.of(CARD_NEWEST));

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

    @Test
    void directHoverWithoutProgrammaticFocusClearsOnlyTheHoveredCard() {
        GuideAdvancementFocusState.beginSession(List.of(CARD_NEWEST, CARD_MID, CARD_OLDEST));

        // 普通帧上的真实悬停（无程序定位标记）：立即确认，只清它自己，其余两张继续高亮。
        GuideAdvancementFocusState.beginRenderFrame();
        assertTrue(GuideAdvancementFocusState.onHover(CARD_MID));
        GuideAdvancementFocusState.endRenderFrame();
        assertFalse(GuideAdvancementFocusState.isAwaitingHover(CARD_MID));
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST));
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_OLDEST));
        assertEquals(2, GuideAdvancementFocusState.unseenHighlightCount());

        // 重复悬停 / 空 id / 不在集合里的卡片：返回 false，不影响其余高亮。
        GuideAdvancementFocusState.beginRenderFrame();
        assertFalse(GuideAdvancementFocusState.onHover(CARD_MID));
        assertFalse(GuideAdvancementFocusState.onHover(null));
        assertFalse(GuideAdvancementFocusState.onHover(CARD_EXTRA));
        GuideAdvancementFocusState.endRenderFrame();
        assertEquals(2, GuideAdvancementFocusState.unseenHighlightCount());

        GuideAdvancementFocusState.beginRenderFrame();
        assertTrue(GuideAdvancementFocusState.onHover(CARD_NEWEST));
        assertTrue(GuideAdvancementFocusState.onHover(CARD_OLDEST));
        GuideAdvancementFocusState.endRenderFrame();
        assertFalse(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST));
        assertFalse(GuideAdvancementFocusState.isAwaitingHover(CARD_OLDEST));
        assertEquals(0, GuideAdvancementFocusState.unseenHighlightCount());
    }

    /**
     * 首帧定位时静止指针压在最新卡上（仅最新卡被抑制）：直接移去另一张高亮卡可立即清除另一张，
     * 最新卡继续高亮；再移回最新卡时只清除最新卡。
     */
    @Test
    void movingPointerDirectlyFromSuppressedNewestCardToAnotherCardClearsOnlyThatOtherCard() {
        GuideAdvancementFocusState.beginSession(List.of(CARD_NEWEST, CARD_MID));

        // 首帧定位 CARD_NEWEST（指针静止在中心）。
        GuideAdvancementFocusState.beginRenderFrame();
        GuideAdvancementFocusState.markProgrammaticFocus();
        GuideAdvancementFocusState.onHover(CARD_NEWEST);
        GuideAdvancementFocusState.endRenderFrame();
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST));

        // 下一帧指针直接移去另一张高亮卡（CARD_MID）：立即清除 CARD_MID；CARD_NEWEST 继续高亮。
        GuideAdvancementFocusState.beginRenderFrame();
        assertTrue(GuideAdvancementFocusState.onHover(CARD_MID), "直接移去另一张卡应立即清除该卡");
        GuideAdvancementFocusState.endRenderFrame();
        assertFalse(GuideAdvancementFocusState.isAwaitingHover(CARD_MID));
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST), "首帧被抑制的最新卡未离开过，仍应高亮");

        // 再移回最新卡：此时它已离开 suppressedUntilLeave，只清除它自己。
        GuideAdvancementFocusState.beginRenderFrame();
        assertTrue(GuideAdvancementFocusState.onHover(CARD_NEWEST), "重新移入最新卡才清除最新卡");
        GuideAdvancementFocusState.endRenderFrame();
        assertFalse(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST));
        assertEquals(0, GuideAdvancementFocusState.unseenHighlightCount());
    }

    @Test
    void unseenHighlightsSurviveScreenCloseAndClearOnlyOnLogout() {
        GuideAdvancementFocusState.beginSession(List.of(CARD_NEWEST, CARD_MID));
        GuideAdvancementFocusState.beginRenderFrame();
        assertTrue(GuideAdvancementFocusState.onHover(CARD_NEWEST), "先悬停确认一张");
        GuideAdvancementFocusState.endRenderFrame();

        // 界面关闭（removed）：结束会话，但未悬停确认的卡片高亮与页签标记保留；current() 仍是当前最新未看卡。
        GuideAdvancementFocusState.endSession();
        assertTrue(GuideAdvancementFocusState.isActive(), "关闭界面不清空未看集合，仍有未看卡");
        assertSame(CARD_MID, GuideAdvancementFocusState.current(), "关闭后 current() 仍是当前最新未看卡");
        assertEquals(1, GuideAdvancementFocusState.count());
        assertFalse(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST), "已悬停确认的不能复活");
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_MID), "未悬停确认的卡片重开界面后仍高亮");
        assertFalse(GuideAdvancementFocusState.isTabUnread("survival"));
        assertTrue(GuideAdvancementFocusState.isTabUnread("train"), "train 页签未读标记跨界面关闭保留");

        // 重开界面（新会话）：旧的未确认高亮 + 新卡片都在；已确认的仍不在。
        GuideAdvancementFocusState.beginSession(List.of(CARD_EXTRA));
        assertSame(CARD_EXTRA, GuideAdvancementFocusState.current());
        assertEquals(2, GuideAdvancementFocusState.unseenHighlightCount());
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_MID));
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_EXTRA));
        assertFalse(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST));
        assertTrue(GuideAdvancementFocusState.isTabUnread("power"));

        // 未悬停确认前关闭界面多次也不丢。
        GuideAdvancementFocusState.endSession();
        assertEquals(2, GuideAdvancementFocusState.unseenHighlightCount());
        assertTrue(GuideAdvancementFocusState.isTabUnread("train"));
        assertTrue(GuideAdvancementFocusState.isTabUnread("power"));

        // 只有登出才整体清空。
        GuideAdvancementFocusState.onLogout();
        assertEquals(0, GuideAdvancementFocusState.unseenHighlightCount());
        assertFalse(GuideAdvancementFocusState.isAwaitingHover(CARD_MID));
        assertFalse(GuideAdvancementFocusState.isAwaitingHover(CARD_EXTRA));
        assertFalse(GuideAdvancementFocusState.isTabUnread("train"));
        assertFalse(GuideAdvancementFocusState.isTabUnread("power"));
        assertFalse(GuideAdvancementFocusState.isActive());
        assertNull(GuideAdvancementFocusState.current());
    }

    @Test
    void endSessionPreservesAllUnseenHighlightsAndTabMarkers() {
        GuideAdvancementFocusState.beginSession(List.of(CARD_NEWEST, CARD_MID, CARD_OLDEST));

        GuideAdvancementFocusState.endSession();
        assertTrue(GuideAdvancementFocusState.isActive(), "仍有未看卡：重开会继续聚焦最新未看");
        assertSame(CARD_NEWEST, GuideAdvancementFocusState.current(), "未确认任何卡时 current() 仍是最新未看");
        assertEquals(3, GuideAdvancementFocusState.count());
        assertEquals(3, GuideAdvancementFocusState.unseenHighlightCount());
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST));
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_MID));
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_OLDEST));
        assertTrue(GuideAdvancementFocusState.isTabUnread("survival"));
        assertTrue(GuideAdvancementFocusState.isTabUnread("train"));
        assertTrue(GuideAdvancementFocusState.isTabUnread("regions"));
    }

    /** 屏闭 / 重开 / 登出必须清空跨帧瞬态悬停守卫，不能残留旧帧的 suppressedUntilLeave。 */
    @Test
    void endSessionAndLogoutResetTransientHoverSuppression() {
        GuideAdvancementFocusState.beginSession(List.of(CARD_NEWEST));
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
        GuideAdvancementFocusState.beginSession(List.of(CARD_NEWEST, CARD_MID));
        GuideAdvancementFocusState.markProgrammaticFocus(); // 模拟帧间树更新定位留下的捕获标记
        GuideAdvancementFocusState.onLogout();
        assertEquals(0, GuideAdvancementFocusState.unseenHighlightCount());
        GuideAdvancementFocusState.beginSession(List.of(CARD_NEWEST));
        GuideAdvancementFocusState.beginRenderFrame();
        GuideAdvancementFocusState.onHover(CARD_NEWEST);
        GuideAdvancementFocusState.endRenderFrame();
        assertFalse(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST),
                "登出清空后新会话无残留捕获标记，指针移入直接确认");
    }

    // ---- HUD 提示底行宽度：更长的 hint_before 自动撑宽卡片，不裁切、不压按键帽 ------------------

    @Test
    void hudCardWidthAutoExpandsForLongerHintBeforeSoNothingClipsOrOverlapsKeycap() {
        // 按键帽宽度：单字符按键（如 L）取 12px 下限；更宽的键名（如 "Right Shift"）每侧留 3px。
        int keycap = GuideUnreadHud.keycapWidthFor(6);
        assertEquals(12, keycap);
        assertEquals(66, GuideUnreadHud.keycapWidthFor(60));

        // 底行较窄时取最小宽度 140。
        int shortHint = GuideUnreadHud.cardWidthFor(40, 80, 20, keycap, 30);
        assertEquals(140, shortHint);
        // 更长的 hint_before（例如「关键进度已达成 按 」/ "Key advancement! Press "）必须撑宽卡片：
        // HINT_X_OFFSET(6) + hintBeforeWidth + keycapWidth + hintAfterWidth + RIGHT_PADDING(10)。
        int longBefore = GuideUnreadHud.cardWidthFor(40, 80, 120, keycap, 30);
        assertEquals(6 + 120 + 12 + 30 + 10, longBefore, "更长的 hint_before 必须自动撑宽卡片并保留右侧留白");
        assertTrue(longBefore > shortHint);
        // 更长按键名（更宽的键帽）同样撑宽卡片，卡片宽度始终覆盖 hintBefore + 键帽 + hintAfter。
        int withWideKey = GuideUnreadHud.cardWidthFor(40, 80, 120, GuideUnreadHud.keycapWidthFor(60), 30);
        assertEquals(6 + 120 + 66 + 30 + 10, withWideKey, "更宽的键帽也必须撑宽卡片，绝不能与 hint_before 重叠");
        assertTrue(withWideKey > longBefore);
        // 标题行更宽时以标题行为准：TEXT_X_OFFSET(30) + 标题宽 + RIGHT_PADDING(10)。
        int wideTitle = GuideUnreadHud.cardWidthFor(40, 200, 20, keycap, 30);
        assertEquals(30 + 200 + 10, wideTitle);
    }

    // ---- 页签未读标记（isTabUnread / unseenCountInTab） ---------------------------------

    @Test
    void tabUnreadMarkersTrackEveryTabWithUnseenCards() {
        GuideAdvancementFocusState.beginSession(List.of(
                CARD_NEWEST, CARD_SURVIVAL_SECOND, CARD_MID, CARD_OLDEST, CARD_THREATS, CARD_EXTRA));

        // 5 个指南页签同时未读：每个页签的未读计数准确（survival 有 2 张）。
        assertTrue(GuideAdvancementFocusState.isTabUnread("survival"));
        assertEquals(2, GuideAdvancementFocusState.unseenCountInTab("survival"));
        assertTrue(GuideAdvancementFocusState.isTabUnread("train"));
        assertEquals(1, GuideAdvancementFocusState.unseenCountInTab("train"));
        assertTrue(GuideAdvancementFocusState.isTabUnread("regions"));
        assertEquals(1, GuideAdvancementFocusState.unseenCountInTab("regions"));
        assertTrue(GuideAdvancementFocusState.isTabUnread("power"));
        assertEquals(1, GuideAdvancementFocusState.unseenCountInTab("power"));
        assertTrue(GuideAdvancementFocusState.isTabUnread("threats"));
        assertEquals(1, GuideAdvancementFocusState.unseenCountInTab("threats"));
        assertEquals(6, GuideAdvancementFocusState.unseenHighlightCount());

        // 未知 / 非指南页签 / null / 空串：不算未读。
        for (String unknown : Arrays.asList("nonexistent", "", null)) {
            assertFalse(GuideAdvancementFocusState.isTabUnread(unknown), "unknown=" + unknown);
            assertEquals(0, GuideAdvancementFocusState.unseenCountInTab(unknown), "unknown=" + unknown);
        }
    }

    @Test
    void confirmingLastCardInOneTabRemovesOnlyThatTabMarker() {
        GuideAdvancementFocusState.beginSession(List.of(
                CARD_NEWEST, CARD_SURVIVAL_SECOND, CARD_MID, CARD_OLDEST));

        // 悬停确认 survival 第 1 张：该页签还剩 1 张未读，标记保留。
        GuideAdvancementFocusState.beginRenderFrame();
        assertTrue(GuideAdvancementFocusState.onHover(CARD_NEWEST));
        GuideAdvancementFocusState.endRenderFrame();
        assertTrue(GuideAdvancementFocusState.isTabUnread("survival"), "页签还剩 1 张未读，标记不能提前消失");
        assertEquals(1, GuideAdvancementFocusState.unseenCountInTab("survival"));
        assertTrue(GuideAdvancementFocusState.isTabUnread("train"));
        assertTrue(GuideAdvancementFocusState.isTabUnread("regions"));

        // 确认 survival 最后一张：仅 survival 页签标记消失，其它仍有未读的页签继续保留。
        GuideAdvancementFocusState.beginRenderFrame();
        assertTrue(GuideAdvancementFocusState.onHover(CARD_SURVIVAL_SECOND));
        GuideAdvancementFocusState.endRenderFrame();
        assertFalse(GuideAdvancementFocusState.isTabUnread("survival"));
        assertEquals(0, GuideAdvancementFocusState.unseenCountInTab("survival"));
        assertTrue(GuideAdvancementFocusState.isTabUnread("train"));
        assertEquals(1, GuideAdvancementFocusState.unseenCountInTab("train"));
        assertTrue(GuideAdvancementFocusState.isTabUnread("regions"));
        assertEquals(1, GuideAdvancementFocusState.unseenCountInTab("regions"));
        assertEquals(2, GuideAdvancementFocusState.unseenHighlightCount());

        // 其它页签各自确认最后一张后才依次消失。
        GuideAdvancementFocusState.beginRenderFrame();
        assertTrue(GuideAdvancementFocusState.onHover(CARD_MID));
        GuideAdvancementFocusState.endRenderFrame();
        assertFalse(GuideAdvancementFocusState.isTabUnread("train"));
        assertTrue(GuideAdvancementFocusState.isTabUnread("regions"));

        GuideAdvancementFocusState.beginRenderFrame();
        assertTrue(GuideAdvancementFocusState.onHover(CARD_OLDEST));
        GuideAdvancementFocusState.endRenderFrame();
        assertFalse(GuideAdvancementFocusState.isTabUnread("regions"));
        assertEquals(0, GuideAdvancementFocusState.unseenHighlightCount());
        assertFalse(GuideAdvancementFocusState.isTabUnread("survival"));
    }

    @Test
    void logoutClearsAllTabUnreadMarkersAfterScreenClose() {
        GuideAdvancementFocusState.beginSession(List.of(
                CARD_NEWEST, CARD_MID, CARD_OLDEST, CARD_EXTRA, CARD_THREATS));
        List<String> allTabs = List.of("survival", "train", "regions", "power", "threats");
        for (String tab : allTabs) {
            assertTrue(GuideAdvancementFocusState.isTabUnread(tab), tab);
        }

        // 不确认任何卡直接关界面（endSession）：5 个页签标记全部保留。
        GuideAdvancementFocusState.endSession();
        for (String tab : allTabs) {
            assertTrue(GuideAdvancementFocusState.isTabUnread(tab), "关闭界面后 " + tab + " 标记必须保留");
        }

        // 登出：全部清空。
        GuideAdvancementFocusState.onLogout();
        for (String tab : allTabs) {
            assertFalse(GuideAdvancementFocusState.isTabUnread(tab), "登出后 " + tab + " 标记必须清空");
            assertEquals(0, GuideAdvancementFocusState.unseenCountInTab(tab), "登出后 " + tab + " 计数归零");
        }
        assertEquals(0, GuideAdvancementFocusState.unseenHighlightCount());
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
        assertEquals(358, maxSurvivalX, "survival 末列 widgetX（col 8 sewing_table -> floor(8*1.6*28)=358）");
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
    void awaitingHighlightAlphaStaysWithinItsBand() {
        long period = GuideAdvancementFocusMath.PULSE_PERIOD_MS;
        // 等待悬停确认的高亮环 / 页签未读角标：170..255，始终明亮醒目。
        assertEquals(170, GuideAdvancementFocusMath.awaitingHighlightAlpha(0L));
        assertEquals(255, GuideAdvancementFocusMath.awaitingHighlightAlpha(period / 2));
        for (long t = 0; t < period * 2; t += 53L) {
            int awaiting = GuideAdvancementFocusMath.awaitingHighlightAlpha(t);
            assertTrue(awaiting >= 170 && awaiting <= 255, "awaiting alpha in [170,255]: " + awaiting);
        }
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

    // ---- 第一页页签未读标记几何 / 配色 ---------------------------------------------------

    @Test
    void tabUnreadMarkerAnchorsAtTopRightOfAboveTabAndAvoidsMiddleIcon() {
        // 原版 ABOVE 页签：28×32，槽位步进 32px，顶边在窗口上方 28px（y = guiTop - 28）；图标在 (+6, +9) 16×16。
        assertEquals(28, GuideAdvancementFocusMath.TAB_ABOVE_WIDTH);
        assertEquals(32, GuideAdvancementFocusMath.TAB_ABOVE_HEIGHT);
        assertEquals(32, GuideAdvancementFocusMath.TAB_ABOVE_STRIDE);
        assertEquals(-28, GuideAdvancementFocusMath.TAB_ABOVE_TOP);
        assertEquals(8, GuideAdvancementFocusMath.TAB_ABOVE_MAX_SLOTS);
        assertEquals(6, GuideAdvancementFocusMath.TAB_ABOVE_ICON_X);
        assertEquals(9, GuideAdvancementFocusMath.TAB_ABOVE_ICON_Y);
        assertEquals(16, GuideAdvancementFocusMath.TAB_ICON_SIZE);
        assertEquals(7, GuideAdvancementFocusMath.TAB_UNREAD_MARKER_SIZE);

        int guiLeft = 100;
        int guiTop = 50;
        for (int index = 0; index < 5; index++) {
            int tabX = guiLeft + 32 * index;
            int tabY = guiTop - 28;
            GuideAdvancementFocusMath.TabUnreadMarker marker =
                    GuideAdvancementFocusMath.tabUnreadMarker(guiLeft, guiTop, index);
            assertEquals(7, marker.size(), "slot " + index);
            assertEquals(tabX + 28 - 2 - 7, marker.x(), "slot " + index);
            assertEquals(tabY + 2, marker.y(), "slot " + index);
            assertEquals(marker.x() + marker.size(), marker.right());
            assertEquals(marker.y() + marker.size(), marker.bottom());
            // 完全落在页签外框内：不越过右上角。
            assertTrue(marker.x() >= tabX && marker.right() <= tabX + 28, "slot " + index);
            assertTrue(marker.y() >= tabY && marker.bottom() <= tabY + 32, "slot " + index);
            // 确实在右上角：右半边、上半部。
            assertTrue(marker.x() >= tabX + 28 / 2, "slot " + index);
            assertTrue(marker.bottom() <= tabY + 32 / 2, "slot " + index);
            // 不遮挡中间 16×16 物品图标（图标占 [tabX+6, tabX+22) × [tabY+9, tabY+25)）。
            int iconLeft = tabX + GuideAdvancementFocusMath.TAB_ABOVE_ICON_X;
            int iconTop = tabY + GuideAdvancementFocusMath.TAB_ABOVE_ICON_Y;
            int iconRight = iconLeft + GuideAdvancementFocusMath.TAB_ICON_SIZE;
            int iconBottom = iconTop + GuideAdvancementFocusMath.TAB_ICON_SIZE;
            boolean overlapsIcon = marker.x() < iconRight && marker.right() > iconLeft
                    && marker.y() < iconBottom && marker.bottom() > iconTop;
            assertFalse(overlapsIcon, "未读标记不得遮挡页签图标，slot " + index);
            assertEquals(iconTop, marker.bottom(), "标记底边紧贴图标顶边之上（含描边不压到图标像素）");
        }
        // 越界槽位拒绝（指南页签恒在 ABOVE 槽位 0..4，ABOVE 最多 8 个）。
        assertThrows(IllegalArgumentException.class,
                () -> GuideAdvancementFocusMath.tabUnreadMarker(guiLeft, guiTop, -1));
        assertThrows(IllegalArgumentException.class,
                () -> GuideAdvancementFocusMath.tabUnreadMarker(guiLeft, guiTop,
                        GuideAdvancementFocusMath.TAB_ABOVE_MAX_SLOTS));
        // 槽位 7 是最后一个合法 ABOVE 槽位。
        GuideAdvancementFocusMath.TabUnreadMarker last =
                GuideAdvancementFocusMath.tabUnreadMarker(guiLeft, guiTop, 7);
        assertEquals(guiLeft + 32 * 7 + 19, last.x());
        assertEquals(guiTop - 28 + 2, last.y());
    }

    @Test
    void tabUnreadMarkerPaletteMatchesGuideUnreadHudAmberBadge() {
        // 与 GuideUnreadHud 的 +N 琥珀金徽标统一：琥珀底 0xFFE8A828 / 亮金 0xFFF6D77A / 深色描边 0xFF1B1208。
        assertEquals(0xE8A828, GuideAdvancementFocusMath.TAB_UNREAD_MARKER_FILL_RGB, "琥珀金底色");
        assertEquals(0xF6D77A, GuideAdvancementFocusMath.TAB_UNREAD_MARKER_HIGHLIGHT_RGB, "亮金高光");
        assertEquals(0x1B1208, GuideAdvancementFocusMath.TAB_UNREAD_MARKER_BORDER_RGB, "深色 1px 描边");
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
     * 回归：多张未读打开后，打开首帧的最新解锁卡 widget 尚未到达客户端时 tracker 保持 pending 持续重试；
     * 迟到 widget 到达后只解析最新解锁卡（不切到其它未读卡）；其它卡只保留待悬停确认高亮与页签标记。
     */
    @Test
    void retryTrackerResolvesLateNewestCardAndNeverAdvancesToOtherPendingCards() {
        GuideAdvancementFocusState.beginSession(List.of(CARD_NEWEST, CARD_MID));
        GuideAdvancementFocusTracker tracker = new GuideAdvancementFocusTracker();

        // init() RETURN 武装待定位；最新卡的 widget / 页签还没到客户端 → 保持 pending 持续重试。
        tracker.arm();
        assertTrue(tracker.isPending());
        assertSame(CARD_NEWEST, GuideAdvancementFocusState.current());
        assertEquals(GuideAdvancementFocusTracker.Step.RETRY, tracker.tryStep(false));
        assertEquals(GuideAdvancementFocusTracker.Step.RETRY, tracker.tryStep(false));
        assertEquals(2, tracker.attempts());

        // 迟到的卡片到达（onAddAdvancementTask TAIL）：重试成功 → 结算并清除 pending。
        assertEquals(GuideAdvancementFocusTracker.Step.RESOLVED, tracker.tryStep(true));
        assertFalse(tracker.isPending(), "最新卡到达并定位成功后不再重试");
        assertSame(CARD_NEWEST, GuideAdvancementFocusState.current(), "始终只定位最新解锁卡");
        assertEquals(GuideAdvancementFocusTracker.Step.IDLE, tracker.tryStep(true), "成功后不再重复定位");

        // 另一张未读卡不会成为定位目标（不再自动轮播），只保留待悬停确认高亮与页签标记。
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST));
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_MID));
        assertEquals(2, GuideAdvancementFocusState.unseenHighlightCount());
        assertTrue(GuideAdvancementFocusState.isTabUnread("survival"));
        assertTrue(GuideAdvancementFocusState.isTabUnread("train"));
        assertTrue(GuideAdvancementFocusState.acknowledgeHover(CARD_MID), "非最新卡可按悬停确认清除");
        assertFalse(GuideAdvancementFocusState.isTabUnread("train"));
        assertTrue(GuideAdvancementFocusState.isTabUnread("survival"));
    }

    // ---- Blocking #6 回归：重连持久化 / 开界面期间解锁 / 清完最后一张重开 ----------------------

    /**
     * 纯逻辑双端夹具：服务端持久化 UNREAD（最旧在前）+ 单卡 ack 协议 + S2C 同步路由 + HUD 状态机。
     * 模拟的真实链路与生产一致：
     * <ul>
     *   <li>解锁 / 撤销：服务端改 UNREAD 后下发 {@code guide_unread_sync}（unlock=true，revoke=false）；</li>
     *   <li>登录：{@code onLoggedIn} 下发 animateReplace=false 的权威同步（水合 FocusState + HUD）；</li>
     *   <li>打开界面：{@code onAdvancementsScreenInit} 只快照开会话 + 收起 HUD，不发任何包；</li>
     *   <li>悬停确认：FocusState 回调 = {@code GuideUnreadClient.acknowledgeCard}（清 HUD 残留 + 发单卡 ack 包），
     *       服务端收到后只移除该 cardId。</li>
     * </ul>
     */
    private static final class ServerClientHarness {
        GuideUnreadData serverUnread = GuideUnreadData.EMPTY;
        final GuideToastHudState hud = new GuideToastHudState();
        final List<ResourceLocation> sentAckPackets = new ArrayList<>();

        ServerClientHarness() {
            GuideAdvancementFocusState.setAcknowledgeCallback(cardId -> {
                sentAckPackets.add(cardId);
                hud.acknowledge(cardId, 1L);
                serverUnread = GuideUnreadNetwork.acknowledge(serverUnread, cardId);
            });
        }

        /** 服务端解锁新卡（onAdvancementEarn）：写入持久队列并下发 animateReplace=true 同步。 */
        void earn(ResourceLocation... cards) {
            for (ResourceLocation card : cards) {
                serverUnread = serverUnread.plus(card);
                deliverSync(true);
            }
        }

        /** 服务端撤销成就后（onAdvancementProgress REVOKE）：移除并下发 animateReplace=false 同步。 */
        void revoke(ResourceLocation card) {
            serverUnread = serverUnread.without(card);
            deliverSync(false);
        }

        /** S2C guide_unread_sync → GuideUnreadHud.onSync 的客户端路由（含 Blocking #4 pendingAcks 过滤）。 */
        void deliverSync(boolean animateReplace) {
            List<ResourceLocation> oldestFirst = serverUnread.unread();
            List<ResourceLocation> newestFirst = GuideUnreadHud.newestFirst(oldestFirst);
            if (animateReplace) {
                GuideAdvancementFocusState.mergeUnlocked(newestFirst);
            } else {
                GuideAdvancementFocusState.syncFromServer(newestFirst);
            }
            hud.sync(GuideAdvancementFocusState.withoutPendingAcks(oldestFirst), animateReplace, 1L);
        }

        /** 登录 / 重连：服务端 onLoggedIn 下发权威同步（animateReplace=false）。 */
        void login() {
            deliverSync(false);
        }

        /** 登出：客户端清空全部内存状态（服务端持久化 UNREAD 不受影响）。 */
        void logout() {
            GuideAdvancementFocusState.onLogout();
            hud.onLogout();
        }

        /** 打开成就界面（init 确认后）：快照未读开会话 + 只收起 HUD，不向服务端发任何包。 */
        void openScreen() {
            GuideAdvancementFocusState.beginSession(GuideUnreadHud.newestFirst(hud.unread()));
            hud.onAdvancementsOpened(1L);
        }

        void closeScreen() {
            GuideAdvancementFocusState.endSession();
        }

        /** 普通帧上的真实悬停（非程序定位帧）。 */
        boolean hoverConfirm(ResourceLocation cardId) {
            GuideAdvancementFocusState.beginRenderFrame();
            boolean removed = GuideAdvancementFocusState.onHover(cardId);
            GuideAdvancementFocusState.endRenderFrame();
            return removed;
        }
    }

    @Test
    void reconnectAfterOpeningWithoutHoverKeepsBothCardsHighlightedMarkedAndFocused() {
        ServerClientHarness harness = new ServerClientHarness();
        // 解锁两张卡：CARD_MID 先、CARD_NEWEST 最新。
        harness.earn(CARD_MID, CARD_NEWEST);
        assertEquals(List.of(CARD_NEWEST, CARD_MID), GuideAdvancementFocusState.cards());

        // 打开界面但不悬停：只收起 HUD，不删任何未读（客户端或服务端）。
        harness.openScreen();
        assertEquals(List.of(CARD_NEWEST, CARD_MID), GuideAdvancementFocusState.cards(),
                "打开界面不得移除任何未悬停确认的卡");
        assertTrue(harness.hud.unread().isEmpty(), "打开界面只收起左上 HUD");
        assertEquals(List.of(CARD_MID, CARD_NEWEST), harness.serverUnread.unread(),
                "打开界面不得清空服务端持久未读");
        assertTrue(harness.sentAckPackets.isEmpty(), "打开界面不得发送任何清空/ack 包");
        harness.closeScreen();

        // 登出：客户端内存清空；服务端 UNREAD 仍在。
        harness.logout();
        assertEquals(0, GuideAdvancementFocusState.unseenHighlightCount());
        assertTrue(harness.hud.unread().isEmpty());

        // 重连收到服务端权威同步：两张未确认卡重新水合为待悬停高亮 + 页签标记。
        harness.login();
        assertTrue(GuideAdvancementFocusState.isActive());
        assertSame(CARD_NEWEST, GuideAdvancementFocusState.current());
        assertEquals(List.of(CARD_NEWEST, CARD_MID), GuideAdvancementFocusState.cards());
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST));
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_MID));
        assertTrue(GuideAdvancementFocusState.isTabUnread("survival"));
        assertTrue(GuideAdvancementFocusState.isTabUnread("train"));
        assertEquals(List.of(CARD_MID, CARD_NEWEST), harness.hud.unread(), "重连后 HUD 也恢复持久未读");

        // 重开界面：仍高亮两张卡、两个页签都有标记、自动跳转到最新未看卡。
        harness.openScreen();
        assertSame(CARD_NEWEST, GuideAdvancementFocusState.current(), "重开仍跳最新未看卡");
        assertEquals(2, GuideAdvancementFocusState.unseenHighlightCount());
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST));
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_MID));
        assertTrue(GuideAdvancementFocusState.isTabUnread("survival"));
        assertTrue(GuideAdvancementFocusState.isTabUnread("train"));
        assertTrue(harness.sentAckPackets.isEmpty(), "重开界面同样不得发包");
    }

    @Test
    void hoverAckRemovesOnlyThatCardOnServerAndSurvivesRelog() {
        ServerClientHarness harness = new ServerClientHarness();
        harness.earn(CARD_MID, CARD_NEWEST);
        harness.openScreen();

        // 首帧程序定位最新卡：静止指针悬停被守卫拦截，不发单卡 ack。
        GuideAdvancementFocusState.beginRenderFrame();
        GuideAdvancementFocusState.markProgrammaticFocus();
        assertFalse(GuideAdvancementFocusState.onHover(CARD_NEWEST));
        GuideAdvancementFocusState.endRenderFrame();
        assertTrue(harness.sentAckPackets.isEmpty(), "静止指针守卫拦截时绝不能发单卡 ack");
        assertEquals(List.of(CARD_MID, CARD_NEWEST), harness.serverUnread.unread());

        // 指针离开再移入：真实悬停确认 CARD_NEWEST → 只发这一张的单卡 ack。
        GuideAdvancementFocusState.beginRenderFrame();
        GuideAdvancementFocusState.endRenderFrame();
        assertTrue(harness.hoverConfirm(CARD_NEWEST), "移出再移入后应确认该卡");

        assertEquals(List.of(CARD_NEWEST), harness.sentAckPackets, "悬停确认只发被确认卡的单卡 ack");
        assertEquals(List.of(CARD_MID), harness.serverUnread.unread(), "服务端只删第 1 张，第 2 张保留");
        assertFalse(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST));
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_MID));
        assertSame(CARD_MID, GuideAdvancementFocusState.current(), "确认后改聚焦下一张最新未看卡");
        assertFalse(GuideAdvancementFocusState.isTabUnread("survival"), "已确认卡页签标记消失");
        assertTrue(GuideAdvancementFocusState.isTabUnread("train"), "未确认卡页签标记保留");

        // 登出重连：仅剩第 2 张，带高亮、页签标记且重开直接跳它。
        harness.closeScreen();
        harness.logout();
        harness.login();
        assertEquals(List.of(CARD_MID), GuideAdvancementFocusState.cards());
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_MID));
        assertFalse(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST));
        assertSame(CARD_MID, GuideAdvancementFocusState.current());
        assertFalse(GuideAdvancementFocusState.isTabUnread("survival"));
        assertTrue(GuideAdvancementFocusState.isTabUnread("train"));

        harness.openScreen();
        assertSame(CARD_MID, GuideAdvancementFocusState.current(), "重开直接跳剩余的第 2 张");
        assertEquals(1, GuideAdvancementFocusState.unseenHighlightCount());
        assertTrue(GuideAdvancementFocusState.isTabUnread("train"));
        assertFalse(GuideAdvancementFocusState.isTabUnread("survival"));
        assertEquals(List.of(CARD_NEWEST), harness.sentAckPackets, "重开界面不补发任何 ack");
    }

    @Test
    void unlockWhileScreenIsOpenImmediatelyEntersUnseenHighlightsAndTabMarkers() {
        ServerClientHarness harness = new ServerClientHarness();
        harness.login(); // 无未读权威同步
        assertFalse(GuideAdvancementFocusState.isActive());
        harness.openScreen();
        assertFalse(GuideAdvancementFocusState.isActive(), "没有未读卡时不激活聚焦");

        // 界面开着时解锁新卡（animateReplace=true）：立刻进入 unseenHighlights 与页签未读标记。
        harness.earn(CARD_NEWEST);
        assertTrue(GuideAdvancementFocusState.isActive(), "界面开着时新解锁的卡必须立刻进入未看集合");
        assertSame(CARD_NEWEST, GuideAdvancementFocusState.current());
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST));
        assertTrue(GuideAdvancementFocusState.isTabUnread("survival"));

        harness.earn(CARD_MID);
        assertSame(CARD_MID, GuideAdvancementFocusState.current(), "最新解锁卡排最前");
        assertEquals(List.of(CARD_MID, CARD_NEWEST), GuideAdvancementFocusState.cards());
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST), "旧未看卡继续高亮");
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_MID));
        assertTrue(GuideAdvancementFocusState.isTabUnread("train"));
        assertTrue(GuideAdvancementFocusState.isTabUnread("survival"));

        // 关界面重开（服务端权威同步仍含两张）：两张仍高亮、两页签仍有标记、跳最新。
        harness.closeScreen();
        harness.logout();
        harness.login();
        harness.openScreen();
        assertSame(CARD_MID, GuideAdvancementFocusState.current());
        assertEquals(2, GuideAdvancementFocusState.unseenHighlightCount());
        assertTrue(GuideAdvancementFocusState.isTabUnread("train"));
        assertTrue(GuideAdvancementFocusState.isTabUnread("survival"));
    }

    @Test
    void clearingLastCardThenReopenDoesNotJumpAndAllTabMarkersAreGone() {
        ServerClientHarness harness = new ServerClientHarness();
        harness.earn(CARD_MID, CARD_NEWEST);
        harness.openScreen();

        // 依次悬停确认两张：每张各发一条单卡 ack，服务端逐张移除。
        assertTrue(harness.hoverConfirm(CARD_NEWEST));
        assertTrue(harness.hoverConfirm(CARD_MID));
        assertEquals(List.of(CARD_NEWEST, CARD_MID), harness.sentAckPackets);
        assertTrue(harness.serverUnread.isEmpty(), "服务端最后一张也按单卡 ack 移除");
        assertEquals(0, GuideAdvancementFocusState.unseenHighlightCount());
        assertNull(GuideAdvancementFocusState.current());
        assertFalse(GuideAdvancementFocusState.isActive());

        // 清完最后一张后登出重连（服务端权威同步为空）再重开：不跳转、所有页签无标记。
        harness.closeScreen();
        harness.logout();
        harness.login();
        assertFalse(GuideAdvancementFocusState.isActive(), "清完最后一张后重开不再激活聚焦");
        assertNull(GuideAdvancementFocusState.current(), "清完最后一张后重开不跳转");
        assertEquals(0, GuideAdvancementFocusState.unseenHighlightCount());
        for (String tab : List.of("survival", "train", "regions", "power", "threats")) {
            assertFalse(GuideAdvancementFocusState.isTabUnread(tab), "清完后 " + tab + " 选项卡无标记");
            assertEquals(0, GuideAdvancementFocusState.unseenCountInTab(tab));
        }
        harness.openScreen();
        assertFalse(GuideAdvancementFocusState.isActive());
        assertNull(GuideAdvancementFocusState.current());
        assertEquals(List.of(CARD_NEWEST, CARD_MID), harness.sentAckPackets, "重开面板不得再补发 ack");
    }

    @Test
    void authoritativeSyncRemovesRevokedCardHighlightsAndTabMarkerCleanly() {
        ServerClientHarness harness = new ServerClientHarness();
        harness.earn(CARD_MID, CARD_NEWEST);
        harness.openScreen();
        assertTrue(GuideAdvancementFocusState.isTabUnread("survival"));

        // 撤销 CARD_NEWEST（animateReplace=false 权威同步）：客户端干净移除该卡高亮与页签标记。
        harness.revoke(CARD_NEWEST);
        assertEquals(List.of(CARD_MID), GuideAdvancementFocusState.cards());
        assertFalse(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST));
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_MID));
        assertFalse(GuideAdvancementFocusState.isTabUnread("survival"));
        assertTrue(GuideAdvancementFocusState.isTabUnread("train"));
        assertSame(CARD_MID, GuideAdvancementFocusState.current());
        assertTrue(harness.sentAckPackets.isEmpty(), "权威同步移除不得误发 ack");
    }

    // ---- Blocking #4 回归：交错在途包（过期新解锁同步复活刚确认旧卡） ------------------------------

    /**
     * 交错在途包双端夹具：悬停确认产生的 C2S ack 先进入服务端待处理队列（模拟服务端尚未处理），
     * 只有显式 {@link #serverProcessNextAck()} 才按真实服务端行为移除并回发 animateReplace=false 的权威同步；
     * S2C 同步按 {@code GuideUnreadHud.onSync} 路由（先水合聚焦状态，再用 {@code withoutPendingAcks} 过滤后更新 HUD），
     * 并模拟界面打开时 HUD obscured（屏幕打开期间 HUD 收起、不弹窗）。
     */
    private static final class InFlightAckHarness {
        GuideUnreadData serverUnread = GuideUnreadData.EMPTY;
        final GuideToastHudState hud = new GuideToastHudState();
        final List<ResourceLocation> sentAckPackets = new ArrayList<>();
        final List<ResourceLocation> serverPendingAcks = new ArrayList<>();
        final List<GuideUnreadSyncPayload> sentSyncPackets = new ArrayList<>();
        boolean screenOpen;

        InFlightAckHarness() {
            GuideAdvancementFocusState.setAcknowledgeCallback(cardId -> {
                sentAckPackets.add(cardId);
                serverPendingAcks.add(cardId);
                hud.acknowledge(cardId, 1L);
            });
        }

        void serverSetUnread(ResourceLocation... cards) {
            GuideUnreadData data = GuideUnreadData.EMPTY;
            for (ResourceLocation card : cards) {
                data = data.plus(card);
            }
            serverUnread = data;
        }

        /** 服务端解锁新卡（onAdvancementEarn）：写入持久队列并下发 animateReplace=true 同步。 */
        void serverEarn(ResourceLocation... cards) {
            for (ResourceLocation card : cards) {
                serverUnread = serverUnread.plus(card);
                serverSendSync(true);
            }
        }

        void serverSendSync(boolean animateReplace) {
            GuideUnreadSyncPayload payload = new GuideUnreadSyncPayload(serverUnread.unread(), animateReplace);
            sentSyncPackets.add(payload);
            clientReceiveSync(payload);
        }

        /**
         * 服务端处理最早一条在途单卡 ack（对应 GuideUnreadNetwork.acknowledge(ServerPlayer, cardId)）：
         * 从持久未读移除该卡，并无论是否变化都回发 animateReplace=false 的权威同步。
         */
        void serverProcessNextAck() {
            ResourceLocation cardId = serverPendingAcks.remove(0);
            serverUnread = GuideUnreadNetwork.acknowledge(serverUnread, cardId);
            serverSendSync(false);
        }

        /** S2C guide_unread_sync → GuideUnreadHud.onSync 的客户端路由（含 pendingAcks 过滤）。 */
        void clientReceiveSync(GuideUnreadSyncPayload payload) {
            hud.setObscured(1L, screenOpen);
            List<ResourceLocation> newestFirst = GuideUnreadHud.newestFirst(payload.unread());
            if (payload.animateReplace()) {
                GuideAdvancementFocusState.mergeUnlocked(newestFirst);
            } else {
                GuideAdvancementFocusState.syncFromServer(newestFirst);
            }
            hud.sync(GuideAdvancementFocusState.withoutPendingAcks(payload.unread()),
                    payload.animateReplace(), 1L);
        }

        void login() {
            clientReceiveSync(new GuideUnreadSyncPayload(serverUnread.unread(), false));
        }

        void logout() {
            GuideAdvancementFocusState.onLogout();
            hud.onLogout();
        }

        void openScreen() {
            screenOpen = true;
            GuideAdvancementFocusState.beginSession(GuideUnreadHud.newestFirst(hud.unread()));
            hud.setObscured(1L, true);
            hud.onAdvancementsOpened(1L);
        }

        void closeScreen() {
            screenOpen = false;
            GuideAdvancementFocusState.endSession();
            hud.setObscured(1L, false);
        }

        boolean hoverConfirm(ResourceLocation cardId) {
            GuideAdvancementFocusState.beginRenderFrame();
            boolean removed = GuideAdvancementFocusState.onHover(cardId);
            GuideAdvancementFocusState.endRenderFrame();
            return removed;
        }
    }

    @Test
    void staleUnlockSyncDuringInFlightAckDoesNotResurrectConfirmedCardAndPostAckSyncSettlesPending() {
        InFlightAckHarness harness = new InFlightAckHarness();
        harness.serverSetUnread(CARD_NEWEST); // 服务端未读 [A]
        harness.login();
        harness.openScreen();
        assertEquals(List.of(CARD_NEWEST), GuideAdvancementFocusState.cards());

        // 1. 客户端打开界面 → 悬停确认 A：A 移出 unseenHighlights 并加入 pendingAcks，发出 ack 包（仍在途）。
        assertTrue(harness.hoverConfirm(CARD_NEWEST), "悬停应真正确认 A");
        assertEquals(List.of(CARD_NEWEST), harness.sentAckPackets, "确认 A 必须发出单卡 ack 包");
        assertEquals(List.of(CARD_NEWEST), harness.serverPendingAcks, "ack 包在途，服务端尚未处理");
        assertEquals(List.of(CARD_NEWEST), harness.serverUnread.unread(), "服务端未处理 ack，持久未读仍含 A");
        assertFalse(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST));
        assertTrue(GuideAdvancementFocusState.isPendingAck(CARD_NEWEST), "确认成功后 A 必须记入 pendingAcks");
        assertTrue(GuideAdvancementFocusState.cards().isEmpty());
        assertFalse(GuideAdvancementFocusState.isTabUnread("survival"));

        // 2. 服务端尚未处理 A 的 ack，玩家解锁 B，服务端发来过期 S2C ([A, B], animateReplace=true)。
        harness.serverEarn(CARD_MID);
        assertEquals(List.of(CARD_NEWEST, CARD_MID), harness.serverUnread.unread(),
                "服务端未处理 ack 时解锁 B：持久未读为 [A, B]");
        GuideUnreadSyncPayload staleUnlock = harness.sentSyncPackets.get(harness.sentSyncPackets.size() - 1);
        assertTrue(staleUnlock.animateReplace(), "新解锁同步 animateReplace=true");
        assertEquals(List.of(CARD_NEWEST, CARD_MID), staleUnlock.unread(), "过期新解锁列表仍带着刚确认的 A");

        // A 不得复活进 unseenHighlights / HUD / 页签标记，只有 B 进入。
        assertEquals(List.of(CARD_MID), GuideAdvancementFocusState.cards(),
                "过期新解锁同步不得把刚确认的 A 复活进 unseenHighlights");
        assertFalse(GuideAdvancementFocusState.contains(CARD_NEWEST), "A 不得重新进入未看集合");
        assertFalse(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST), "A 不得重新出现高亮");
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_MID), "B 应进入未看集合");
        assertSame(CARD_MID, GuideAdvancementFocusState.current(), "当前聚焦只定位新解锁的 B");
        assertTrue(GuideAdvancementFocusState.isPendingAck(CARD_NEWEST),
                "服务端尚未落定 ack，A 仍应保留在 pendingAcks 过滤集合中");
        assertFalse(GuideAdvancementFocusState.isTabUnread("survival"), "A 所在页签不得出现未读标记");
        assertEquals(0, GuideAdvancementFocusState.unseenCountInTab("survival"));
        assertTrue(GuideAdvancementFocusState.isTabUnread("train"), "B 所在页签出现未读标记");
        assertEquals(List.of(CARD_MID), harness.hud.unread(), "HUD 也必须过滤仍待确认的 A，只保留 B");
        assertFalse(harness.hud.unread().contains(CARD_NEWEST), "HUD 不得复活 A");

        // 3. 服务端处理 A 的 ack 并回发权威 S2C ([B], animateReplace=false)。
        harness.serverProcessNextAck();
        GuideUnreadSyncPayload authoritativeAck = harness.sentSyncPackets.get(harness.sentSyncPackets.size() - 1);
        assertFalse(authoritativeAck.animateReplace(), "ack 处理后的回包必须是权威同步 animateReplace=false");
        assertEquals(List.of(CARD_MID), authoritativeAck.unread(), "确认后的权威列表不含 A");
        assertEquals(List.of(CARD_MID), harness.serverUnread.unread());
        assertFalse(GuideAdvancementFocusState.isPendingAck(CARD_NEWEST),
                "权威同步不再包含 A 后必须把 A 从 pendingAcks 清掉");
        assertTrue(GuideAdvancementFocusState.pendingAcks().isEmpty(), "pendingAcks 应已空");
        assertEquals(List.of(CARD_MID), GuideAdvancementFocusState.cards(), "unseenHighlights 只剩 [B]");
        assertFalse(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST), "A 无高亮标记");
        assertFalse(GuideAdvancementFocusState.isTabUnread("survival"), "A 所在页签无标记");
        assertTrue(GuideAdvancementFocusState.isTabUnread("train"), "B 所在页签仍有标记");
        assertEquals(List.of(CARD_MID), harness.hud.unread(), "HUD 权威同步后只剩 B");

        // 重开界面：只定位 B，A 无任何标记。
        harness.closeScreen();
        assertEquals(List.of(CARD_MID), harness.hud.unread(), "关界面揭示后 HUD 只剩 B");
        assertSame(CARD_MID, harness.hud.current(), "关界面揭示后 HUD 展示 B");
        harness.openScreen();
        assertSame(CARD_MID, GuideAdvancementFocusState.current(), "重开界面只定位 B");
        assertEquals(List.of(CARD_MID), GuideAdvancementFocusState.cards());
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_MID));
        assertFalse(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST), "重开后 A 仍无任何高亮标记");
        assertFalse(GuideAdvancementFocusState.contains(CARD_NEWEST));
        assertFalse(GuideAdvancementFocusState.isTabUnread("survival"), "重开后 A 的页签无标记");
        assertTrue(GuideAdvancementFocusState.isTabUnread("train"));
        assertEquals(0, GuideAdvancementFocusState.unseenCountInTab("survival"));
        assertTrue(harness.hud.unread().isEmpty(), "重开界面后 HUD 已收起（快照不含 A）");
    }

    @Test
    void filteredReunlockBeforeOldAckSettlesShowsOnlyAfterAuthoritativeSyncClearsPending() {
        InFlightAckHarness harness = new InFlightAckHarness();
        harness.serverSetUnread(CARD_NEWEST); // 服务端未读 [A]
        harness.login();
        harness.openScreen();
        assertTrue(harness.hoverConfirm(CARD_NEWEST), "悬停确认 A");
        assertTrue(GuideAdvancementFocusState.isPendingAck(CARD_NEWEST));

        // 旧 ack 仍在途时玩家撤销并重新解锁 A（服务端发新解锁包 [A], animateReplace=true）：
        // A 仍在 pendingAcks，过期新解锁包里的 A 继续被过滤，不得复活。
        harness.serverEarn(CARD_NEWEST);
        assertEquals(List.of(CARD_NEWEST), harness.serverUnread.unread(), "撤销并重新解锁后服务端仍把 A 记为未读");
        GuideUnreadSyncPayload reUnlock = harness.sentSyncPackets.get(harness.sentSyncPackets.size() - 1);
        assertTrue(reUnlock.animateReplace());
        assertEquals(List.of(CARD_NEWEST), reUnlock.unread());
        assertTrue(GuideAdvancementFocusState.cards().isEmpty(), "旧 ack 未落定前重新解锁包不得让 A 复活");
        assertFalse(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST));
        assertTrue(GuideAdvancementFocusState.isPendingAck(CARD_NEWEST), "A 仍在 pendingAcks 中等待旧 ack 落定");
        assertTrue(harness.hud.unread().isEmpty(), "HUD 也不得显示仍待确认的 A");
        assertFalse(GuideAdvancementFocusState.isTabUnread("survival"));

        // 服务端先确认旧 ack 并下发不含 A 的权威同步：清掉 pendingAcks 中的 A。
        harness.serverProcessNextAck();
        GuideUnreadSyncPayload authoritative = harness.sentSyncPackets.get(harness.sentSyncPackets.size() - 1);
        assertFalse(authoritative.animateReplace());
        assertTrue(authoritative.unread().isEmpty(), "旧 ack 处理后服务端权威列表为空");
        assertFalse(GuideAdvancementFocusState.isPendingAck(CARD_NEWEST), "不含 A 的权威同步必须清掉 pendingAcks 中的 A");
        assertTrue(GuideAdvancementFocusState.pendingAcks().isEmpty());
        assertTrue(GuideAdvancementFocusState.cards().isEmpty());
        assertTrue(harness.hud.unread().isEmpty());

        // 后续再解锁 A（服务端发新解锁包 [A], animateReplace=true）：pendingAcks 已清，A 正常显示。
        harness.serverEarn(CARD_NEWEST);
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST), "pendingAcks 清掉后再次解锁 A 应正常显示");
        assertEquals(List.of(CARD_NEWEST), GuideAdvancementFocusState.cards());
        assertSame(CARD_NEWEST, GuideAdvancementFocusState.current());
        assertTrue(GuideAdvancementFocusState.isTabUnread("survival"));
        assertEquals(List.of(CARD_NEWEST), harness.hud.unread(), "HUD 也重新显示 A");
    }

    // ---- R3 Blocking #1 回归：确认回包 syncFromServer 不得清掉仍未看卡的静止指针保护 -------------------

    @Test
    void delayedAckReplyDoesNotClearStationaryPointerSuppressionOfReopenedNextCard() {
        InFlightAckHarness harness = new InFlightAckHarness();
        // 服务端未读 oldest-first [B, A] → 最新在前 [A, B]：打开界面先定位并确认 A。
        harness.serverSetUnread(CARD_MID, CARD_NEWEST);
        harness.login();
        harness.openScreen();
        assertSame(CARD_NEWEST, GuideAdvancementFocusState.current(), "打开界面先聚焦最新未看卡 A");
        assertTrue(harness.hoverConfirm(CARD_NEWEST), "悬停确认 A");
        assertTrue(GuideAdvancementFocusState.isPendingAck(CARD_NEWEST), "A 进入 pendingAcks，等待服务端回包");
        assertEquals(List.of(CARD_MID), GuideAdvancementFocusState.cards(), "确认 A 后只剩 B 未看");
        assertEquals(List.of(CARD_NEWEST), harness.serverPendingAcks, "A 的 ack 包仍在途，服务端尚未处理");

        // 回包抵达前关闭并重开成就界面：自动定位把 B 居中到静止指针下方。
        harness.closeScreen();
        harness.openScreen();
        assertSame(CARD_MID, GuideAdvancementFocusState.current(), "重开界面自动定位下一张未看卡 B");
        assertEquals(List.of(CARD_MID), GuideAdvancementFocusState.cards());

        // 首帧：程序定位标记 + 静止指针压在 B 上 → B 进入 suppressedUntilLeave，不确认。
        GuideAdvancementFocusState.beginRenderFrame();
        GuideAdvancementFocusState.markProgrammaticFocus();
        assertFalse(GuideAdvancementFocusState.onHover(CARD_MID), "定位首帧静止指针不得确认 B");
        GuideAdvancementFocusState.endRenderFrame();
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_MID), "首帧结束后 B 仍应等待悬停确认");

        // A 的延迟回包 ([B], animateReplace=false) 抵达，触发 syncFromServer 权威水合。
        harness.serverProcessNextAck();
        GuideUnreadSyncPayload delayedAck = harness.sentSyncPackets.get(harness.sentSyncPackets.size() - 1);
        assertFalse(delayedAck.animateReplace());
        assertEquals(List.of(CARD_MID), delayedAck.unread(), "延迟回包携带权威列表 [B]");
        assertFalse(GuideAdvancementFocusState.isPendingAck(CARD_NEWEST), "权威回包落定 A 的 pendingAcks");
        assertEquals(List.of(CARD_MID), GuideAdvancementFocusState.cards(), "syncFromServer 后仍只有 B 未看");

        // 下一帧指针仍静止在 B 上：B 的静止指针保护必须保留，不得被误确认。
        GuideAdvancementFocusState.beginRenderFrame();
        assertFalse(GuideAdvancementFocusState.onHover(CARD_MID),
                "延迟回包后下一帧指针未动，B 仍受静止指针保护，不得确认");
        GuideAdvancementFocusState.endRenderFrame();
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_MID), "静止指针下 B 高亮必须保留");
        assertEquals(List.of(CARD_NEWEST), harness.sentAckPackets, "静止指针下不得为 B 误发 ack 包");
        assertFalse(GuideAdvancementFocusState.isPendingAck(CARD_MID));

        // 模拟指针移出 B（一帧无 onHover(B)），再重新移入 B：此时 B 才被确认清除。
        GuideAdvancementFocusState.beginRenderFrame();
        GuideAdvancementFocusState.endRenderFrame();
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_MID), "指针移出本身不应清除 B 高亮");

        GuideAdvancementFocusState.beginRenderFrame();
        assertTrue(GuideAdvancementFocusState.onHover(CARD_MID), "指针离开并重新移入后 B 才被确认清除");
        GuideAdvancementFocusState.endRenderFrame();
        assertFalse(GuideAdvancementFocusState.isAwaitingHover(CARD_MID));
        assertTrue(GuideAdvancementFocusState.cards().isEmpty());
        assertTrue(GuideAdvancementFocusState.isPendingAck(CARD_MID), "B 确认后进入 pendingAcks");
        assertEquals(List.of(CARD_NEWEST, CARD_MID), harness.sentAckPackets, "只新增 B 的 ack 包");
    }

    @Test
    void syncFromServerPreservesInProgressProgrammaticCaptureFlagAndDropsOnlyStaleSuppression() {
        GuideAdvancementFocusState.beginSession(List.of(CARD_NEWEST));
        // 定位标记在帧间树更新时置位，本帧 drawHover 尚未上报时权威同步先到：定位帧捕获状态必须保留。
        GuideAdvancementFocusState.markProgrammaticFocus();
        GuideAdvancementFocusState.syncFromServer(List.of(CARD_NEWEST));
        GuideAdvancementFocusState.beginRenderFrame();
        assertFalse(GuideAdvancementFocusState.onHover(CARD_NEWEST),
                "syncFromServer 不得清掉进行中的定位帧捕获标记，定位帧悬停仍应被抑制");
        GuideAdvancementFocusState.endRenderFrame();
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST));

        // 指针离开再移入才确认。
        GuideAdvancementFocusState.beginRenderFrame();
        GuideAdvancementFocusState.endRenderFrame();
        GuideAdvancementFocusState.beginRenderFrame();
        assertTrue(GuideAdvancementFocusState.onHover(CARD_NEWEST));
        GuideAdvancementFocusState.endRenderFrame();
        assertFalse(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST));

        // 已不在未看集合里的保护项必须被 syncFromServer 清理，不能残留到卡片重新出现时。
        GuideAdvancementFocusState.onLogout();
        GuideAdvancementFocusState.beginSession(List.of(CARD_NEWEST));
        GuideAdvancementFocusState.beginRenderFrame();
        GuideAdvancementFocusState.markProgrammaticFocus();
        GuideAdvancementFocusState.onHover(CARD_NEWEST);
        GuideAdvancementFocusState.endRenderFrame();
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST));

        GuideAdvancementFocusState.syncFromServer(List.of(CARD_MID));
        assertFalse(GuideAdvancementFocusState.contains(CARD_NEWEST));
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_MID));

        GuideAdvancementFocusState.syncFromServer(List.of(CARD_NEWEST));
        GuideAdvancementFocusState.beginRenderFrame();
        assertTrue(GuideAdvancementFocusState.onHover(CARD_NEWEST),
                "已被 syncFromServer 移出未看集合的旧保护项不得残留，重新出现的 A 应可立即确认");
        GuideAdvancementFocusState.endRenderFrame();
        assertFalse(GuideAdvancementFocusState.isAwaitingHover(CARD_NEWEST));
    }

    @Test
    void mergeUnlockedDoesNotClearStationaryPointerSuppressionOfExistingCards() {
        GuideAdvancementFocusState.beginSession(List.of(CARD_MID));
        GuideAdvancementFocusState.beginRenderFrame();
        GuideAdvancementFocusState.markProgrammaticFocus();
        GuideAdvancementFocusState.onHover(CARD_MID);
        GuideAdvancementFocusState.endRenderFrame();
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_MID));

        GuideAdvancementFocusState.mergeUnlocked(List.of(CARD_NEWEST));
        assertEquals(List.of(CARD_NEWEST, CARD_MID), GuideAdvancementFocusState.cards());

        GuideAdvancementFocusState.beginRenderFrame();
        assertFalse(GuideAdvancementFocusState.onHover(CARD_MID),
                "mergeUnlocked 不得清掉静止指针下既有未看卡的 suppressedUntilLeave 保护");
        GuideAdvancementFocusState.endRenderFrame();
        assertTrue(GuideAdvancementFocusState.isAwaitingHover(CARD_MID),
                "新解锁合并后，指针未离开的旧未看卡仍应保持高亮");
    }
}