package dimblend.experience.mixin.compat.tavern;

import dimblend.experience.compat.tavern.WaterBottlePlacementRules;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 禁止森罗酒馆将原版水瓶潜行右键摆放到地面，药水瓶与蜂蜜瓶等其余物品保持可摆放（Batch 1231）。
 */
@Pseudo
@Mixin(targets = "com.github.ysbbbbbb.kaleidoscopetavern.event.VanillaBottlePlaceEvent", remap = false)
public abstract class VanillaBottlePlaceEventMixin {

    @Inject(
            method = "getPlacement(Lnet/minecraft/world/item/ItemStack;)"
                    + "Lcom/github/ysbbbbbb/kaleidoscopetavern/event/VanillaBottlePlaceEvent$Placement;",
            at = @At("HEAD"),
            cancellable = true,
            require = 1,
            allow = 1
    )
    private static void dimblend$blockWaterBottleGroundPlacement(
            ItemStack stack, CallbackInfoReturnable<Object> cir) {
        if (WaterBottlePlacementRules.isBlockedWaterBottle(stack)) {
            cir.setReturnValue(null);
        }
    }
}
