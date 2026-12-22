package dimblend.experience.mixin.compat.cookery;

import dimblend.experience.compat.cookery.CookwareHeatRules;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Strict heat-source whitelist for the Kaleidoscope Cookery teapot ({@code TeapotBlockEntity}):
 * only the five lit (non-smoldering) stoves; campfires, steamer campfires, lava and everything
 * else are not a teapot heat source.
 */
@Pseudo
@Mixin(targets = "com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.TeapotBlockEntity", remap = false)
public abstract class TeapotBlockEntityHeatMixin extends BlockEntity {

    private TeapotBlockEntityHeatMixin(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    @Inject(method = "hasHeatSource(Lnet/minecraft/world/level/Level;)Z",
            at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$strictHeatSource(Level level, CallbackInfoReturnable<Boolean> cir) {
        if (level == null) {
            return;
        }
        cir.setReturnValue(CookwareHeatRules.hasHeatForTeapot(level, this.getBlockPos()));
    }
}