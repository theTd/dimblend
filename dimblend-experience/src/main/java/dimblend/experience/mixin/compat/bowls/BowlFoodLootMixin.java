package dimblend.experience.mixin.compat.bowls;


import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

@Mixin(targets = "com.github.ysbbbbbb.kaleidoscopecookery.item.BowlFoodBlockItem", remap = false)
abstract class BowlFoodLootMixin {
    @ModifyExpressionValue(method = "finishUsingItem", at = @At(value = "INVOKE",
            target = "Lcom/github/ysbbbbbb/kaleidoscopecookery/item/BowlFoodBlockItem;"
                    + "getDrops(Lnet/minecraft/world/level/block/state/BlockState;"
                    + "Lnet/minecraft/world/level/storage/loot/LootParams$Builder;)Ljava/util/List;"),
            require = 1, allow = 1)
    private List<ItemStack> dimblend$keepExtraLoot(List<ItemStack> drops) {
        return drops.stream().filter(stack -> !stack.is(Items.BOWL)).toList();
    }
}
