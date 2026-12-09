package dimblend.experience.mixin.compat.water;

import dimblend.experience.compat.water.WaterFluids;
import net.neoforged.neoforge.fluids.FluidStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Pseudo
@Mixin(targets = "dev.minhnh.yetanotherthirst.core.block.FilterFrameBlockEntity$PurityBlendingTank", remap = false)
public abstract class FilterTankWaterMixin {

    @ModifyVariable(method = "fill", at = @At("HEAD"), argsOnly = true, ordinal = 0, require = 1, allow = 1)
    private FluidStack dimblend$normalizeIncomingWater(FluidStack incoming) {
        return WaterFluids.normalize(incoming);
    }
}
