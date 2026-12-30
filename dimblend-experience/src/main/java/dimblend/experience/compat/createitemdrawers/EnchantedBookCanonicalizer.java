package dimblend.experience.compat.createitemdrawers;

import java.util.Objects;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.enchantment.ItemEnchantments;

/**
 * 附魔书抽屉合槽归一化规则（2026-12-30 追加需求）。
 *
 * <p>实证根因（原版 1.21.1 + {@code disenchanting_table-5.0.2} + {@code create_item_drawers-1.2.2}）：
 * {@code DrawerSlot#matches} 调用 {@link ItemStack#isSameItemSameComponents}，底层严格比较
 * {@code PatchedDataComponentMap.patch}：</p>
 * <ul>
 *   <li>原版战利品函数 {@code SetEnchantmentsFunction.java:62} 调 {@code stack.remove(ENCHANTMENTS)}，
 *       在 patch 中留下显式删除标记 {@code !minecraft:enchantments}；而附魔拆解台/附魔台新建的
 *       {@code Items.ENCHANTED_BOOK} 保留原型默认 {@code ENCHANTMENTS = EMPTY}（无 patch 条目）；</li>
 *   <li>铁砧合并过的附魔书带有肉眼不可见的 {@code REPAIR_COST > 0}，而拆解台按配置归零为 {@code 0}。</li>
 * </ul>
 *
 * <p>本类把附魔书上这些肉眼不可见的冗余/空差异折叠回原型默认值（从不修改可见的
 * {@code STORED_ENCHANTMENTS}、{@code CUSTOM_NAME}、非空 {@code LORE} 等组件）。</p>
 */
public final class EnchantedBookCanonicalizer {

    /**
     * 决策项 Q1 默认（已按默认推进，提交可扭转）：合并同魔咒附魔书时，是否同时归零隐藏铁砧惩罚值
     * ({@code REPAIR_COST})。改为 {@code false} 则仅清理隐形空组件补丁、仍按铁砧惩罚分格。
     */
    public static volatile boolean MERGE_DIFFERENT_REPAIR_COST = true;

    private EnchantedBookCanonicalizer() {
    }

    /** 仅对 {@link Items#ENCHANTED_BOOK} 做归一化，返回可直接比较或入槽的副本（非附魔书原样返回）。 */
    public static ItemStack canonicalize(ItemStack stack) {
        return canonicalize(stack, MERGE_DIFFERENT_REPAIR_COST);
    }

    public static ItemStack canonicalize(ItemStack stack, boolean normalizeRepairCost) {
        if (stack == null || stack.isEmpty() || !stack.is(Items.ENCHANTED_BOOK)) {
            return stack == null ? ItemStack.EMPTY : stack;
        }
        if (stack.getComponentsPatch().isEmpty()) {
            return stack;
        }
        ItemStack copy = stack.copy();
        // 清除 !minecraft:enchantments 显式删除补丁或冗余空 ENCHANTMENTS 补丁（回落原型默认值）
        ItemEnchantments directEnchants = copy.getOrDefault(DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY);
        if (directEnchants.isEmpty()) {
            copy.set(DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY);
        }
        // 清除冗余空 LORE / ATTRIBUTE_MODIFIERS 补丁
        ItemLore lore = copy.getOrDefault(DataComponents.LORE, ItemLore.EMPTY);
        if (lore.lines().isEmpty()) {
            copy.set(DataComponents.LORE, ItemLore.EMPTY);
        }
        ItemAttributeModifiers modifiers = copy.getOrDefault(
                DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY);
        if (modifiers.modifiers().isEmpty() && modifiers.showInTooltip()) {
            copy.set(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY);
        }
        // 清除与附魔书原型一致的显式 GLINT / RARITY 补丁
        if (Objects.equals(copy.get(DataComponents.ENCHANTMENT_GLINT_OVERRIDE), Boolean.TRUE)) {
            copy.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, Boolean.TRUE);
        }
        if (copy.get(DataComponents.RARITY) == Rarity.UNCOMMON) {
            copy.set(DataComponents.RARITY, Rarity.UNCOMMON);
        }
        if (normalizeRepairCost) {
            copy.set(DataComponents.REPAIR_COST, 0);
        } else if (Objects.equals(copy.get(DataComponents.REPAIR_COST), 0)) {
            copy.set(DataComponents.REPAIR_COST, 0);
        }
        return copy;
    }

    /** 抽屉槽位匹配：先走原版快速相等，双方均为附魔书时再按归一化口径复核。 */
    public static boolean matchesForDrawer(ItemStack stored, ItemStack incoming) {
        return matchesForDrawer(stored, incoming, MERGE_DIFFERENT_REPAIR_COST);
    }

    public static boolean matchesForDrawer(ItemStack stored, ItemStack incoming, boolean normalizeRepairCost) {
        if (stored == null || incoming == null || stored.isEmpty() || incoming.isEmpty()) {
            return false;
        }
        if (ItemStack.isSameItemSameComponents(stored, incoming)) {
            return true;
        }
        if (!stored.is(Items.ENCHANTED_BOOK) || !incoming.is(Items.ENCHANTED_BOOK)) {
            return false;
        }
        return ItemStack.isSameItemSameComponents(
                canonicalize(stored, normalizeRepairCost),
                canonicalize(incoming, normalizeRepairCost));
    }
}
