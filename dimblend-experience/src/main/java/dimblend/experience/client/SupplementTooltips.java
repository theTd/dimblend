package dimblend.experience.client;

import dimblend.experience.compat.dolls.VanillaDollItems;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

public final class SupplementTooltips {
    public static void onItemTooltip(ItemTooltipEvent event) {
        var stack = event.getItemStack();
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        String suffix = null;
        if (stack.is(Items.TOTEM_OF_UNDYING)) suffix = "totem";
        else if (id.equals(ResourceLocation.fromNamespaceAndPath("aeronautics", "levitite_blend_bucket"))) suffix = "levitite_bucket";
        else if (VanillaDollItems.contains(stack)) suffix = "doll";
        else if (Screen.hasShiftDown() && id.equals(ResourceLocation.fromNamespaceAndPath("create", "wrench"))) suffix = "wrench";
        else if (id.equals(ResourceLocation.fromNamespaceAndPath("kaleidoscope_tavern", "tap"))) suffix = "tap_for_brew_barrel";
        else if (id.equals(ResourceLocation.fromNamespaceAndPath("create_connected", "empty_fan_catalyst"))) suffix = "fan_catalyst";
        else if (id.equals(ResourceLocation.fromNamespaceAndPath("yet_another_thirst", "filter_frame"))) suffix = "filter_frame";
        else if (id.equals(ResourceLocation.fromNamespaceAndPath("createpropulsion", "coral_generator"))) suffix = "fuel_cell";
        else if (id.equals(ResourceLocation.fromNamespaceAndPath("twilightforest", "charm_of_keeping_1"))) suffix = "charm_of_keeping_1";
        else if (id.equals(ResourceLocation.fromNamespaceAndPath("twilightforest", "charm_of_keeping_2"))) suffix = "charm_of_keeping_2";
        else if (id.equals(ResourceLocation.fromNamespaceAndPath("twilightforest", "charm_of_keeping_3"))) suffix = "charm_of_keeping_3";
        else if (id.equals(ResourceLocation.fromNamespaceAndPath("createdieselgenerators", "engine_piston"))) suffix = "engine_piston";
        if (suffix != null) {
            event.getToolTip().add(Component.translatable("item.dimblend_experience.supplement." + suffix)
                    .withStyle(ChatFormatting.GRAY));
        } else if (id.equals(ResourceLocation.fromNamespaceAndPath("yet_another_thirst", "fabric_filter_core"))
                || id.equals(ResourceLocation.fromNamespaceAndPath("yet_another_thirst", "sand_filter_core"))
                || id.equals(ResourceLocation.fromNamespaceAndPath("yet_another_thirst", "carbon_filter_core"))) {
            event.getToolTip().add(Component.translatable("item.dimblend_experience.supplement.filter_core_pocket")
                    .withStyle(ChatFormatting.GRAY));
            event.getToolTip().add(Component.translatable("item.dimblend_experience.supplement.filter_core_frame")
                    .withStyle(ChatFormatting.GRAY));
        } else if (id.equals(ResourceLocation.fromNamespaceAndPath("createaddition", "alternator"))) {
            // Item 8（2026-12-28）：交流发电机补充说明两行（GRAY）。
            event.getToolTip().add(Component.translatable("item.dimblend_experience.supplement.alternator_line1")
                    .withStyle(ChatFormatting.GRAY));
            event.getToolTip().add(Component.translatable("item.dimblend_experience.supplement.alternator_line2")
                    .withStyle(ChatFormatting.GRAY));
        }
    }

    private SupplementTooltips() {}
}
