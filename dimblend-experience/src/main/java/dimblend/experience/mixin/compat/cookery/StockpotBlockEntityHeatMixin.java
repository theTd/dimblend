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
 * Strict heat-source whitelist for the Kaleidoscope Cookery stockpot ({@code StockpotBlockEntity}):
 * lit (non-smoldering) five stoves, lit plain campfires, or lit steamer campfire; Twilight's
 * fiery stockpot keeps its self-sustaining heat exemption.
 */
@Pseudo
@Mixin(targets = "com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.StockpotBlockEntity", remap = false)
public abstract class StockpotBlockEntityHeatMixin extends BlockEntity {

    private StockpotBlockEntityHeatMixin(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    @Inject(method = "hasHeatSource(Lnet/minecraft/world/level/Level;)Z",
            at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$strictHeatSource(Level level, CallbackInfoReturnable<Boolean> cir) {
        if (level == null) {
            return;
        }
        if (CookwareHeatRules.isFieryPotBlock(this.getBlockState())) {
            cir.setReturnValue(true);
            return;
        }
        cir.setReturnValue(CookwareHeatRules.hasHeatForStockpot(level, this.getBlockPos()));
    }
}