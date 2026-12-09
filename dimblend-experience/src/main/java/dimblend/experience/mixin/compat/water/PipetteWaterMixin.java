package dimblend.experience.mixin.compat.water;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dimblend.experience.compat.water.WaterFluids;
import net.neoforged.neoforge.fluids.FluidStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "com.adonis.fluid.block.Pipette.PipetteBlockEntity", remap = false)
public abstract class PipetteWaterMixin {

    @Shadow
    private FluidStack heldFluid;

    @Inject(method = {"depositFluid", "returnFluid"}, at = @At("HEAD"),
            cancellable = true, require = 2, allow = 2)
    private void dimblend$holdLegacyDirtyWater(CallbackInfo ci) {
        if (WaterFluids.dirty(heldFluid)) {
            ci.cancel();
        }
    }

    @WrapOperation(method = "collectFluid", at = @At(value = "INVOKE",
            target = "Lcom/adonis/fluid/content/pipette/FluidInteractionPoint;extract(IZ)Lnet/neoforged/neoforge/fluids/FluidStack;"),
            require = 1, allow = 1)
    private FluidStack dimblend$checkSource(@Coerce Object point, int amount, boolean simulate,
            Operation<FluidStack> original) {
        FluidStack tested = original.call(point, amount, true);
        if (WaterFluids.dirty(tested)) {
            return FluidStack.EMPTY;
        }
        return simulate ? tested : original.call(point, amount, false);
    }
}
