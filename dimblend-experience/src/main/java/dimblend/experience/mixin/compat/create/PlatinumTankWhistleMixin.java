package dimblend.experience.mixin.compat.create;

import com.simibubi.create.content.decoration.steamWhistle.WhistleBlock;
import dimblend.experience.compat.create.PlatinumFluidTankBoilerRules;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = WhistleBlock.class, remap = false)
public abstract class PlatinumTankWhistleMixin {
    @Inject(method = "canSurvive", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$rejectPlatinum(BlockState state, LevelReader level, BlockPos pos,
            CallbackInfoReturnable<Boolean> cir) {
        if (PlatinumFluidTankBoilerRules.isPlatinum(level.getBlockState(pos.relative(WhistleBlock.getAttachedDirection(state))))) {
            cir.setReturnValue(false);
        }
    }
}
