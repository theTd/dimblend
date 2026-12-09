package dimblend.experience.mixin.ignition;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dimblend.experience.compat.cdg.LighterParity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import static dimblend.experience.ignition.IgnitionTargets.FLINT_AND_STEEL;

@Mixin(targets = "cn.breezeth.kaleidoscope_grilling.compat.touhoulittlemaid.MaidGrillingBehavior", remap = false)
abstract class MaidGrillLighterMixin {
    @ModifyExpressionValue(method = {"lambda$gatherTools$0(Lnet/minecraft/world/item/ItemStack;)Z",
            "lambda$toolPredicate$14(Lnet/minecraft/world/item/ItemStack;)Z"},
            at = @At(value = "FIELD", target = FLINT_AND_STEEL), require = 2, allow = 2)
    private static Item dimblend$chooseLitLighter(Item flintAndSteel, ItemStack stack) {
        return LighterParity.isLitLighter(stack) ? stack.getItem() : flintAndSteel;
    }
}
