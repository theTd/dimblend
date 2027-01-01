package dimblend.experience.client;

import dimblend.experience.curse.CurseDescriptionRules;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

/**
 * 为带「绑定诅咒」或「消失诅咒」的附魔书与装备在 tooltip 中补显 DBL 改版说明（Batch 0101）。
 * 若安装了 Enchantment Descriptions（{@code enchdesc}），自动退让避免重复显示。
 */
public final class CurseDescriptionTooltips {

    private static final String BINDING_ENCHANT_KEY = "enchantment.minecraft.binding_curse";
    private static final String VANISHING_ENCHANT_KEY = "enchantment.minecraft.vanishing_curse";

    private CurseDescriptionTooltips() {
    }

    public static void onItemTooltip(ItemTooltipEvent event) {
        ItemStack stack = event.getItemStack();
        if (stack.isEmpty()) {
            return;
        }
        boolean hasStored = stack.has(DataComponents.STORED_ENCHANTMENTS) || stack.is(Items.ENCHANTED_BOOK);
        boolean enchDescLoaded = ModList.get() != null && ModList.get().isLoaded("enchdesc");
        if (!CurseDescriptionRules.shouldAppendTooltip(
                enchDescLoaded, hasStored, Screen.hasShiftDown(), CurseDescriptionRules.DISPLAY_MODE)) {
            return;
        }
        boolean hasBinding = hasCurse(stack, Enchantments.BINDING_CURSE);
        boolean hasVanishing = hasCurse(stack, Enchantments.VANISHING_CURSE);
        if (!hasBinding && !hasVanishing) {
            return;
        }
        List<Component> tooltip = event.getToolTip();
        if (hasBinding && !containsTranslationKey(tooltip, CurseDescriptionRules.BINDING_DESC_KEY)) {
            insertBelowEnchantLine(tooltip, BINDING_ENCHANT_KEY, CurseDescriptionRules.BINDING_DESC_KEY);
        }
        if (hasVanishing && !containsTranslationKey(tooltip, CurseDescriptionRules.VANISHING_DESC_KEY)) {
            insertBelowEnchantLine(tooltip, VANISHING_ENCHANT_KEY, CurseDescriptionRules.VANISHING_DESC_KEY);
        }
    }

    private static boolean hasCurse(ItemStack stack, ResourceKey<Enchantment> target) {
        return containsCurse(stack.get(DataComponents.ENCHANTMENTS), target)
                || containsCurse(stack.get(DataComponents.STORED_ENCHANTMENTS), target);
    }

    private static boolean containsCurse(ItemEnchantments enchantments, ResourceKey<Enchantment> target) {
        if (enchantments == null || enchantments.isEmpty()) {
            return false;
        }
        for (Holder<Enchantment> holder : enchantments.keySet()) {
            if (holder.is(target) && enchantments.getLevel(holder) > 0) {
                return true;
            }
        }
        return false;
    }

    private static void insertBelowEnchantLine(List<Component> tooltip, String enchantKey, String descKey) {
        Component descLine = Component.literal("  ")
                .append(Component.translatable(descKey))
                .withStyle(ChatFormatting.GRAY);
        for (int i = 0; i < tooltip.size(); i++) {
            if (componentHasKey(tooltip.get(i), enchantKey)) {
                tooltip.add(i + 1, descLine);
                return;
            }
        }
        tooltip.add(descLine);
    }

    private static boolean containsTranslationKey(List<Component> lines, String key) {
        for (Component line : lines) {
            if (componentHasKey(line, key)) {
                return true;
            }
        }
        return false;
    }

    private static boolean componentHasKey(Component component, String key) {
        if (component == null) {
            return false;
        }
        if (component.getContents() instanceof TranslatableContents tc) {
            if (key.equals(tc.getKey())) {
                return true;
            }
            for (Object arg : tc.getArgs()) {
                if (arg instanceof Component argComp && componentHasKey(argComp, key)) {
                    return true;
                }
            }
        }
        for (Component sibling : component.getSiblings()) {
            if (componentHasKey(sibling, key)) {
                return true;
            }
        }
        return false;
    }
}
