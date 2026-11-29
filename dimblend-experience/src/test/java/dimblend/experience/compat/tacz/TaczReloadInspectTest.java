package dimblend.experience.compat.tacz;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * TACZ 长按换弹键状态机（2026-11-29）。
 */
class TaczReloadInspectTest {

    @BeforeEach
    void resetState() {
        TaczReloadInspect.reset();
    }

    @Test
    void pressSuppressesImmediateReload() {
        assertEquals(TaczReloadInspect.Action.SUPPRESS, TaczReloadInspect.press(1000L));
        assertTrue(TaczReloadInspect.isPressing());
        assertFalse(TaczReloadInspect.isInspecting());
        assertEquals(TaczReloadInspect.State.PRESSED, TaczReloadInspect.state());
    }

    @Test
    void shortTapReloadsOnRelease() {
        TaczReloadInspect.press(1000L);
        // 还没到阈值：轮询什么都不做
        assertEquals(TaczReloadInspect.Action.NONE, TaczReloadInspect.poll(1200L));
        // 250ms 松手 → 补一次换弹
        assertEquals(TaczReloadInspect.Action.RELOAD, TaczReloadInspect.release(1250L));
        assertFalse(TaczReloadInspect.isPressing(), "松手后必须回到 IDLE");
        // 之后的事件不再触发任何动作
        assertEquals(TaczReloadInspect.Action.NONE, TaczReloadInspect.release(1400L));
    }

    @Test
    void holdPastThresholdInspectingOnceThenNoReload() {
        TaczReloadInspect.press(1000L);
        assertEquals(TaczReloadInspect.Action.NONE, TaczReloadInspect.poll(1399L), "399ms 还不算长按");
        assertEquals(TaczReloadInspect.Action.INSPECT, TaczReloadInspect.poll(1400L), "满 400ms 转检视");
        assertTrue(TaczReloadInspect.isInspecting());

        // 继续按住：不会重复触发
        assertEquals(TaczReloadInspect.Action.NONE, TaczReloadInspect.poll(1500L));
        assertEquals(TaczReloadInspect.Action.NONE, TaczReloadInspect.poll(3000L));

        // 松手：不换弹（已经检视过），并复位
        assertEquals(TaczReloadInspect.Action.NONE, TaczReloadInspect.release(3200L));
        assertFalse(TaczReloadInspect.isInspecting());
        assertFalse(TaczReloadInspect.isPressing());
    }

    @Test
    void releaseAfterThresholdWithoutPollStillInspecting() {
        TaczReloadInspect.press(1000L);
        // 掉帧导致没 poll 到阈值，但松手时已按住 800ms
        assertEquals(TaczReloadInspect.Action.INSPECT, TaczReloadInspect.release(1800L));
        assertFalse(TaczReloadInspect.isInspecting(), "松手后检视态立即结束");
    }

    @Test
    void releaseWhileIdleDoesNothing() {
        assertEquals(TaczReloadInspect.Action.NONE, TaczReloadInspect.release(500L));
    }

    @Test
    void resetClearsEveryState() {
        TaczReloadInspect.press(1000L);
        TaczReloadInspect.poll(1500L);
        assertTrue(TaczReloadInspect.isInspecting());
        TaczReloadInspect.reset();
        assertFalse(TaczReloadInspect.isInspecting());
        assertFalse(TaczReloadInspect.isPressing());
        assertEquals(TaczReloadInspect.Action.NONE, TaczReloadInspect.poll(2000L));
        assertEquals(TaczReloadInspect.Action.NONE, TaczReloadInspect.release(2000L));
    }

    @Test
    void thresholdIsFourHundredMilliseconds() {
        // 20 tick/s 下 400ms = 8 tick；只要不把常量改成 0/负数就靠这条锁住口径
        assertEquals(400L, TaczReloadInspect.HOLD_TO_INSPECT_MS);
        TaczReloadInspect.press(0L);
        TaczReloadInspect.poll(TaczReloadInspect.HOLD_TO_INSPECT_MS - 1L);
        assertEquals(TaczReloadInspect.Action.INSPECT, TaczReloadInspect.poll(TaczReloadInspect.HOLD_TO_INSPECT_MS));
    }

    @Test
    void inspectAnimationNameMatchesVariants() {
        assertTrue(TaczReloadInspect.isInspectAnimationName("inspect"));
        assertTrue(TaczReloadInspect.isInspectAnimationName("inspect_empty"));
        assertTrue(TaczReloadInspect.isInspectAnimationName("inspect_xmag"));
        assertTrue(TaczReloadInspect.isInspectAnimationName("INSPECT_TACTICAL"));
        assertFalse(TaczReloadInspect.isInspectAnimationName("reload_empty"));
        assertFalse(TaczReloadInspect.isInspectAnimationName("idle"));
        assertFalse(TaczReloadInspect.isInspectAnimationName(""));
        assertFalse(TaczReloadInspect.isInspectAnimationName(null));
    }

    @Test
    void hudHidesAmmoOutsideInspectAndShowsDuringInspect() {
        assertEquals("---", TaczReloadInspect.formatAmmoCountForHud("030", false));
        assertEquals("030", TaczReloadInspect.formatAmmoCountForHud("030", true));
    }
}
