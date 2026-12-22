package dimblend.experience.client.advancement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.experience.client.advancement.GuideToastHudState.Phase;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

class GuideToastHudStateTest {
    private static final ResourceLocation A = id("a");
    private static final ResourceLocation B = id("b");
    private static final ResourceLocation C = id("c");

    private static ResourceLocation id(String name) {
        return ResourceLocation.fromNamespaceAndPath("dimblend_experience", "guide/survival/" + name);
    }

    @Test
    void emptyStateIsFullyOffscreen() {
        GuideToastHudState state = new GuideToastHudState();
        assertEquals(Phase.NONE, state.phase());
        assertNull(state.current());
        assertEquals(-1.0F, state.horizontalFraction(0L), 1e-6F);
        assertEquals(0, state.unreadCount());
        assertEquals(0, state.badgeCount());
        assertFalse(state.isObscured());
    }

    @Test
    void slideInTakes350msAndStaysVisibleAtRest() {
        GuideToastHudState state = new GuideToastHudState();
        state.sync(List.of(A), true, 0L);
        assertEquals(Phase.SLIDING_IN, state.phase());
        assertEquals(A, state.current());
        assertEquals(-1.0F, state.horizontalFraction(0L), 1e-5F);

        float early = state.horizontalFraction(100L);
        float middle = state.horizontalFraction(175L);
        float late = state.horizontalFraction(300L);
        assertTrue(early < middle && middle < late, "slide-in fraction must be monotonic");
        assertTrue(middle > -1.0F && middle < 0.0F);

        assertEquals(0.0F, state.horizontalFraction(350L), 1e-5F);
        assertEquals(Phase.VISIBLE, state.phase());
        assertEquals(0.0F, state.horizontalFraction(5000L), 1e-5F);
        assertEquals(A, state.current());
    }

    @Test
    void clockGoingBackwardsClampsSlideInToOffscreen() {
        GuideToastHudState state = new GuideToastHudState();
        state.sync(List.of(A), true, 1000L);
        assertEquals(-1.0F, state.horizontalFraction(900L), 1e-6F);
        assertEquals(0.0F, state.horizontalFraction(1350L), 1e-5F);
    }

    @Test
    void newCardSlidesOldOut250msThenNewIn350ms() {
        GuideToastHudState state = new GuideToastHudState();
        state.sync(List.of(A), true, 0L);
        state.update(400L);
        assertEquals(Phase.VISIBLE, state.phase());

        state.sync(List.of(A, B), true, 1000L);
        assertEquals(Phase.SLIDING_OUT, state.phase());
        assertEquals(A, state.current());
        assertEquals(1, state.badgeCount());
        assertEquals(0.0F, state.horizontalFraction(1000L), 1e-5F);

        float midOut = state.horizontalFraction(1125L);
        assertTrue(midOut < 0.0F && midOut > -1.0F, "slide-out must move left");
        assertEquals(Phase.SLIDING_OUT, state.phase());

        assertEquals(-1.0F, state.horizontalFraction(1250L), 1e-5F);
        assertEquals(Phase.SLIDING_IN, state.phase());
        assertEquals(B, state.current());

        assertEquals(0.0F, state.horizontalFraction(1600L), 1e-5F);
        assertEquals(Phase.VISIBLE, state.phase());
        assertEquals(B, state.current());
    }

    @Test
    void arrivalDuringSlideOutReplacesPendingTargetAndSkipsMiddleCard() {
        GuideToastHudState state = new GuideToastHudState();
        state.sync(List.of(A), true, 0L);
        state.update(400L);
        state.sync(List.of(A, B), true, 1000L);
        assertEquals(Phase.SLIDING_OUT, state.phase());

        state.sync(List.of(A, B, C), true, 1100L);
        assertEquals(Phase.SLIDING_OUT, state.phase());
        assertEquals(A, state.current());
        assertEquals(2, state.badgeCount());

        assertEquals(-1.0F, state.horizontalFraction(1250L), 1e-5F);
        assertEquals(Phase.SLIDING_IN, state.phase());
        assertEquals(C, state.current(), "B must be skipped in favour of the latest C");
        assertEquals(0.0F, state.horizontalFraction(1600L), 1e-5F);
        assertEquals(Phase.VISIBLE, state.phase());
        assertEquals(C, state.current());
    }

    @Test
    void arrivalDuringSlideInSlidesOutFromCurrentPartialOffset() {
        GuideToastHudState state = new GuideToastHudState();
        state.sync(List.of(A), true, 0L);
        float partial = state.horizontalFraction(100L);
        assertTrue(partial > -1.0F && partial < 0.0F);

        state.sync(List.of(A, B), true, 100L);
        assertEquals(Phase.SLIDING_OUT, state.phase());
        assertEquals(partial, state.horizontalFraction(100L), 1e-6F,
                "slide-out must continue from the current visible offset without a jump");

        assertEquals(-1.0F, state.horizontalFraction(350L), 1e-5F);
        assertEquals(Phase.SLIDING_IN, state.phase());
        assertEquals(B, state.current());
        assertEquals(0.0F, state.horizontalFraction(700L), 1e-5F);
        assertEquals(Phase.VISIBLE, state.phase());
    }

    @Test
    void obscuredFreezesStateAndRetainsUnreadThenRevealsLatest() {
        GuideToastHudState state = new GuideToastHudState();
        state.sync(List.of(A), true, 0L);
        state.update(400L);

        state.setObscured(1000L, true);
        assertTrue(state.isObscured());
        state.sync(List.of(A, B), true, 1100L);
        assertEquals(A, state.current(), "hidden HUD must not animate or swap");
        assertEquals(Phase.VISIBLE, state.phase());
        assertEquals(0.0F, state.horizontalFraction(5000L), 1e-5F);

        state.setObscured(5000L, false);
        assertFalse(state.isObscured());
        assertEquals(Phase.SLIDING_IN, state.phase());
        assertEquals(B, state.current());
        assertEquals(-1.0F, state.horizontalFraction(5000L), 1e-5F);
        assertEquals(0.0F, state.horizontalFraction(5350L), 1e-5F);
        assertEquals(Phase.VISIBLE, state.phase());
        assertEquals(1, state.badgeCount());
    }

    @Test
    void obscuredEmptySyncClearsStateAndRevealStaysHidden() {
        GuideToastHudState state = new GuideToastHudState();
        state.sync(List.of(A), true, 0L);
        state.update(400L);
        state.setObscured(500L, true);
        state.sync(List.of(), false, 600L);
        assertNull(state.current());
        assertEquals(Phase.NONE, state.phase());

        state.setObscured(700L, false);
        assertNull(state.current());
        assertEquals(Phase.NONE, state.phase());
        assertEquals(0, state.unreadCount());
    }

    @Test
    void openingAdvancementsClearsUnreadAndSlidesOutCompletely() {
        GuideToastHudState state = new GuideToastHudState();
        state.sync(List.of(A), true, 0L);
        state.update(400L);

        state.onAdvancementsOpened(1000L);
        assertTrue(state.unread().isEmpty());
        assertEquals(0, state.badgeCount());
        assertEquals(Phase.SLIDING_OUT, state.phase());
        assertEquals(A, state.current());

        state.update(1250L);
        assertEquals(Phase.NONE, state.phase());
        assertNull(state.current());
        assertEquals(-1.0F, state.horizontalFraction(1250L), 1e-6F);
    }

    @Test
    void openingAdvancementsCancelsPendingReplacement() {
        GuideToastHudState state = new GuideToastHudState();
        state.sync(List.of(A), true, 0L);
        state.update(400L);
        state.sync(List.of(A, B), true, 500L);
        state.onAdvancementsOpened(550L);
        assertTrue(state.unread().isEmpty());
        assertEquals(Phase.SLIDING_OUT, state.phase());
        state.update(800L);
        assertEquals(Phase.NONE, state.phase());
        assertNull(state.current());
        assertEquals(-1.0F, state.horizontalFraction(800L), 1e-6F);
    }

    @Test
    void openingAdvancementsWhenIdleIsANoop() {
        GuideToastHudState state = new GuideToastHudState();
        state.onAdvancementsOpened(10L);
        assertEquals(Phase.NONE, state.phase());
        assertNull(state.current());
    }

    @Test
    void logoutResetsEverythingIncludingObscuredFlag() {
        GuideToastHudState state = new GuideToastHudState();
        state.sync(List.of(A, B), true, 0L);
        state.setObscured(100L, true);
        state.onLogout();
        assertFalse(state.isObscured());
        assertTrue(state.unread().isEmpty());
        assertNull(state.current());
        assertEquals(Phase.NONE, state.phase());
        assertEquals(-1.0F, state.horizontalFraction(0L), 1e-6F);
    }

    @Test
    void nonAnimatedSyncReplacesImmediatelyWithSlideIn() {
        GuideToastHudState state = new GuideToastHudState();
        state.sync(List.of(A), true, 0L);
        state.update(400L);

        state.sync(List.of(B), false, 500L);
        assertEquals(Phase.SLIDING_IN, state.phase());
        assertEquals(B, state.current());
        assertEquals(-1.0F, state.horizontalFraction(500L), 1e-5F);
        assertEquals(0.0F, state.horizontalFraction(850L), 1e-5F);
    }

    @Test
    void sameTargetDoesNotTriggerReplacementAnimation() {
        GuideToastHudState state = new GuideToastHudState();
        state.sync(List.of(A), true, 0L);
        state.update(400L);

        state.sync(List.of(A, A), true, 500L);
        assertEquals(Phase.VISIBLE, state.phase());
        assertEquals(A, state.current());
        assertEquals(0.0F, state.horizontalFraction(500L), 1e-5F);
        assertEquals(1, state.unreadCount());
        assertEquals(0, state.badgeCount());
    }

    @Test
    void emptySyncSlidesOutCurrentCard() {
        GuideToastHudState state = new GuideToastHudState();
        state.sync(List.of(A), true, 0L);
        state.update(400L);

        state.sync(List.of(), false, 500L);
        assertEquals(Phase.SLIDING_OUT, state.phase());
        assertEquals(A, state.current());
        state.update(750L);
        assertEquals(Phase.NONE, state.phase());
        assertNull(state.current());
    }

    @Test
    void largeTimeLeapCompletesSlidesOutAndInWithinOneUpdate() {
        GuideToastHudState state = new GuideToastHudState();
        state.sync(List.of(A), true, 0L);
        state.update(400L);
        state.sync(List.of(A, B), true, 1000L);

        state.update(2000L);
        assertEquals(Phase.VISIBLE, state.phase());
        assertEquals(B, state.current());
        assertEquals(0.0F, state.horizontalFraction(2000L), 1e-5F);
    }

    @Test
    void badgeCountIsUnreadMinusOneAndDedupKeepsLatestOrder() {
        GuideToastHudState state = new GuideToastHudState();
        state.sync(List.of(A), false, 0L);
        assertEquals(0, state.badgeCount());
        state.sync(List.of(A, B, A), false, 0L);
        assertEquals(2, state.unreadCount());
        assertEquals(1, state.badgeCount());
        assertEquals(List.of(B, A), state.unread());
        assertEquals(A, state.current(), "latest (end of list) is displayed");

        List<ResourceLocation> six = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            six.add(id("card" + i));
        }
        state.sync(six, false, 0L);
        assertEquals(6, state.unreadCount());
        assertEquals(5, state.badgeCount());
        assertEquals(id("card5"), state.current());
    }

    @Test
    void nullIncomingListBehavesAsEmpty() {
        GuideToastHudState state = new GuideToastHudState();
        state.sync(null, true, 0L);
        assertTrue(state.unread().isEmpty());
        assertEquals(Phase.NONE, state.phase());
        assertNull(state.current());
    }

    // ---- 单卡悬停确认：从 HUD 未读列表移除该卡，不整表清空 -----------------------------

    @Test
    void acknowledgeRemovesOnlyThatCardAndSwapsToNextNewestUnread() {
        GuideToastHudState state = new GuideToastHudState();
        state.sync(List.of(A, B, C), true, 0L); // C 最新展示，unread = [A, B, C]
        state.update(400L);
        assertEquals(C, state.current());
        assertEquals(2, state.badgeCount());

        // 确认非当前卡 A：只从列表移除，动画/当前卡不变。
        state.acknowledge(A, 500L);
        assertEquals(List.of(B, C), state.unread());
        assertEquals(C, state.current());
        assertEquals(Phase.VISIBLE, state.phase());
        assertEquals(1, state.badgeCount());

        // 确认当前展示卡 C：剩 [B]，静默切到下一张最新未读 B。
        state.acknowledge(C, 600L);
        assertEquals(List.of(B), state.unread());
        assertEquals(B, state.current());
        assertEquals(Phase.SLIDING_IN, state.phase());
        assertEquals(0, state.badgeCount());
        assertEquals(0.0F, state.horizontalFraction(950L), 1e-5F);

        // 确认最后一张：列表空，当前卡滑出后归零。
        state.acknowledge(B, 1000L);
        assertTrue(state.unread().isEmpty());
        assertEquals(Phase.SLIDING_OUT, state.phase());
        assertEquals(B, state.current());
        state.update(1250L);
        assertEquals(Phase.NONE, state.phase());
        assertNull(state.current());
        assertEquals(-1.0F, state.horizontalFraction(1250L), 1e-6F);
    }

    @Test
    void acknowledgeIgnoresNullUnknownAndAlreadyRemovedCards() {
        GuideToastHudState state = new GuideToastHudState();
        state.sync(List.of(A, B), false, 0L); // B 正在滑入
        state.acknowledge(null, 10L);
        state.acknowledge(C, 10L);
        assertEquals(List.of(A, B), state.unread());
        assertEquals(B, state.current());
        assertEquals(Phase.SLIDING_IN, state.phase());

        // 重复确认已移除的卡：无动作。
        state.acknowledge(A, 20L);
        state.acknowledge(A, 30L);
        assertEquals(List.of(B), state.unread());
        assertEquals(B, state.current());
    }

    @Test
    void acknowledgeNewCardArrivingWhileHiddenRemovesItBeforeReveal() {
        GuideToastHudState state = new GuideToastHudState();
        state.sync(List.of(A), true, 0L);
        state.update(400L);
        state.setObscured(1000L, true);
        state.onAdvancementsOpened(1000L);

        // 界面开着时新解锁 B（隐藏中收到完整未读列表 [A, B]），随后悬停确认 B。
        state.sync(List.of(A, B), true, 1100L);
        assertEquals(List.of(A, B), state.unread());
        state.acknowledge(B, 1200L);
        assertEquals(List.of(A), state.unread(), "已确认的 B 必须立刻从 HUD 未读列表移除");

        // 关界面揭示：只滑入尚未确认的 A，已确认的 B 不残留。
        state.setObscured(2000L, false);
        assertEquals(Phase.SLIDING_IN, state.phase());
        assertEquals(A, state.current());
        assertEquals(0, state.badgeCount());
    }

    @Test
    void nonAnimatedAckSyncWhileCollapsedBehindScreenDoesNotPopHudBackUp() {
        GuideToastHudState state = new GuideToastHudState();
        state.sync(List.of(A), true, 0L);
        state.update(400L);
        assertEquals(A, state.current());
        assertEquals(Phase.VISIBLE, state.phase());

        // 打开成就界面：收起 HUD（清空内存未读并滑出当前卡），界面打开期间处于 hidden/obscured。
        state.setObscured(500L, true);
        state.onAdvancementsOpened(500L);
        assertTrue(state.unread().isEmpty());
        assertEquals(Phase.SLIDING_OUT, state.phase());

        // animateReplace=false 的确认回包带来剩余未读 B：只更新内存列表，绝不把已收起的 HUD 重新弹出或触发替换动画。
        state.sync(List.of(B), false, 600L);
        assertTrue(state.isObscured());
        assertEquals(List.of(B), state.unread());
        assertEquals(Phase.SLIDING_OUT, state.phase(), "收起的 HUD 收到 animateReplace=false 同步不得重新滑入");
        assertEquals(A, state.current(), "收起的 HUD 当前展示卡不得被替换为 B");

        // 关闭界面揭示：才滑入剩余未读 B。
        state.setObscured(700L, false);
        assertEquals(Phase.SLIDING_IN, state.phase());
        assertEquals(B, state.current());
        assertEquals(0.0F, state.horizontalFraction(1050L), 1e-5F);
    }

    @Test
    void nonAnimatedAckSyncWhileEmptyAfterAcknowledgeDoesNotReopenHud() {
        GuideToastHudState state = new GuideToastHudState();
        state.sync(List.of(A), true, 0L);
        state.update(400L);
        assertEquals(A, state.current());

        // 玩家悬停确认唯一一张 A：HUD 立刻移除并滑出归零；随后空列表的 animateReplace=false 确认回包到达。
        state.acknowledge(A, 500L);
        state.update(750L);
        assertEquals(Phase.NONE, state.phase());
        assertNull(state.current());
        state.sync(List.of(), false, 800L);
        assertEquals(Phase.NONE, state.phase(), "空列表确认回包不得重新弹出 HUD");
        assertNull(state.current());
        assertEquals(0, state.unreadCount());
    }

    @Test
    void acknowledgingCurrentCardWhileHiddenResetsForCleanReveal() {
        GuideToastHudState state = new GuideToastHudState();
        state.sync(List.of(A, B), true, 0L);
        state.update(400L);
        state.setObscured(1000L, true);

        // 隐藏中确认当前最新卡 B：列表剩 [A]，不播放动画且重置可见状态。
        state.acknowledge(B, 1100L);
        assertEquals(List.of(A), state.unread());
        assertEquals(Phase.NONE, state.phase());
        assertNull(state.current());

        // 揭示：滑入剩余最新未读 A。
        state.setObscured(1200L, false);
        assertEquals(Phase.SLIDING_IN, state.phase());
        assertEquals(A, state.current());
        assertEquals(0, state.badgeCount());
    }
}
