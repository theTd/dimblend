package dimblend.experience.mixin.compat.water;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.content.fluids.hosePulley.HosePulleyFluidHandler;
import com.simibubi.create.foundation.fluid.SmartFluidTank;
import dimblend.experience.compat.water.HoseWaterSource;
import dimblend.experience.compat.water.WaterFluids;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = HosePulleyFluidHandler.class, remap = false)
public abstract class HoseStorageWaterMixin implements HoseWaterSource {

    @Shadow
    private SmartFluidTank internalTank;

    @Unique
    private boolean dimblend$worldWaterRemainder;

    @Override
    public boolean dimblend$hasWorldWaterRemainder() {
        return dimblend$worldWaterRemainder;
    }

    @Override
    public void dimblend$setWorldWaterRemainder(boolean fromWorld) {
        dimblend$worldWaterRemainder = fromWorld;
    }

    @Inject(method = "fill", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$refuseDirtyExternalSupply(FluidStack incoming, FluidAction action,
            CallbackInfoReturnable<Integer> cir) {
        if (WaterFluids.dirty(incoming)) {
            cir.setReturnValue(0);
        }
    }

    @Inject(method = "drainInternal", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$sealStoredRawWater(int amount, FluidStack request, FluidAction action,
            CallbackInfoReturnable<FluidStack> cir) {
        if (amount <= 0 || (WaterFluids.dirty(internalTank.getFluid()) && !dimblend$worldWaterRemainder)) {
            cir.setReturnValue(FluidStack.EMPTY);
        }
    }

    @WrapOperation(method = "drainInternal", at = @At(value = "INVOKE",
            target = "Lcom/simibubi/create/foundation/fluid/SmartFluidTank;drain(ILnet/neoforged/neoforge/fluids/capability/IFluidHandler$FluidAction;)Lnet/neoforged/neoforge/fluids/FluidStack;"),
            require = 3, allow = 3)
    private FluidStack dimblend$protectHoseBuffer(SmartFluidTank tank, int amount, FluidAction action,
            Operation<FluidStack> original) {
        FluidStack drained = original.call(tank, amount, action);
        if (action.execute() && tank.isEmpty()) {
            dimblend$worldWaterRemainder = false;
        }
        return drained;
    }

    @WrapOperation(method = "drainInternal", at = @At(value = "INVOKE",
            target = "Lcom/simibubi/create/foundation/fluid/SmartFluidTank;setFluid(Lnet/neoforged/neoforge/fluids/FluidStack;)V"),
            require = 1, allow = 1)
    private void dimblend$trackWorldPickupRemainder(SmartFluidTank tank, FluidStack water, Operation<Void> original) {
        dimblend$worldWaterRemainder = WaterFluids.dirty(water);
        original.call(tank, water);
    }
}
