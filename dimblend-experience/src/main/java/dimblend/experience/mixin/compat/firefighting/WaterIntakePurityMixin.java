package dimblend.experience.mixin.compat.firefighting;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;

import dimblend.experience.compat.dirtywater.DirtyWaterCompat;
import dimblend.experience.compat.dirtywater.DirtyWaterPurity;
import dimblend.experience.compat.yat.WaterSourcePurityRules;
import net.neoforged.neoforge.fluids.FluidStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/** Stamp intake water before the normal pipe and wireless delivery paths see it. */
@Pseudo
@Mixin(targets = "com.mikoalopex.createfirefightingadd.content.fluids.water_intake.WaterIntakeBlockEntity", remap = false)
public abstract class WaterIntakePurityMixin {

    @ModifyExpressionValue(method = "fillInternalTank",
            at = @At(value = "NEW",
                    target = "(Lnet/minecraft/world/level/material/Fluid;I)"
                            + "Lnet/neoforged/neoforge/fluids/FluidStack;"),
            remap = false, require = 1, allow = 1)
    private FluidStack dimblend$dirtyInternalTankFill(FluidStack filled) {
        return DirtyWaterCompat.purityAvailable()
                ? DirtyWaterPurity.stampFluidPurity(filled, WaterSourcePurityRules.INFINITE_SOURCE_PURITY)
                : filled;
    }

    @ModifyExpressionValue(method = "tryWirelessTransfer",
            at = @At(value = "NEW",
                    target = "(Lnet/minecraft/world/level/material/Fluid;I)"
                            + "Lnet/neoforged/neoforge/fluids/FluidStack;"),
            remap = false, require = 1, allow = 1)
    private FluidStack dimblend$dirtyWirelessTransfer(FluidStack transferred) {
        return DirtyWaterCompat.purityAvailable()
                ? DirtyWaterPurity.stampFluidPurity(transferred, WaterSourcePurityRules.INFINITE_SOURCE_PURITY)
                : transferred;
    }

}
