package dimblend.experience.mixin.ignition;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dimblend.experience.compat.cdg.LighterParity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;

import static dimblend.experience.ignition.IgnitionTargets.BLOCK_USE;

@Mixin(targets = "zeh.createlowheated.content.processing.basicburner.BasicBurnerBlock", remap = false)
abstract class LowHeatedBurnerLighterMixin {
    @WrapOperation(method = BLOCK_USE, at = @At(value = "INVOKE",
            target = "Lzeh/createlowheated/AllTags$AllItemTags;matches(Lnet/minecraft/world/item/ItemStack;)Z"),
            require = 1, allow = 1)
    private boolean dimblend$acceptLitLighter(@Coerce Object tag, ItemStack held, Operation<Boolean> original,
                                             ItemStack stack, BlockState state, Level level) {
        return LighterParity.isLighter(held) ? LighterParity.isLitLighter(held, level) : original.call(tag, held);
    }
}
