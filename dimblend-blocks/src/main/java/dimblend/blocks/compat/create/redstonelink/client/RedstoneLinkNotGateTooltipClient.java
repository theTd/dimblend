package dimblend.blocks.compat.create.redstonelink.client;

import dimblend.blocks.DimBlendBlocks;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

/**
 * Client-only tooltip for {@code create:redstone_link}: appends one gray always-visible line explaining how
 * to install the mini torch NOT-gate mode. The item id is compared through the registry key so this class
 * never references Create types and is safe when Create is absent.
 */
@EventBusSubscriber(modid = DimBlendBlocks.MODID, value = Dist.CLIENT)
public final class RedstoneLinkNotGateTooltipClient {

    public static final String TOOLTIP_KEY = "item.dimblend_blocks.tooltip.redstone_link_not_gate";
    private static final ResourceLocation REDSTONE_LINK_ID =
            ResourceLocation.fromNamespaceAndPath("create", "redstone_link");

    @SubscribeEvent
    public static void onItemTooltip(ItemTooltipEvent event) {
        ItemStack stack = event.getItemStack();
        if (stack.isEmpty() || !REDSTONE_LINK_ID.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()))) {
            return;
        }
        for (Component line : event.getToolTip()) {
            if (line.getContents() instanceof TranslatableContents contents
                    && TOOLTIP_KEY.equals(contents.getKey())) {
                return;
            }
        }
        event.getToolTip().add(Component.translatable(TOOLTIP_KEY).withStyle(ChatFormatting.GRAY));
    }

    private RedstoneLinkNotGateTooltipClient() {
    }
}
