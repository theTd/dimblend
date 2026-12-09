package dimblend.experience.mixin.compat.creatorsword;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dimblend.experience.compat.creatorsword.SturdyEnchantmentClamp;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(targets = "neoforge.com.cursee.disenchanting_table.core.world.block.entity.DisenchantingTableBlockEntity",
        remap = false)
public abstract class SturdyDisenchantingMixin {
    @ModifyExpressionValue(method = "disenchant", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/enchantment/EnchantmentHelper;"
                    + "getEnchantmentsForCrafting(Lnet/minecraft/world/item/ItemStack;)"
                    + "Lnet/minecraft/world/item/enchantment/ItemEnchantments;"), require = 3, allow = 3)
    private ItemEnchantments dimblend$clampStolenEnchantments(ItemEnchantments enchantments, Level level) {
        return SturdyEnchantmentClamp.clampCache(enchantments, level.registryAccess());
    }
}
