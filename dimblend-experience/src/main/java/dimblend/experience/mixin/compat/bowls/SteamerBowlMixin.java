package dimblend.experience.mixin.compat.bowls;


import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dimblend.experience.compat.bowls.CeramicBowls;
import net.minecraft.core.HolderLookup;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.SingleItemRecipe;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(SingleItemRecipe.class)
abstract class SteamerBowlMixin {
    @ModifyReturnValue(method = "assemble(Lnet/minecraft/world/item/crafting/SingleRecipeInput;"
            + "Lnet/minecraft/core/HolderLookup$Provider;)Lnet/minecraft/world/item/ItemStack;",
            at = @At("RETURN"), require = 1, allow = 1)
    private ItemStack dimblend$steamedBowl(ItemStack result, SingleRecipeInput input, HolderLookup.Provider registries) {
        if (!CeramicBowls.isMarked(input.item())) {
            return result;
        }
        ResourceLocation serializer = BuiltInRegistries.RECIPE_SERIALIZER.getKey(
                ((SingleItemRecipe) (Object) this).getSerializer());
        return ResourceLocation.parse("kaleidoscope_cookery:steamer").equals(serializer)
                ? CeramicBowls.mark(result) : result;
    }
}
