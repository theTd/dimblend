package dimblend.experience.client.cdg;

import dimblend.experience.DimBlend;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

@EventBusSubscriber(modid = DimBlend.MODID, value = Dist.CLIENT)
public final class CanisterTooltips {
    private static final ResourceKey<Item> CANISTER = ResourceKey.create(
            Registries.ITEM, ResourceLocation.fromNamespaceAndPath("createdieselgenerators", "canister"));

    private CanisterTooltips() {}

    @SubscribeEvent
    public static void addTooltip(ItemTooltipEvent event) {
        if (event.getItemStack().getItemHolder().is(CANISTER)) {
            event.getToolTip().add(Component.translatable("tooltip.dimblend_experience.canister_ignition")
                    .withStyle(ChatFormatting.GRAY));
            event.getToolTip().add(Component.translatable("tooltip.dimblend_experience.canister_mining")
                    .withStyle(ChatFormatting.GRAY));
        }
    }
}
