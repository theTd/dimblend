package dimblend.experience.mixin.ignition;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dimblend.experience.compat.cdg.LighterParity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import static dimblend.experience.ignition.IgnitionTargets.BLOCK_USE;
import static dimblend.experience.ignition.IgnitionTargets.FLINT_AND_STEEL;

@Mixin(targets = "com.bmt.kaleidoscope_chinesefood.block.FirecrackerBlock", remap = false)
abstract class FestiveFirecrackerLighterMixin {
    @ModifyExpressionValue(method = BLOCK_USE, at = @At(value = "FIELD", target = FLINT_AND_STEEL),
            require = 1, allow = 1)
    private Item dimblend$acceptLitLighter(Item flintAndSteel, ItemStack stack, BlockState state, Level level) {
        return LighterParity.isLitLighter(stack, level) ? stack.getItem() : flintAndSteel;
    }
}
