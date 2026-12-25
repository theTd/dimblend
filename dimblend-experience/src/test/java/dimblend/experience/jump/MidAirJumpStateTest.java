package dimblend.experience.jump;

import io.netty.buffer.Unpooled;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 逐 tick 钉死真实 {@code LocalPlayer.aiStep} 时序：地面按下的那个 tick 传入的
 * {@code onGround} 必须是移动前的 true，空中续按必须是 {@code prevJumping=true}。
 */
class MidAirJumpStateTest {

    @Test
    void holdingSpaceAfterGroundJumpNeverTriggersMidAirJump() {
        MidAirJumpState state = new MidAirJumpState();
        // 地面起跳 tick：移动前仍在地面，按下沿成立，但 eligible=false。
        assertFalse(tick(state, true, false, true));
        // 离地后一直按住空格：没有新的按下沿。
        for (int i = 0; i < 20; i++) {
            assertFalse(tick(state, false, true, true));
        }
        assertFalse(state.isUsed());
    }

    @Test
    void releasingAndPressingAgainInAirTriggersExactlyOncePerAirbornePhase() {
        MidAirJumpState state = new MidAirJumpState();
        assertFalse(tick(state, true, false, true));   // 地面起跳
        assertFalse(tick(state, false, true, false));  // 空中松开
        assertTrue(tick(state, false, false, true));   // 空中再按 -> 二段跳
        assertTrue(state.isUsed());
        assertFalse(tick(state, false, true, false));  // 再松开
        assertFalse(tick(state, false, false, true));  // 同一滞空再按 -> 拒绝
    }

    @Test
    void walkingOffACliffAllowsOneJumpToBreakTheFall() {
        MidAirJumpState state = new MidAirJumpState();
        // 没有地面起跳，直接坠落：上一 tick 未按键。
        assertFalse(tick(state, false, false, false));
        assertTrue(tick(state, false, false, true));
        assertFalse(tick(state, false, true, false));
        assertFalse(tick(state, false, false, true));
    }

    @Test
    void everyRechargeStateRefillsOneMidAirJump() {
        for (int mode = 0; mode < 6; mode++) {
            MidAirJumpState state = new MidAirJumpState();
            assertTrue(tick(state, false, false, true));
            assertFalse(tick(state, false, true, false));
            boolean recharged = switch (mode) {
                case 0 -> tick(state, true, false, false, false, false, false, false, false, false, 0, false, false);
                case 1 -> tick(state, false, true, false, false, false, false, false, false, false, 0, false, false);
                case 2 -> tick(state, false, false, true, false, false, false, false, false, false, 0, false, false);
                case 3 -> tick(state, false, false, false, true, false, false, false, false, false, 0, false, false);
                case 4 -> tick(state, false, false, false, false, true, false, false, false, false, 0, false, false);
                case 5 -> tick(state, false, false, false, false, false, true, false, false, false, 0, false, false);
                default -> throw new AssertionError(mode);
            };
            assertFalse(recharged, "recharge tick must never itself trigger a jump, mode " + mode);
            assertFalse(state.isUsed(), "recharge must clear the per-airborne flag, mode " + mode);
            assertTrue(tick(state, false, false, true), "one jump after recharge, mode " + mode);
            assertFalse(tick(state, false, true, false));
            assertFalse(tick(state, false, false, true), "still only one per airborne phase, mode " + mode);
        }
    }

    @Test
    void eachEligibilityGuardBlocksTriggering() {
        // 全部放行的基准。
        assertTrue(MidAirJumpRules.eligible(false, false, false, false, false, false, false, false, false));
        assertFalse(MidAirJumpRules.eligible(true, false, false, false, false, false, false, false, false));
        assertFalse(MidAirJumpRules.eligible(false, true, false, false, false, false, false, false, false));
        assertFalse(MidAirJumpRules.eligible(false, false, true, false, false, false, false, false, false));
        assertFalse(MidAirJumpRules.eligible(false, false, false, true, false, false, false, false, false));
        assertFalse(MidAirJumpRules.eligible(false, false, false, false, true, false, false, false, false));
        assertFalse(MidAirJumpRules.eligible(false, false, false, false, false, true, false, false, false));
        assertFalse(MidAirJumpRules.eligible(false, false, false, false, false, false, true, false, false));
        assertFalse(MidAirJumpRules.eligible(false, false, false, false, false, false, false, true, false));
        assertFalse(MidAirJumpRules.eligible(false, false, false, false, false, false, false, false, true));

        MidAirJumpState state = new MidAirJumpState();
        assertFalse(tick(state, false, false, false, false, false, false, false, true, false, 0, false, true));
        assertFalse(state.isUsed());
    }

    @Test
    void autoJumpSpoofedKeyPressIsNotARisingEdge() {
        assertTrue(MidAirJumpRules.pressedRisingEdge(true, false, 0));
        assertFalse(MidAirJumpRules.pressedRisingEdge(true, false, 1));
        assertFalse(MidAirJumpRules.pressedRisingEdge(true, true, 0));
        assertFalse(MidAirJumpRules.pressedRisingEdge(false, false, 0));

        MidAirJumpState state = new MidAirJumpState();
        assertFalse(tick(state, false, false, false, false, false, false, false, false, false, 1, false, true));
        assertFalse(state.isUsed());
    }

    @Test
    void togglingOffCreativeFlightMidAirDoesNotBounceUpward() {
        MidAirJumpState state = new MidAirJumpState();
        // 双击空格取消创造飞行的那一 tick：HEAD 时 wasFlying=true，aiStep 中途 abilities.flying 翻成 false；
        // flyingOrJustStopped=true 必须抑制该上升沿，落地前若再次单按仍保留一次空中跳。
        boolean flyingOrJustStopped = false || true;
        assertFalse(tick(state, false, false, false, false, flyingOrJustStopped, false, false, false, false, 0,
                false, true));
        assertFalse(state.isUsed());
        assertFalse(tick(state, false, true, false)); // 松开空格
        assertTrue(tick(state, false, false, true));  // 下落途中再按一次可正常二段跳
    }

    @Test
    void protocolVersionIsBumpedForTheFallDistanceFloatWireFormat() {
        // 载荷线格式从 0 字节 unit 改成 4 字节 FLOAT（fallDistance），协议版本必须是 "2"
        assertEquals("2", MidAirJumpNetwork.PROTOCOL_VERSION);
    }

    @Test
    void payloadCodecRoundTripsFallDistanceAndSanitizesBadValues() {
        var original = new MidAirJumpPayload(23.5F);
        var buffer = Unpooled.buffer();
        try {
            MidAirJumpPayload.STREAM_CODEC.encode(buffer, original);
            assertEquals(4, buffer.readableBytes(), "fallDistance 作为单个 float 入包");
            assertEquals(original, MidAirJumpPayload.STREAM_CODEC.decode(buffer));
        } finally {
            buffer.release();
        }
        assertEquals(0.0F, new MidAirJumpPayload().fallDistance(), "旧无参调用等价于 0 格下落");
        assertEquals(0.0F, new MidAirJumpPayload(-3.0F).fallDistance());
        assertEquals(0.0F, new MidAirJumpPayload(Float.NaN).fallDistance());
        assertEquals(0.0F, new MidAirJumpPayload(Float.POSITIVE_INFINITY).fallDistance());
        assertEquals(18.0F, MidAirJumpRules.sanitizeFallDistance(18.0F));
        assertEquals(0.0F, MidAirJumpRules.sanitizeFallDistance(Float.NEGATIVE_INFINITY));
    }

    @Test
    void acceptedRequestCarriesSanitizedFallDistance() {
        MidAirJumpServerState state = new MidAirJumpServerState();
        assertTrue(state.request(10, false, true, 17.5F));
        assertEquals(17.5F, state.acceptedFallDistance());
        assertFalse(state.request(10, false, true, 30.0F), "同一滞空只能一次");
        assertEquals(17.5F, state.acceptedFallDistance(), "被拒请求不得覆写");

        MidAirJumpServerState bad = new MidAirJumpServerState();
        assertTrue(bad.request(0, false, true, Float.NaN));
        assertEquals(0.0F, bad.acceptedFallDistance(), "NaN 下落高度按 0 处理，不能倒灌落地喷射");

        MidAirJumpServerState negative = new MidAirJumpServerState();
        assertTrue(negative.request(0, false, true, -12.0F));
        assertEquals(0.0F, negative.acceptedFallDistance());
    }

    @Test
    void graceWindowAcceptsWithTheFallDistanceSavedWhenTheRequestArrived() {
        MidAirJumpServerState state = new MidAirJumpServerState();
        // 移动包先到（服务端此刻还把玩家判为 onGround）：登记等待腾空，保存这次请求的 20.0 格下落
        assertFalse(state.request(100, true, true, 20.0F));
        // 下一 tick 服务端看到已腾空：宽限期接受，仍用登记时保存的 20.0 格
        assertTrue(state.tick(101, false, false, true));
        assertEquals(20.0F, state.acceptedFallDistance());
        // 同一滞空已用：再请求被拒，已接受的下落高度不被覆写
        assertFalse(state.request(101, false, true, 40.0F));
        assertEquals(20.0F, state.acceptedFallDistance());
    }

    @Test
    void graceWindowExpiresAfterTwoTicksWithoutAccepting() {
        MidAirJumpServerState late = new MidAirJumpServerState();
        assertFalse(late.request(100, true, true, 25.0F));
        assertFalse(late.tick(103, false, false, true), "103 - 100 = 3 > 2，超时拒绝");
        assertEquals(0.0F, late.acceptedFallDistance());
        // 超时不算用掉次数：之后腾空中的正常请求仍能用它自己的下落高度被接受
        assertTrue(late.request(103, false, true, 5.0F));
        assertEquals(5.0F, late.acceptedFallDistance());
    }

    private static boolean tick(MidAirJumpState state, boolean onGround, boolean prevJumping,
                               boolean currentJumping) {
        return tick(state, onGround, false, false, false, false, false, false, false, false, 0,
                prevJumping, currentJumping);
    }

    private static boolean tick(MidAirJumpState state, boolean onGround, boolean inFluid, boolean climbable,
                                boolean passenger, boolean flying, boolean fallFlying, boolean spectator,
                                boolean levitation, boolean dead, int autoJumpTime,
                                boolean prevJumping, boolean currentJumping) {
        boolean recharge = MidAirJumpRules.shouldRecharge(onGround, inFluid, climbable, passenger,
                flying, fallFlying);
        boolean eligible = MidAirJumpRules.eligible(onGround, flying, fallFlying, passenger, spectator,
                inFluid, climbable, levitation, dead);
        boolean pressed = MidAirJumpRules.pressedRisingEdge(currentJumping, prevJumping, autoJumpTime);
        return state.tick(recharge, eligible, pressed);
    }
}
