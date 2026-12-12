package dimblend.experience.compat.create;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.ref.WeakReference;

import org.junit.jupiter.api.Test;

import net.minecraft.core.Direction;

/**
 * {@link DrainEndpointRecovery} 的纯逻辑单测：记账语义不变量（同令牌去重、换令牌重开、
 * forget 后重开、空输入不动手、弱引用回收后清位）。
 */
class DrainEndpointRecoveryTest {

    @Test
    void sameTokenIsClaimedOnlyOncePerFaceAndAction() {
        DrainEndpointRecovery recovery = new DrainEndpointRecovery();
        Object network = new Object();

        assertTrue(recovery.claim(Direction.EAST, DrainEndpointRecovery.Action.RESET_ROUTING, network));
        assertFalse(recovery.claim(Direction.EAST, DrainEndpointRecovery.Action.RESET_ROUTING, network));
        // 同一令牌在别的面、别的动作上互不影响
        assertTrue(recovery.claim(Direction.UP, DrainEndpointRecovery.Action.RESET_ROUTING, network));
        assertTrue(recovery.claim(Direction.EAST, DrainEndpointRecovery.Action.REPRESSURIZE, network));
        assertEquals(3, recovery.size());
    }

    @Test
    void newTokenAtTheSameFaceReopensTheClaim() {
        DrainEndpointRecovery recovery = new DrainEndpointRecovery();
        Object firstConnection = new Object();
        Object replacementConnection = new Object();

        assertTrue(recovery.claim(Direction.DOWN, DrainEndpointRecovery.Action.REPRESSURIZE, firstConnection));
        assertFalse(recovery.claim(Direction.DOWN, DrainEndpointRecovery.Action.REPRESSURIZE, firstConnection));
        // 泵/管道被重建后是另一个连接对象：坏态是新出现的，必须再修一次
        assertTrue(recovery.claim(Direction.DOWN, DrainEndpointRecovery.Action.REPRESSURIZE, replacementConnection));
        assertEquals(1, recovery.size());
    }

    @Test
    void forgettingOneActionKeepsTheOtherClaim() {
        DrainEndpointRecovery recovery = new DrainEndpointRecovery();
        Object token = new Object();

        assertTrue(recovery.claim(Direction.NORTH, DrainEndpointRecovery.Action.RESET_ROUTING, token));
        assertTrue(recovery.claim(Direction.NORTH, DrainEndpointRecovery.Action.REPRESSURIZE, token));

        recovery.forget(Direction.NORTH, DrainEndpointRecovery.Action.RESET_ROUTING);
        assertEquals(1, recovery.size());
        assertTrue(recovery.claim(Direction.NORTH, DrainEndpointRecovery.Action.RESET_ROUTING, token));
        assertFalse(recovery.claim(Direction.NORTH, DrainEndpointRecovery.Action.REPRESSURIZE, token));

        // 整面恢复：两笔账一起清
        recovery.forget(Direction.NORTH);
        assertEquals(0, recovery.size());
        assertTrue(recovery.claim(Direction.NORTH, DrainEndpointRecovery.Action.REPRESSURIZE, token));
    }

    @Test
    void nullInputsNeverTriggerWork() {
        DrainEndpointRecovery recovery = new DrainEndpointRecovery();

        assertFalse(recovery.claim(null, DrainEndpointRecovery.Action.RESET_ROUTING, new Object()));
        assertFalse(recovery.claim(Direction.SOUTH, null, new Object()));
        assertFalse(recovery.claim(Direction.SOUTH, DrainEndpointRecovery.Action.RESET_ROUTING, null));
        assertEquals(0, recovery.size());
        // forget 未知方向/动作为 no-op
        recovery.forget(Direction.SOUTH, DrainEndpointRecovery.Action.RESET_ROUTING);
        recovery.forget(Direction.SOUTH);
        assertEquals(0, recovery.size());
    }

    @Test
    void pruneDropsCollectedTokens() {
        DrainEndpointRecovery recovery = new DrainEndpointRecovery();
        Object collected = new Object();
        WeakReference<Object> witness = new WeakReference<>(collected);

        assertTrue(recovery.claim(Direction.WEST, DrainEndpointRecovery.Action.RESET_ROUTING, collected));
        collected = null;
        for (int i = 0; i < 64 && witness.get() != null; i++) {
            System.gc();
            try {
                Thread.sleep(5);
            } catch (InterruptedException interrupted) {
                Thread.currentThread()
                        .interrupt();
                break;
            }
        }
        if (witness.get() != null) {
            // GC 没赶上（CI 抖动）：至少验证 prune 幂等，不伪造回收结论
            recovery.prune();
            assertEquals(1, recovery.size());
            return;
        }
        recovery.prune();
        assertEquals(0, recovery.size());
    }
}
