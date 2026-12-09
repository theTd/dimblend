package dimblend.experience.mixin.compat.water;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dimblend.experience.compat.water.WaterItems;
import net.minecraft.recipebook.ServerPlaceRecipe;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ServerPlaceRecipe.class)
public abstract class RecipeBookWaterMixin {

    @WrapMethod(method = "recipeClicked", require = 1, allow = 1)
    private void dimblend$trackPlacement(ServerPlayer player, RecipeHolder<?> recipe, boolean all,
            Operation<Void> original) {
        WaterItems.interact(player, () -> original.call(player, recipe, all));
    }

    @WrapOperation(method = "moveItemToGrid", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/player/Inventory;findSlotMatchingUnusedItem(Lnet/minecraft/world/item/ItemStack;)I"),
            require = 1, allow = 1)
    private int dimblend$chooseAllowedIngredient(Inventory inventory, ItemStack wanted, Operation<Integer> original,
            Slot destination, ItemStack ingredient, int count) {
        int slot = original.call(inventory, wanted);
        return slot == -1 || WaterItems.allows(destination, inventory.getItem(slot)) ? slot : -1;
    }
}
