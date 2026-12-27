package dimblend.experience.mixin.compat.create;

import com.simibubi.create.content.kinetics.steamEngine.SteamEngineBlock;
import dimblend.experience.compat.create.PlatinumFluidTankBoilerRules;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.LevelReader;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = SteamEngineBlock.class, remap = false)
public abstract class PlatinumTankSteamEngineMixin {
    @Inject(method = "canAttach", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private static void dimblend$rejectPlatinum(LevelReader level, BlockPos pos, Direction direction,
            CallbackInfoReturnable<Boolean> cir) {
        if (PlatinumFluidTankBoilerRules.isPlatinum(level.getBlockState(pos.relative(direction)))) {
            cir.setReturnValue(false);
        }
    }
}
