package dimblend.experience.mixin.compat.tavern;

import dimblend.experience.compat.tavern.WaterBottlePlacementRules;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 同步禁止森罗动态结构（{@code kaleidoscope_contraption}）将原版水瓶摆放到动态结构表面，药水瓶保持可摆放（Batch 1231）。
 */
@Pseudo
@Mixin(targets = "com.sshakusora.kaleidoscope_contraption.content.behaviour.placement.TavernSurfacePlacementRule",
        remap = false)
public abstract class TavernSurfacePlacementRuleMixin {

    @Inject(
            method = "getBottleBlockForPlacement(Lnet/minecraft/world/item/ItemStack;)"
                    + "Lnet/minecraft/world/level/block/Block;",
            at = @At("HEAD"),
            cancellable = true,
            require = 1,
            allow = 1
    )
    private void dimblend$blockWaterBottleContraptionPlacement(
            ItemStack stack, CallbackInfoReturnable<Block> cir) {
        if (WaterBottlePlacementRules.isBlockedWaterBottle(stack)) {
            cir.setReturnValue(null);
        }
    }
}
