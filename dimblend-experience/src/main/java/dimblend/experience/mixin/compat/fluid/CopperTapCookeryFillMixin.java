package dimblend.experience.mixin.compat.fluid;

import com.adonis.fluid.block.CopperTap.CopperTapBlockEntity;
import dimblend.experience.compat.fluid.CookeryCopperTapSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Route the copper tap’s accepted water into stockpots and kettles. */
@Mixin(value = CopperTapBlockEntity.class, remap = false)
public abstract class CopperTapCookeryFillMixin {

    @Shadow
    private FluidStack renderingFluid;

    @Shadow
    private void sendFillingParticles(BlockPos targetPos, FluidStack fluid) {
    }

    @Inject(
            method = "tryProcess(Lnet/neoforged/neoforge/fluids/capability/IFluidHandler;"
                    + "Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;"
                    + "Lnet/minecraft/core/BlockPos;)Z",
            at = @At("HEAD"),
            cancellable = true,
            require = 1,
            allow = 1
    )
    private void dimblend$fillCookeryPotOrKettle(
            IFluidHandler source,
            BlockPos targetPos,
            Direction facing,
            BlockPos sourcePos,
            CallbackInfoReturnable<Boolean> cir
    ) {
        CopperTapBlockEntity self = (CopperTapBlockEntity) (Object) this;
        Level level = self.getLevel();
        CookeryCopperTapSupport.TapFill attempt = CookeryCopperTapSupport.tryFillBelow(level, targetPos, source);
        if (attempt.filled() && level != null) {
            FluidStack drained = attempt.fluid();
            this.renderingFluid = drained.copy();
            level.playSound(null, targetPos, SoundEvents.BUCKET_EMPTY, SoundSource.BLOCKS, 0.5F, 0.9F);
            this.sendFillingParticles(targetPos, drained);
            self.notifyUpdate();
            cir.setReturnValue(true);
        }
    }
}
