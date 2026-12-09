package dimblend.experience.mixin.ignition;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dimblend.experience.compat.cdg.LighterParity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import static dimblend.experience.ignition.IgnitionTargets.BLOCK_USE;

@Mixin(targets = "com.bmt.kaleidoscope_chinesefood.block.KongmingLanternBlock", remap = false)
abstract class KongmingLanternLighterMixin {
    @ModifyExpressionValue(method = BLOCK_USE, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemStack;getItem()Lnet/minecraft/world/item/Item;"), require = 1, allow = 1)
    private Item dimblend$acceptLitLighter(Item item, ItemStack stack, BlockState state, Level level) {
        return LighterParity.isLitLighter(stack, level) ? Items.FLINT_AND_STEEL : item;
    }
}
