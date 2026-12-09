package dimblend.experience.mixin.ignition;

import dimblend.experience.ignition.FlintAndSteelRules;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.FlintAndSteelItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(FlintAndSteelItem.class)
abstract class FlintAndSteelEnchantmentsMixin extends Item {
    private FlintAndSteelEnchantmentsMixin(Properties properties) {
        super(properties);
    }

    @Override
    public boolean isBookEnchantable(ItemStack stack, ItemStack book) {
        return !FlintAndSteelRules.blocksEnchantments(stack) && super.isBookEnchantable(stack, book);
    }

    @Override
    public void verifyComponentsAfterLoad(ItemStack stack) {
        super.verifyComponentsAfterLoad(stack);
        if (FlintAndSteelRules.blocksEnchantments(stack)) {
            stack.remove(DataComponents.MAX_DAMAGE);
            stack.remove(DataComponents.DAMAGE);
            stack.remove(DataComponents.ENCHANTMENTS);
            stack.set(DataComponents.MAX_STACK_SIZE, 16);
        }
    }
}
