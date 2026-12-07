package dimblend.experience.mixin.compat.simurail;

import net.neoforged.neoforge.common.ModConfigSpec;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Reads catnip's backing {@code ModConfigSpec.ConfigValue} of a {@code ConfigBase.CValue}.
 *
 * <p>{@code CValue} only exposes {@code get()} and {@code set()}, and the latter saves the whole
 * spec on every call. The tuning batch needs to stage several Simurail values and save once, so it
 * writes the protected {@code value} field directly. {@code ConfigFloat} extends {@code CValue},
 * which is why the accessor lives on the declaring class.
 *
 * <p>An {@code @Accessor} interface is the sanctioned member shape here: this repository's mixin
 * discipline forbids non-private members in class mixins, and accessor interfaces are the official
 * exemption. Wave 2 registers this mixin in {@code dimblend_experience.mixins.json} and gates it
 * on Simurail's presence in {@code DimBlendMixinPlugin}.
 */
@Mixin(targets = "net.createmod.catnip.config.ConfigBase$CValue")
public interface CatnipConfigValueAccessor {

    @Accessor("value")
    ModConfigSpec.ConfigValue<?> dimblend$getValue();
}
