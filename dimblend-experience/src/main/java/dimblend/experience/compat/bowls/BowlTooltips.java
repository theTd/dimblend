package dimblend.experience.compat.bowls;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

public final class BowlTooltips {
    private BowlTooltips() {}

    public static void onItemTooltip(ItemTooltipEvent event) {
        ItemStack stack = event.getItemStack();
        if (CeramicBowls.isMarked(stack)) {
            add(event, "ceramic_food");
        } else if (CeramicBowls.isEmptyCeramic(stack)) {
            add(event, "durable");
        } else if (stack.is(Items.BOWL)) {
            add(event, "disposable");
        }
    }

    private static void add(ItemTooltipEvent event, String key) {
        event.getToolTip().add(Component.translatable("tooltip.dimblend_experience.bowls." + key)
                .withStyle(ChatFormatting.GRAY));
    }
}
