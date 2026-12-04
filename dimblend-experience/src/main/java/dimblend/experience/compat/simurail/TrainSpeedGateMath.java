package dimblend.experience.compat.simurail;

/** Independent speed gates for unattended braking and the sustained brake sound. */
public final class TrainSpeedGateMath {
    /** Emergency braking starts strictly above 4 m/s, independently of the sound setting. */
    public static final double SPEED_THRESHOLD = 4.0D;
    /**
     * The sustained normal brake sound fades out strictly below 2 m/s.
     *
     * <p>The gap to {@link #SPEED_THRESHOLD} is the deliberate 4/2 hysteresis: a brake
     * application that slows the train below 2 m/s stays "already played" and only a real
     * signal release re-arms the next one-shot (batch 1204 requirement 6).
     */
    public static final double BRAKE_SOUND_FADE_SPEED = 2.0D;

    public static boolean isFast(double absSpeed) {
        return absSpeed > SPEED_THRESHOLD;
    }

    /** Pitch of the ordinary brake sound, i.e. every application the driver causes. */
    public static final float NORMAL_BRAKE_PITCH = 1.0F;
    /**
     * Pitch of the announcement a deadman (unattended) latch produces.
     *
     * <p>2026-11-04 lowered it to 0.5 for the emergency announcement; the user restored it to
     * 1.0 on 2026-12-05 ("末影刹车有调过 pitch，也得调回 1.0"), so both brake announcements now
     * play at the recorded pitch. The constant stays so a future retune has one place to touch.</p>
     */
    public static final float EMERGENCY_BRAKE_PITCH = 1.0F;

    /**
     * The pitch for one brake application.
     *
     * <p>Both the driver's sustained brake and the latch's ender announcement play at
     * {@code 1.0}: the 2026-11-04 down-pitch of the emergency announcement was reverted by the
     * user on 2026-12-05. The per-application split is kept because the two announcements are
     * separate sound events and may drift apart again.</p>
     */
    public static float brakePitch(boolean emergencyLatched) {
        return emergencyLatched ? EMERGENCY_BRAKE_PITCH : NORMAL_BRAKE_PITCH;
    }

    private TrainSpeedGateMath() {
    }
}
