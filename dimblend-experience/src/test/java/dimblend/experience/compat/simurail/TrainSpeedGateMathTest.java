package dimblend.experience.compat.simurail;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** 无人值守急刹 4 m/s 门 + 持续刹车声 4/2 m/s 滞回（纯函数，见 {@link TrainSpeedGateMath}）。 */
class TrainSpeedGateMathTest {

    @Test
    void emergencyGateIsStrictlyAboveFour() {
        assertFalse(TrainSpeedGateMath.isFast(4.0D));
        assertFalse(TrainSpeedGateMath.isFast(3.99D));
        assertTrue(TrainSpeedGateMath.isFast(4.01D));
        assertFalse(TrainSpeedGateMath.isFast(3.0D));
    }

    @Test
    void sustainedBrakeSoundUsesTheDeliberateFourTwoHysteresis() {
        // START strictly above 4, STOP strictly below 2: exactly 4.0 / 2.0 keep the current state.
        assertEquals(4.0D, TrainBrakeSoundState.START_SPEED);
        assertEquals(2.0D, TrainBrakeSoundState.STOP_SPEED);
        assertEquals(TrainSpeedGateMath.SPEED_THRESHOLD, TrainBrakeSoundState.START_SPEED);
        assertEquals(TrainSpeedGateMath.BRAKE_SOUND_FADE_SPEED, TrainBrakeSoundState.STOP_SPEED);
        assertEquals(2.0D, TrainSpeedGateMath.BRAKE_SOUND_FADE_SPEED);
    }

    @Test
    void bothBrakeAnnouncementsPlayAtTheRecordedPitch() {
        // 2026-11-04 曾把急刹播报降到 0.5；2026-12-05 用户要求调回 1.0，普通施闸一直是 1.0。
        assertEquals(1.0F, TrainSpeedGateMath.brakePitch(true), 1.0E-6F,
                "2026-12-05：末影刹车音调回到 1.0");
        assertEquals(1.0F, TrainSpeedGateMath.brakePitch(false), 1.0E-6F,
                "司机自己施闸一直是 1.0");
        assertEquals(1.0F, TrainSpeedGateMath.EMERGENCY_BRAKE_PITCH, 1.0E-6F);
        assertEquals(1.0F, TrainSpeedGateMath.NORMAL_BRAKE_PITCH, 1.0E-6F);
    }
}
