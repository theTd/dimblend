package dimblend.experience.mixin.compat.bowls;


import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dimblend.experience.compat.bowls.CeramicBowls;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(targets = "com.bmt.kaleidoscope_world_liquor.block.entity.FreezerBlockEntity", remap = false)
abstract class FreezerBowlMixin {
    @ModifyExpressionValue(method = "extractOutput", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemStack;copy()Lnet/minecraft/world/item/ItemStack;"),
            require = 1, allow = 1)
    private ItemStack dimblend$servePudding(ItemStack result, Player player, InteractionHand hand) {
        return ResourceLocation.parse("kaleidoscope_twilight:pochi_pudding")
                .equals(BuiltInRegistries.ITEM.getKey(result.getItem()))
                ? CeramicBowls.serve(result, player.getItemInHand(hand)) : result;
    }
}
