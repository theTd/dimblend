package dimblend.experience.compat.cdg;

import net.minecraft.util.Mth;

public final class PumpjackRpmRules {
    public static final float RPM_SCALE_DIVISOR = 4.0F;
    public static final float MIN_START_RPM = 32.0F;
    public static final float MAX_EFFECTIVE_RPM = 256.0F;
    public static final float STRESS_IMPACT = 4.0F;

    public static float scaleSpeed(float rawSpeed) {
        return rawSpeed / RPM_SCALE_DIVISOR;
    }

    public static boolean isBelowStartSpeed(float rawSpeed) {
        return rawSpeed != 0.0F && Math.abs(rawSpeed) < MIN_START_RPM;
    }

    public static boolean canExtract(float rawSpeed) {
        return Math.abs(rawSpeed) >= MIN_START_RPM;
    }

    public static float angleDeltaPerTick(float rawSpeed) {
        return Mth.clamp(Math.abs(scaleSpeed(rawSpeed)), 0.0F, scaleSpeed(MAX_EFFECTIVE_RPM)) / 10.0F;
    }

    private PumpjackRpmRules() {
    }
}
