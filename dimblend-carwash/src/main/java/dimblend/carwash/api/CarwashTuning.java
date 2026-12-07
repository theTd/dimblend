package dimblend.carwash.api;

import dimblend.carwash.Config;

/** Server-thread entry point for optional configuration panels in other mods. */
public final class CarwashTuning {
    public static boolean isLoaded() {
        return Config.SPEC.isLoaded();
    }

    public static double soilingProbabilityMultiplier() {
        return isLoaded() ? Config.SOILING_PROBABILITY_MULTIPLIER.get() : 0.5D;
    }

    /**
     * Stages the value in memory only. Used by the panel's batch transaction: every owner stages
     * first, then each owner saves once, so a failed later stage can still be rolled back byte-wise.
     */
    public static void stageSoilingProbabilityMultiplier(double value) {
        validate(value);
        Config.SOILING_PROBABILITY_MULTIPLIER.set(value);
    }

    /** One {@code SPEC.save()} for the whole staged batch. */
    public static void saveConfig() {
        Config.SPEC.save();
    }

    public static void setSoilingProbabilityMultiplier(double value) {
        stageSoilingProbabilityMultiplier(value);
        saveConfig();
    }

    private static void validate(double value) {
        if (!Double.isFinite(value) || value < 0.0D || value > 1.0D || (value > 0.0D && value < 0.01D)
                || Math.abs(value * 100.0D - Math.rint(value * 100.0D)) > 1.0E-7D) {
            throw new IllegalArgumentException("Multiplier must be 0.00-1.00 in steps of 0.01");
        }
    }

    private CarwashTuning() {
    }
}
