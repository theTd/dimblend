package dimblend.experience.mixin.compat.water;

import com.simibubi.create.content.kinetics.deployer.DeployerFakePlayer;
import com.simibubi.create.content.kinetics.deployer.DeployerHandler;
import dimblend.experience.compat.water.WaterItems;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = DeployerHandler.class, remap = false)
public abstract class DeployerWaterMixin {

    @Inject(method = "activate", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private static void dimblend$refuseDirtyUse(DeployerFakePlayer player, Vec3 origin, BlockPos target, Vec3 extension,
            @Coerce Object mode, CallbackInfo ci) {
        if (WaterItems.dirty(player.getMainHandItem())) {
            ci.cancel();
        }
    }
}
