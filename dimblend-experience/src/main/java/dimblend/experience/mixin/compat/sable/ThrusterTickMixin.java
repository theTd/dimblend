package dimblend.experience.mixin.compat.sable;

import dev.propulsionteam.propulsionsimulated.content.thruster.AbstractThrusterBlockEntity;
import dimblend.experience.compat.sable.ThrusterMountGuard;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = AbstractThrusterBlockEntity.class, remap = false)
public abstract class ThrusterTickMixin {
    @Inject(method = "tick()V", at = @At("HEAD"), require = 1, allow = 1)
    private void dimblend$checkMount(CallbackInfo ci) {
        BlockEntity block = (BlockEntity) (Object) this;
        if (!block.isRemoved() && block.getLevel() instanceof ServerLevel level) {
            ThrusterMountGuard.tick(level, block);
        }
    }
}
