package dimblend.experience.mixin.compat.water;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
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
@Mixin(targets = "codechicken.enderstorage.tile.TileEnderTank", remap = false)
public abstract class EnderTankWaterMixin {

    @ModifyReturnValue(method = "getFluidHandler", at = @At("RETURN"), require = 1, allow = 1)
    private IFluidHandler dimblend$protectDirectAccess(IFluidHandler handler) {
        return WaterFluids.storage(handler);
    }

    @WrapOperation(method = "ejectLiquid()V", at = @At(value = "INVOKE",
            target = "Lnet/neoforged/neoforge/fluids/capability/IFluidHandler;drain(ILnet/neoforged/neoforge/fluids/capability/IFluidHandler$FluidAction;)Lnet/neoforged/neoforge/fluids/FluidStack;"),
            require = 2, allow = 2)
    private FluidStack dimblend$guardActiveOutput(IFluidHandler tank, int amount, FluidAction action,
            Operation<FluidStack> original) {
        return WaterFluids.drainStorage(tank, amount, action);
    }
}
