package dimblend.experience.tuning;

import dimblend.carwash.api.CarwashTuning;

/** Only loaded after the dimblend_carwash presence check. */
final class CarwashTuningBridge {
    static boolean isLoaded() { return CarwashTuning.isLoaded(); }
    static double get() { return CarwashTuning.soilingProbabilityMultiplier(); }
    static void set(double value) { stage(value); persist(); }

    /** In-memory write only; the batch transaction saves once after every owner staged. */
    static void stage(double value) { CarwashTuning.stageSoilingProbabilityMultiplier(value); }

    /** One config save for the staged value. Server thread. */
    static void persist() { CarwashTuning.saveConfig(); }

    private CarwashTuningBridge() {
    }
}
