package dimblend.experience.mixin.compat.sable;

import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dimblend.experience.compat.sable.ForceloadThrustPolicy;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = ServerSubLevel.class, remap = false)
public abstract class ServerSubLevelThrustMixin {
    @Inject(method = "applyQueuedForces(Ldev/ryanhcode/sable/sublevel/system/SubLevelPhysicsSystem;Ldev/ryanhcode/sable/api/physics/handle/RigidBodyHandle;D)V",
            at = @At("HEAD"), require = 1, allow = 1)
    private void dimblend$suppressForceloadThrust(CallbackInfo ci) {
        ForceloadThrustPolicy.suppressAllPropulsion((ServerSubLevel) (Object) this);
    }
}
