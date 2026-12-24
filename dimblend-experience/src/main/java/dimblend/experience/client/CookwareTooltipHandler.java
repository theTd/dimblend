package dimblend.experience.client;

import dimblend.experience.DimBlend;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

/**
 * Client item tooltip additions for Kaleidoscope Cookery cookware.
 *
 * <p>Adds a grey description line to {@code kaleidoscope_cookery:steamer}:
 * "篝火+汤锅+水 点火加燃料开蒸" (with a translation fallback so the text is visible even before
 * lang entries are merged). Matched by item registry id, so no cookery class is referenced
 * and the listener is harmless when the mod is absent. The class carries a real
 * {@code @SubscribeEvent} handler, satisfying the zero-listener {@code @EventBusSubscriber}
 * crash guard (dimblend-dev §8.86).</p>
 */
@EventBusSubscriber(modid = DimBlend.MODID, value = Dist.CLIENT)
public final class CookwareTooltipHandler {

    public static final ResourceLocation STEAMER_ID =
            ResourceLocation.fromNamespaceAndPath("kaleidoscope_cookery", "steamer");
    public static final String STEAMER_DESCRIPTION_KEY =
            "tooltip.dimblend_experience.steamer.campfire_water";
    public static final String STEAMER_DESCRIPTION_FALLBACK = "篝火+汤锅+水 点火加燃料开蒸";

    private CookwareTooltipHandler() {
    }

    @SubscribeEvent
    public static void onItemTooltip(ItemTooltipEvent event) {
        ItemStack stack = event.getItemStack();
        if (stack.isEmpty()) {
            return;
        }
        if (STEAMER_ID.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()))) {
            event.getToolTip().add(Component.translatableWithFallback(
                            STEAMER_DESCRIPTION_KEY, STEAMER_DESCRIPTION_FALLBACK)
                    .withStyle(ChatFormatting.GRAY));
        }
    }
}