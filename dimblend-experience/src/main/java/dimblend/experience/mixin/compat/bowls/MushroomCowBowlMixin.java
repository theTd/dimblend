package dimblend.experience.mixin.compat.bowls;


import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dimblend.experience.compat.bowls.CeramicBowls;
import net.minecraft.world.entity.animal.MushroomCow;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(MushroomCow.class)
abstract class MushroomCowBowlMixin {
    @WrapOperation(method = "mobInteract", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemStack;is(Lnet/minecraft/world/item/Item;)Z"),
            require = 1, allow = 1)
    private boolean dimblend$acceptBowls(ItemStack stack, Item item, Operation<Boolean> original) {
        return item == Items.BOWL ? CeramicBowls.isBowl(stack) : original.call(stack, item);
    }

    @WrapOperation(method = "mobInteract", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemUtils;createFilledResult(Lnet/minecraft/world/item/ItemStack;"
                    + "Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/item/ItemStack;Z)"
                    + "Lnet/minecraft/world/item/ItemStack;"), require = 1, allow = 1)
    private ItemStack dimblend$serveStew(ItemStack bowl, Player player, ItemStack stew, boolean preventDuplicates,
                                          Operation<ItemStack> original) {
        return original.call(bowl, player, CeramicBowls.serve(stew, bowl), preventDuplicates);
    }
}
