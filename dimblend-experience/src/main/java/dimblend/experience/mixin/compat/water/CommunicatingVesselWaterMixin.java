package dimblend.experience.mixin.compat.water;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dimblend.experience.compat.water.WaterFluids;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "com.adonis.fluid.block.CommunicatingVessel.CommunicatingVesselBlockEntity", remap = false)
public abstract class CommunicatingVesselWaterMixin {

    @WrapOperation(method = "attemptTransferUsingCache", at = @At(value = "INVOKE",
            target = "Lnet/neoforged/neoforge/fluids/capability/IFluidHandler;drain(Lnet/neoforged/neoforge/fluids/FluidStack;Lnet/neoforged/neoforge/fluids/capability/IFluidHandler$FluidAction;)Lnet/neoforged/neoforge/fluids/FluidStack;"),
            require = 2, allow = 2)
    private FluidStack dimblend$checkSource(IFluidHandler source, FluidStack request, FluidAction action,
            Operation<FluidStack> original) {
        return WaterFluids.dirty(request) ? FluidStack.EMPTY : original.call(source, request, action);
    }

    @WrapOperation(method = "tryFillFromInfinite", at = @At(value = "INVOKE",
            target = "Lnet/neoforged/neoforge/fluids/capability/IFluidHandler;fill(Lnet/neoforged/neoforge/fluids/FluidStack;Lnet/neoforged/neoforge/fluids/capability/IFluidHandler$FluidAction;)I"),
            require = 2, allow = 2)
    private int dimblend$checkInfiniteSource(IFluidHandler target, FluidStack water, FluidAction action,
            Operation<Integer> original) {
        return WaterFluids.dirty(water) ? 0 : original.call(target, water, action);
    }
}
