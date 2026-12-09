package dimblend.experience.mixin.compat.water;

import com.adonis.fluid.block.CopperTap.CopperTapBlockEntity;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dimblend.experience.compat.water.WaterFluids;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = CopperTapBlockEntity.class, remap = false)
public abstract class CopperTapWaterMixin {

    @Shadow
    private FluidStack pendingFluid;

    @Shadow
    private void cancelItemFilling() {
        throw new AssertionError();
    }

    @Inject(method = "finishItemFilling", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$cancelLegacyDirtyFill(CallbackInfo ci) {
        if (WaterFluids.dirty(pendingFluid)) {
            cancelItemFilling();
            ci.cancel();
        }
    }

    @WrapOperation(method = "tryTransferFluid", at = @At(value = "INVOKE",
            target = "Lnet/neoforged/neoforge/fluids/capability/IFluidHandler;drain(ILnet/neoforged/neoforge/fluids/capability/IFluidHandler$FluidAction;)Lnet/neoforged/neoforge/fluids/FluidStack;"),
            require = 1, allow = 1)
    private FluidStack dimblend$checkTapSource(IFluidHandler source, int amount, IFluidHandler.FluidAction action,
            Operation<FluidStack> original) {
        FluidStack water = original.call(source, amount, action);
        return WaterFluids.dirty(water) ? FluidStack.EMPTY : water;
    }

    @WrapOperation(method = "finishItemFilling", at = @At(value = "INVOKE",
            target = "Lnet/neoforged/neoforge/fluids/capability/IFluidHandler;drain(Lnet/neoforged/neoforge/fluids/FluidStack;Lnet/neoforged/neoforge/fluids/capability/IFluidHandler$FluidAction;)Lnet/neoforged/neoforge/fluids/FluidStack;"),
            require = 1, allow = 1)
    private FluidStack dimblend$checkQueuedTapFill(IFluidHandler source, FluidStack pending,
            IFluidHandler.FluidAction action, Operation<FluidStack> original) {
        return WaterFluids.drainStorage(source, pending, action);
    }
}
