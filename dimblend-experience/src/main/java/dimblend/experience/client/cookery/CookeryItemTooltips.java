package dimblend.experience.client.cookery;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

/**
 * Kaleidoscope Cookery stove and teapot item description lines.
 *
 * <p>All five stoves get one grey line saying fuel must be supplied after lighting; the teapot
 * gets two grey lines (brew tea / purify drinking water). Matching is done by item registry name,
 * so no Kaleidoscope class is referenced and the listener is harmless when those mods are absent.
 * Registered in {@code DimBlendClient#onClientSetup} (intentionally no {@code @EventBusSubscriber}:
 * a zero-listener client event subscriber crashes during mod construction).</p>
 */
public final class CookeryItemTooltips {

    public static final String STOVE_FUEL_REQUIRED_KEY = "tooltip.dimblend_experience.stove.fuel_required";
    public static final String TEAPOT_LINE_1_KEY = "tooltip.dimblend_experience.teapot.line1";
    public static final String TEAPOT_LINE_2_KEY = "tooltip.dimblend_experience.teapot.line2";

    private static final Set<ResourceLocation> STOVE_IDS = Set.of(
            ResourceLocation.fromNamespaceAndPath("kaleidoscope_cookery", "stove"),
            ResourceLocation.fromNamespaceAndPath("kaleidoscope_nether", "nether_stove"),
            ResourceLocation.fromNamespaceAndPath("kaleidoscope_sculk", "deepslate_stove"),
            ResourceLocation.fromNamespaceAndPath("kaleidoscope_twilight", "twilight_stove"),
            ResourceLocation.fromNamespaceAndPath("kaleidoscope_end", "end_stove"));
    private static final ResourceLocation TEAPOT_ID =
            ResourceLocation.fromNamespaceAndPath("kaleidoscope_cookery", "teapot");
    private static final List<String> STOVE_KEYS = List.of(STOVE_FUEL_REQUIRED_KEY);
    private static final List<String> TEAPOT_KEYS = List.of(TEAPOT_LINE_1_KEY, TEAPOT_LINE_2_KEY);

    public static void onItemTooltip(ItemTooltipEvent event) {
        ItemStack stack = event.getItemStack();
        if (stack.isEmpty()) {
            return;
        }
        event.getToolTip().addAll(tooltipLines(BuiltInRegistries.ITEM.getKey(stack.getItem())));
    }

    /** Translation keys appended for the given item id, in display order; empty when not matched. */
    public static List<String> tooltipKeys(ResourceLocation itemId) {
        if (itemId == null) {
            return List.of();
        }
        if (STOVE_IDS.contains(itemId)) {
            return STOVE_KEYS;
        }
        if (TEAPOT_ID.equals(itemId)) {
            return TEAPOT_KEYS;
        }
        return List.of();
    }

    /** Grey translatable lines for the given item id, one {@code Component} per line. */
    public static List<Component> tooltipLines(ResourceLocation itemId) {
        List<Component> lines = new ArrayList<>();
        for (String key : tooltipKeys(itemId)) {
            lines.add(Component.translatable(key).withStyle(ChatFormatting.GRAY));
        }
        return List.copyOf(lines);
    }

    private CookeryItemTooltips() {
    }
}