package dimblend.experience.exploration;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * 全局爬梯口径（2026-11-25 LOCKED #1 {@code ladder_global}）+ 顶端跳跃锁存（2026-11-29）。
 */
class LadderClimbRulesTest {

    @Test
    void playerMustHoldJumpToClimb() {
        assertTrue(LadderClimbRules.climbPositionActive(true, true, true));
        assertFalse(LadderClimbRules.climbPositionActive(true, true, false),
                "玩家没按跳跃时不能再自动上爬");
    }

    @Test
    void playerNotOnLadderStaysInactive() {
        assertFalse(LadderClimbRules.climbPositionActive(false, true, true));
        assertFalse(LadderClimbRules.climbPositionActive(false, true, false));
    }

    @Test
    void mobsKeepVanillaClimbingRegardlessOfJumping() {
        assertTrue(LadderClimbRules.climbPositionActive(true, false, false),
                "僵尸等非玩家生物的寻路爬梯必须保持原版");
        assertTrue(LadderClimbRules.climbPositionActive(true, false, true));
        assertFalse(LadderClimbRules.climbPositionActive(false, false, true));
    }

    @Test
    void upwardsBoostStaysVanilla() {
        assertTrue(LadderClimbRules.CLIMB_UP_SPEED == 0.2D,
                "上爬速度是原版 0.2，改它不属于本条口径");
    }

    // ---------------------------------------------------------- 顶端跳跃锁存

    @Test
    void latchSetsOnlyForClientPlayerClimbingUpwards() {
        assertTrue(LadderClimbRules.shouldLatch(true, true, true, true, true),
                "客户端玩家按住跳跃、在攀爬位、且真实上升 → 上锁");

        assertFalse(LadderClimbRules.shouldLatch(true, true, true, true, false),
                "贴着梯子但 deltaMovement.y <= 0（被顶住/滑落）不上锁");
        assertFalse(LadderClimbRules.shouldLatch(true, true, true, false, true),
                "没按跳跃当然不上锁");
        assertFalse(LadderClimbRules.shouldLatch(true, true, false, true, true),
                "不在攀爬位不上锁");
        assertFalse(LadderClimbRules.shouldLatch(false, true, true, true, true),
                "非玩家（僵尸寻路爬梯）不参与这套锁存");
        assertFalse(LadderClimbRules.shouldLatch(true, false, true, true, true),
                "服务端不置锁：服务端 jumping 恒 false，锁定没有意义");
    }

    @Test
    void latchClearsOnReleaseOrWater() {
        assertFalse(LadderClimbRules.shouldClearLatch(true, false),
                "还按着跳跃、也不在水里 → 锁存保留（正是顶端站在平台时需要的）");
        assertTrue(LadderClimbRules.shouldClearLatch(false, false),
                "松开跳跃 → 清零，下一次按下可正常起跳");
        assertTrue(LadderClimbRules.shouldClearLatch(true, true),
                "入水 → 清零（游泳上浮依赖 jumping，不能在浅水站立位被锁掉）");
        assertTrue(LadderClimbRules.shouldClearLatch(false, true));
    }

    @Test
    void latchSuppressesTopJumpWithoutTouchingJumping() {
        assertTrue(LadderClimbRules.suppressesTopJump(true, true, true));
        assertFalse(LadderClimbRules.suppressesTopJump(true, true, false),
                "没有锁存 → 正常跳跃");
        assertFalse(LadderClimbRules.suppressesTopJump(true, false, true));
        assertFalse(LadderClimbRules.suppressesTopJump(false, true, true),
                "非玩家不受影响");
    }

    @Test
    void latchLifecycleReproducesTopOfLadderBounce() {
        // 模拟：按住跳跃沿梯子上升 3 tick → 到顶落到平台，jumping 仍为 true
        boolean jumping = true;
        boolean latch = false;
        for (int tick = 0; tick < 3; tick++) {
            // aiStep HEAD：还按着跳跃、不入水 → 不清
            if (latch && LadderClimbRules.shouldClearLatch(jumping, false)) {
                latch = false;
            }
            // aiStep 跳跃块：锁存期间不跳（前两 tick 还没上锁，允许第一次地面起跳）
            boolean suppressed = LadderClimbRules.suppressesTopJump(true, jumping, latch);
            assertTrue(suppressed || tick <= 1, "首 tick 允许原版起跳，之后上锁即压制");
            // travel 末：上升 ⇒ 上锁
            latch = latch || LadderClimbRules.shouldLatch(true, true, true, jumping, true);
        }
        assertTrue(latch, "爬梯期间应已上锁");

        // 到顶站上平台：仍按住跳跃，原版会原地起跳，锁存必须压住
        assertTrue(LadderClimbRules.suppressesTopJump(true, jumping, latch),
                "锁存期间必须压制 jumpFromGround()");

        // 松开再按：先清锁存，再正常起跳
        jumping = false;
        if (LadderClimbRules.shouldClearLatch(jumping, false)) {
            latch = false;
        }
        assertFalse(LadderClimbRules.suppressesTopJump(true, true, latch),
                "松开后重新按下必须能正常跳跃");
    }
}
