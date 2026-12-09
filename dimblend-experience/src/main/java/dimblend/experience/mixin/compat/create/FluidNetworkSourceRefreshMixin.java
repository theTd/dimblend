package dimblend.experience.mixin.compat.create;

import java.util.function.Supplier;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Slice;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.simibubi.create.content.fluids.FluidNetwork;
import com.simibubi.create.foundation.ICapabilityProvider;
import com.simibubi.create.foundation.ICapabilityProvider.BlockCapabilityCacheProvider;

import net.neoforged.neoforge.fluids.capability.IFluidHandler;

@Mixin(value = FluidNetwork.class, remap = false)
public abstract class FluidNetworkSourceRefreshMixin {

    @Shadow
    private ICapabilityProvider<IFluidHandler> source;

    @Shadow
    private Supplier<ICapabilityProvider<IFluidHandler>> sourceSupplier;

    @ModifyExpressionValue(method = "tick()V",
            at = @At(value = "INVOKE", target = "Lcom/simibubi/create/foundation/ICapabilityProvider;getCapability()Ljava/lang/Object;"),
            slice = @Slice(to = @At(value = "INVOKE",
                    target = "Lnet/neoforged/neoforge/fluids/capability/IFluidHandler;getTanks()I", ordinal = 0)),
            require = 1, allow = 1)
    private Object dimblend$refreshSourceCapability(Object capability) {
        if (capability != null) {
            return capability;
        }
        ICapabilityProvider<IFluidHandler> provider = source;
        if (!(provider instanceof BlockCapabilityCacheProvider<?, ?>) || sourceSupplier == null) {
            return null;
        }

        // FlowSource.FluidHandler already rebuilds this provider in manageSource.
        // Its supplier just reads that field; keep the existing network and route.
        ICapabilityProvider<IFluidHandler> refreshed = sourceSupplier.get();
        if (refreshed == null || refreshed == provider) {
            return null;
        }
        source = refreshed;
        return refreshed.getCapability();
    }
}
