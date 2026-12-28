package dimblend.experience.mixin.compat.sable;

import dev.propulsionteam.propulsionsimulated.content.thruster.SimulatedThrustAdapter;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dimblend.experience.compat.sable.ForceloadThrustPolicy;
import org.joml.Vector3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = SimulatedThrustAdapter.class, remap = false)
public abstract class SimulatedThrustAdapterMixin {
    @Inject(method = "applyImpulseAtPoint", at = @At("RETURN"), require = 1, allow = 1)
    private static void dimblend$recordThrust(ServerSubLevel body, Vector3d point, Vector3d impulse, CallbackInfo ci) {
        ForceloadThrustPolicy.recordThruster(body, point, impulse);
    }
}
