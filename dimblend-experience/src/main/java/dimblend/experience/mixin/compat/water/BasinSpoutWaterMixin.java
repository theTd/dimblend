package dimblend.experience.mixin.compat.water;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.simibubi.create.content.processing.basin.BasinBlockEntity;
import dimblend.experience.compat.water.WaterFluids;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = BasinBlockEntity.class, remap = false)
public abstract class BasinSpoutWaterMixin {

    // Both lookups target the recipient of basin output. Preserve Create's InternalFluidHandler
    // forceFill branch here while leaving the recipient's public drain protection in place.
    @ModifyExpressionValue(method = {"tryClearingSpoutputOverflow()V",
            "acceptOutputsInner(Ljava/util/List;Ljava/util/List;Z)Z"},
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/level/Level;getCapability(Lnet/neoforged/neoforge/capabilities/BlockCapability;Lnet/minecraft/core/BlockPos;Ljava/lang/Object;)Ljava/lang/Object;",
                    ordinal = 1), require = 2, allow = 2)
    private Object dimblend$restoreBasinFillTarget(Object handler) {
        return WaterFluids.unwrapForBasinFill((IFluidHandler) handler);
    }
}
