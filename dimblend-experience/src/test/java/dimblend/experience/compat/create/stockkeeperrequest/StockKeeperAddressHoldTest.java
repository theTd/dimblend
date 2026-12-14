package dimblend.experience.compat.create.stockkeeperrequest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * 「长按 3 秒（60 tick）解锁 / 短按与拖出不解锁 / 失焦与 resize 重新上锁」状态机的全部分支。
 */
class StockKeeperAddressHoldTest {

    private static StockKeeperAddressHold hold(int ticks) {
        StockKeeperAddressHold hold = new StockKeeperAddressHold();
        hold.press();
        for (int i = 0; i < ticks; i++) {
            hold.tick();
        }
        return hold;
    }

    @Test
    void lockedUntilTheSixtiethTickAndShowsHoldBannerWhileHolding() {
        StockKeeperAddressHold hold = hold(StockKeeperAddressHold.UNLOCK_TICKS - 1);
        assertFalse(hold.canEdit(), "59 tick 还没到 3 秒，必须仍是灰字锁定态");
        assertTrue(hold.holding(), "长按过程中必须显示「长按编辑」提示");
        hold.tick();
        assertTrue(hold.canEdit(), "第 60 tick 解锁进入编辑态");
        assertFalse(hold.holding(), "解锁后「长按编辑」提示立刻消失");
    }

    @Test
    void shortClickNeverUnlocks() {
        StockKeeperAddressHold hold = hold(10);
        assertFalse(hold.canEdit());
        assertTrue(hold.holding());
        hold.release();
        assertFalse(hold.canEdit(), "未满 3 秒松手绝不能解锁");
        assertFalse(hold.armed(), "松手后停止计时");
        assertFalse(hold.holding(), "松手后「长按编辑」提示消失");
        assertEquals(0, hold.screenTicks());
    }

    @Test
    void releaseAfterUnlockStaysEditable() {
        StockKeeperAddressHold hold = hold(StockKeeperAddressHold.UNLOCK_TICKS);
        assertTrue(hold.canEdit());
        hold.release();
        assertTrue(hold.canEdit(), "满 3 秒解锁后松开鼠标必须保持可编辑");
    }

    @Test
    void pressingAgainNeverReLocksAnUnlockedField() {
        StockKeeperAddressHold hold = hold(StockKeeperAddressHold.UNLOCK_TICKS);
        assertTrue(hold.canEdit());
        hold.press();
        assertTrue(hold.canEdit(), "已解锁的框再按一次不该重新上锁");
        assertFalse(hold.holding(), "已解锁后再点不应重新弹「长按编辑」");
        hold.release();
        assertTrue(hold.canEdit());
    }

    @Test
    void draggingOutBeforeUnlockCancelsTheHold() {
        StockKeeperAddressHold hold = hold(30);
        hold.leave();
        assertFalse(hold.armed(), "光标拖出框外，本轮计时作废");
        assertFalse(hold.holding());
        assertEquals(0, hold.screenTicks(), "进度清零");
        hold.release();
        assertFalse(hold.canEdit(), "拖出去再松手必须保持锁定");
    }

    @Test
    void draggingOutWhileEditingDoesNotLockTheField() {
        StockKeeperAddressHold hold = hold(StockKeeperAddressHold.UNLOCK_TICKS);
        assertTrue(hold.canEdit());
        hold.leave();
        assertTrue(hold.canEdit(), "选字时把光标带出框外是正常操作，不能把框锁掉");
    }

    @Test
    void focusLossLocksAndRequiresAFullHoldAgain() {
        StockKeeperAddressHold hold = hold(StockKeeperAddressHold.UNLOCK_TICKS);
        assertTrue(hold.canEdit());
        hold.focusLost();
        assertFalse(hold.canEdit(), "回车/点别处/关屏失焦后必须重新上锁");
        assertEquals(0, hold.screenTicks());
        hold.press();
        for (int i = 0; i < StockKeeperAddressHold.UNLOCK_TICKS - 1; i++) {
            hold.tick();
        }
        assertFalse(hold.canEdit(), "重新解锁仍必须按满 3 秒");
    }

    @Test
    void resizeReLocksAndResetsTimer() {
        StockKeeperAddressHold hold = hold(StockKeeperAddressHold.UNLOCK_TICKS);
        hold.resize();
        assertFalse(hold.canEdit(), "窗口缩放重建控件后必须重新上锁");
        assertFalse(hold.armed());
        assertEquals(0, hold.screenTicks());
    }

    @Test
    void lockedFieldNeverCommitsItsAddress() {
        assertFalse(StockKeeperAddressHold.needsCommit(false, "changed", "original"));
        assertFalse(StockKeeperAddressHold.needsCommit(true, "same", "same"));
        assertFalse(StockKeeperAddressHold.needsCommit(true, null, ""));
        assertTrue(StockKeeperAddressHold.needsCommit(true, "changed", "original"),
                "解锁后改了地址才下发");
    }

    @Test
    void withinUsesHalfOpenBounds() {
        assertTrue(StockKeeperAddressHold.within(0, 0, 0, 0, 10, 5));
        assertTrue(StockKeeperAddressHold.within(9.99, 4.99, 0, 0, 10, 5));
        assertFalse(StockKeeperAddressHold.within(10, 0, 0, 0, 10, 5), "右边界不算命中");
        assertFalse(StockKeeperAddressHold.within(0, 5, 0, 0, 10, 5), "下边界不算命中");
    }
}
