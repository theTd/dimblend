package dimblend.experience.mixin.compat.bowls;


import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dimblend.experience.compat.bowls.CeramicBowls;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(targets = "mezz.jei.library.plugins.vanilla.crafting.replacers.SuspiciousStewRecipeMaker", remap = false)
abstract class JeiStewBowlMixin {
    @ModifyExpressionValue(method = "createRecipes", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/crafting/Ingredient;of([Lnet/minecraft/world/level/ItemLike;)"
                    + "Lnet/minecraft/world/item/crafting/Ingredient;"), require = 3, allow = 3)
    private static Ingredient dimblend$displayBowls(Ingredient ingredient) {
        return ingredient.test(Items.BOWL.getDefaultInstance()) ? CeramicBowls.ingredient() : ingredient;
    }
}
