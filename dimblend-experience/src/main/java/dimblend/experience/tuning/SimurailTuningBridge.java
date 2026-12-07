package dimblend.experience.tuning;

import com.crystaelix.simurail.config.SimurailConfig;
import dimblend.experience.mixin.compat.simurail.CatnipConfigValueAccessor;
import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * Only loaded after the simurail presence check. Simurail's own server config stays the only
 * source of truth: the bogie roll torque cap is its {@code bogeyAngularSpringMaxTorque}.
 *
 * <p>Catnip's {@code CValue#set} saves the file immediately. The batch transaction needs staging
 * without a save, so this bridge reaches through {@link CatnipConfigValueAccessor} to the backing
 * NeoForge {@code ConfigValue}, writes it in memory, and saves Simurail's spec exactly once.
 */
final class SimurailTuningBridge {
    static boolean isLoaded() {
        ModConfigSpec specification = SimurailConfig.SERVER.specification;
        return specification != null && specification.isLoaded();
    }

    static double get() {
        return SimurailConfig.SERVER.physics.bogeyAngularSpringMaxTorque.get();
    }

    /** Single-option compatibility path: stage afterwards one explicit save. */
    static void set(double value) {
        stage(value);
        persist();
    }

    /** Server thread: writes the backing config value without saving Simurail's file. */
    static void stage(double value) {
        ModConfigSpec.ConfigValue<?> raw = ((CatnipConfigValueAccessor) (Object)
                SimurailConfig.SERVER.physics.bogeyAngularSpringMaxTorque).dimblend$getValue();
        if (!(raw instanceof ModConfigSpec.DoubleValue doubleValue)) {
            throw new IllegalStateException("Simurail bogie roll torque is not a double config value");
        }
        doubleValue.set(value);
    }

    /** One spec save for the staged value. Server thread. */
    static void persist() {
        SimurailConfig.SERVER.specification.save();
    }

    private SimurailTuningBridge() {
    }
}
