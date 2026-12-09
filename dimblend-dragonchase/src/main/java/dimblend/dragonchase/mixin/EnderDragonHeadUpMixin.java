package dimblend.dragonchase.mixin;

import dimblend.dragonchase.entity.ChaseDragon;
import dimblend.dragonchase.entity.PhaseBShowcase;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(EnderDragon.class)
public abstract class EnderDragonHeadUpMixin {
    @Inject(method = "getHeadPartYOffset", at = @At("RETURN"), cancellable = true, require = 1, allow = 1)
    private void dragonchase$raiseHead(int part, double[] base, double[] segment, CallbackInfoReturnable<Float> cir) {
        if ((Object) this instanceof ChaseDragon chase && chase.headUpProgress() > 0.0F && (part < 5 || part == 6)) {
            // Positive X rotation moves a forward (-Z) point toward model +Y. The renderer
            // flips Y, making negative X rotation pitch the neck and head upward in world space.
            cir.setReturnValue(Mth.lerp(chase.headUpProgress(), cir.getReturnValueF(), PhaseBShowcase.headPartOffset(part)));
        }
    }
}
