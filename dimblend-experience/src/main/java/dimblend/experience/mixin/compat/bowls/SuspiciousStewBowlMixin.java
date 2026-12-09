package dimblend.experience.mixin.compat.bowls;


import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dimblend.experience.compat.bowls.CeramicBowls;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.SuspiciousStewRecipe;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(SuspiciousStewRecipe.class)
abstract class SuspiciousStewBowlMixin {
    @WrapOperation(method = "matches(Lnet/minecraft/world/item/crafting/CraftingInput;"
            + "Lnet/minecraft/world/level/Level;)Z", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemStack;is(Lnet/minecraft/world/item/Item;)Z"),
            require = 3, allow = 3)
    private boolean dimblend$acceptBowls(ItemStack stack, Item item, Operation<Boolean> original) {
        return item == Items.BOWL ? CeramicBowls.isBowl(stack) : original.call(stack, item);
    }
}
