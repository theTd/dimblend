package dimblend.experience.mixin.compat.water;

import dimblend.experience.compat.water.WaterFluids;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "dev.minhnh.yetanotherthirst.compat.FluidPurityHelper", remap = false)
public abstract class FluidDefaultPurityMixin {

    @Inject(method = "getPurity(Lnet/neoforged/neoforge/fluids/FluidStack;)I", at = @At("HEAD"),
            cancellable = true, require = 1, allow = 1)
    private static void dimblend$waterFluidPurity(FluidStack fluid, CallbackInfoReturnable<Integer> cir) {
        if (fluid.is(Fluids.WATER)) {
            cir.setReturnValue(WaterFluids.purity(fluid));
        }
    }
}
