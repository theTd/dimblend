package dimblend.experience.client.cdg;

import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

public final class CdgPumpjackTooltips {
    private static final ResourceLocation PUMPJACK_HOLE =
            ResourceLocation.fromNamespaceAndPath("createdieselgenerators", "pumpjack_hole");

    public static void onItemTooltip(ItemTooltipEvent event) {
        if (PUMPJACK_HOLE.equals(BuiltInRegistries.ITEM.getKey(event.getItemStack().getItem()))) {
            event.getToolTip().add(Component.translatable("tooltip.dimblend_experience.pumpjack_hole.fracturing_water")
                    .withStyle(ChatFormatting.GRAY));
            event.getToolTip().add(Component.translatable("tooltip.dimblend_experience.pumpjack_hole.oil_source")
                    .withStyle(ChatFormatting.GRAY));
        }
    }

    private CdgPumpjackTooltips() {
    }
}
