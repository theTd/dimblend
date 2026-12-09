package dimblend.experience.mixin.compat.bowls;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dimblend.experience.compat.bowls.CeramicBowls;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Item.class)
abstract class NonPlayerBowlReturnMixin {
    @WrapOperation(method = "finishUsingItem", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/LivingEntity;eat(Lnet/minecraft/world/level/Level;"
                    + "Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/food/FoodProperties;)"
                    + "Lnet/minecraft/world/item/ItemStack;"), require = 1, allow = 1)
    private ItemStack dimblend$returnBowl(LivingEntity eater, Level level, ItemStack food, FoodProperties properties,
                                          Operation<ItemStack> original) {
        boolean ceramic = !(eater instanceof Player) && CeramicBowls.isMarked(food);
        ItemStack remainder = original.call(eater, level, food, properties);
        return CeramicBowls.returnBowl(remainder, eater, ceramic);
    }
}
