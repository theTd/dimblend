package dimblend.experience.mixin.compat.water;

import dimblend.experience.compat.water.WaterFluids;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "net.p3pp3rf1y.sophisticatedcore.upgrades.tank.TankUpgradeWrapper", remap = false)
public abstract class BackpackTankWaterMixin {

    @Shadow
    private FluidStack contents;

    @Inject(method = "drain", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$protectBackpackTank(int amount, FluidAction action, boolean ignoreLimit,
            CallbackInfoReturnable<FluidStack> cir) {
        if (WaterFluids.dirty(contents)) {
            cir.setReturnValue(FluidStack.EMPTY);
        }
    }
}
