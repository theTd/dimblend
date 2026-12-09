package dimblend.experience.mixin.compat.bowls;


import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dimblend.experience.compat.bowls.CeramicBowls;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(Player.class)
abstract class PlayerBowlReturnMixin {
    @WrapMethod(method = "eat", require = 1, allow = 1)
    private ItemStack dimblend$returnBowl(Level level, ItemStack food, FoodProperties properties,
                                           Operation<ItemStack> original) {
        boolean ceramic = CeramicBowls.isMarked(food);
        ItemStack result = original.call(level, food, CeramicBowls.withoutWoodReturn(properties));
        return CeramicBowls.returnBowl(result, (Player) (Object) this, ceramic);
    }
}
