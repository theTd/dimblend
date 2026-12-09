package dimblend.experience.mixin.compat.water;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dimblend.experience.compat.water.WaterFluids;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "com.mikoalopex.createfirefightingadd.content.fluids.nozzle.BucketControllerBlockEntity", remap = false)
public abstract class WirelessReceiverWaterMixin {

    @ModifyReturnValue(method = "getTankHandler", at = @At("RETURN"), require = 1, allow = 1)
    private IFluidHandler dimblend$protectWirelessReceiver(IFluidHandler handler) {
        // Wireless callers can still fill this handler. No external caller may drain its dirty contents.
        return WaterFluids.storage(handler);
    }
}
