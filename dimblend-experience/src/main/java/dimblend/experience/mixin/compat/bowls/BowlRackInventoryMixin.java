package dimblend.experience.mixin.compat.bowls;


import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dimblend.experience.compat.bowls.CeramicBowls;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(targets = "com.bmt.kaleidoscope_chinesefood.block.entity.BowlStackBlockEntity$1", remap = false)
abstract class BowlRackInventoryMixin {
    @WrapOperation(method = "isItemValid", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemStack;is(Lnet/minecraft/world/item/Item;)Z"),
            require = 1, allow = 1)
    private boolean dimblend$onlyCeramic(ItemStack stack, Item required, Operation<Boolean> original) {
        return CeramicBowls.isEmptyCeramic(stack);
    }
}
