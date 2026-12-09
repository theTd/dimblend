package dimblend.experience.mixin.ignition;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dimblend.experience.compat.cdg.LighterParity;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import static dimblend.experience.ignition.IgnitionTargets.BLOCK_USE;

@Mixin(targets = "com.github.ysbbbbbb.kaleidoscopecookery.block.kitchen.StoveBlock", remap = false)
abstract class CookeryStoveLighterMixin {
    @WrapOperation(method = BLOCK_USE, at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/world/item/ItemStack;is(Lnet/minecraft/tags/TagKey;)Z"), require = 1, allow = 1)
    private boolean dimblend$acceptLitLighter(ItemStack held, TagKey<Item> tag, Operation<Boolean> original,
                                             ItemStack stack, BlockState state, Level level) {
        return LighterParity.isLighter(held) ? LighterParity.isLitLighter(held, level) : original.call(held, tag);
    }
}
