package dimblend.mixin;

import com.mojang.datafixers.util.Either;
import dimblend.worldgen.OverworldBiomeSourcePairing.RuntimeParameters;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterList;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(MultiNoiseBiomeSource.class)
abstract class MultiNoiseBiomeSourcePairingMixin implements RuntimeParameters {
    @Shadow @Final
    private Either<Climate.ParameterList<Holder<Biome>>, Holder<MultiNoiseBiomeSourceParameterList>> parameters;

    @Unique
    private Climate.ParameterList<Holder<Biome>> dimblend$pairedParameters;

    @Override
    @Nullable
    public Climate.ParameterList<Holder<Biome>> dimblend$explicitParameters() {
        return this.parameters.left().orElse(null);
    }

    @Override
    public void dimblend$pairParameters(Climate.ParameterList<Holder<Biome>> parameters) {
        this.dimblend$pairedParameters = parameters;
    }

    @Inject(method = "parameters()Lnet/minecraft/world/level/biome/Climate$ParameterList;",
            at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$usePairedParameters(CallbackInfoReturnable<Climate.ParameterList<Holder<Biome>>> cir) {
        // Keep the codec's preset. During createBiomes, TerraBlender clones the source
        // and installs a direct list with per-chunk uniqueness state via its accessor.
        if (this.dimblend$pairedParameters != null && this.parameters.right().isPresent()) {
            cir.setReturnValue(this.dimblend$pairedParameters);
        }
    }
}
