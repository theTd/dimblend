package dimblend.experience.mixin.compat.bowls;


import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dimblend.experience.compat.bowls.CeramicBowls;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(targets = "com.bmt.kaleidoscope_world_liquor.event.DollInteractionEvents", remap = false)
abstract class DollBowlReturnMixin {
    @WrapOperation(method = "onRightClickDoll4", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemStack;shrink(I)V"), require = 1, allow = 1)
    private static void dimblend$feedPudding(ItemStack held, int count, Operation<Void> original,
                                            PlayerInteractEvent.RightClickBlock event) {
        boolean ceramic = CeramicBowls.isMarked(held);
        original.call(held, count);
        event.getEntity().setItemInHand(event.getHand(), CeramicBowls.returnBowl(held, event.getEntity(), ceramic));
    }

    @WrapOperation(method = "onRightClickDoll4", at = @At(value = "NEW",
            target = "(Lnet/minecraft/world/level/ItemLike;)Lnet/minecraft/world/item/ItemStack;"), require = 1, allow = 1)
    private static ItemStack dimblend$skipLegacyBowl(net.minecraft.world.level.ItemLike item, Operation<ItemStack> original) {
        return ItemStack.EMPTY;
    }
}
