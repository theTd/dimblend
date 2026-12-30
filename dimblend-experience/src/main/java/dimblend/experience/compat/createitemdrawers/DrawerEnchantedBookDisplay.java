package dimblend.experience.compat.createitemdrawers;

import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.ItemEnchantments;

/**
 * 抽屉 Jade 提示中单魔咒附魔书的名称增强（2026-12-30 追加需求）。
 *
 * <p>仅当抽屉槽位存的是 {@link Items#ENCHANTED_BOOK} 且 {@link DataComponents#STORED_ENCHANTMENTS}
 * 恰好只有 1 条魔咒时，在书名后附上该魔咒完整名称（含等级与原版颜色/诅咒样式）；
 * 含 0 条或 ≥ 2 条魔咒以及其他物品均原样返回 {@link ItemStack#getHoverName()}。</p>
 */
public final class DrawerEnchantedBookDisplay {

    private DrawerEnchantedBookDisplay() {
    }

    public static Component formatLabel(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return Component.empty();
        }
        Component base = stack.getHoverName();
        if (!stack.is(Items.ENCHANTED_BOOK)) {
            return base;
        }
        ItemEnchantments stored = stack.getOrDefault(DataComponents.STORED_ENCHANTMENTS, ItemEnchantments.EMPTY);
        if (stored.size() != 1) {
            return base;
        }
        Object2IntMap.Entry<Holder<Enchantment>> single = stored.entrySet().iterator().next();
        Component enchantmentName = Enchantment.getFullname(single.getKey(), single.getIntValue());
        return base.copy()
                .append(Component.literal(" (").withStyle(ChatFormatting.GRAY))
                .append(enchantmentName)
                .append(Component.literal(")").withStyle(ChatFormatting.GRAY));
    }
}
