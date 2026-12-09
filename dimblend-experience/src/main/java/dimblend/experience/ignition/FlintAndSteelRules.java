package dimblend.experience.ignition;

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.event.ModifyDefaultComponentsEvent;

import javax.annotation.Nullable;

public final class FlintAndSteelRules {
    private FlintAndSteelRules() {}

    public static void modifyDefaults(ModifyDefaultComponentsEvent event) {
        event.modify(Items.FLINT_AND_STEEL, patch -> patch
                .set(DataComponents.MAX_STACK_SIZE, 16)
                .remove(DataComponents.MAX_DAMAGE)
                .remove(DataComponents.DAMAGE)
                .remove(DataComponents.ENCHANTMENTS));
    }

    public static boolean blocksEnchantments(ItemStack stack) {
        return stack.is(Items.FLINT_AND_STEEL);
    }

    public static boolean hasInfiniteMaterials(@Nullable LivingEntity actor) {
        return actor instanceof Player player && player.hasInfiniteMaterials();
    }
}
