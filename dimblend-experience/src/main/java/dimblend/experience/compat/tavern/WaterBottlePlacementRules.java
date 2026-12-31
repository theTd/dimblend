package dimblend.experience.compat.tavern;

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import org.jetbrains.annotations.Nullable;

/**
 * 禁止原版水瓶摆放到地面与动态结构表面，但完整保留所有其他药水瓶、蜂蜜瓶、龙息与附魔之瓶的摆放（Batch 1231）。
 */
public final class WaterBottlePlacementRules {

    private WaterBottlePlacementRules() {
    }

    /**
     * 判断该物品栈是否为「原版水瓶」（{@code minecraft:potion} 且缺失药水内容或内容为 {@code minecraft:water}）。
     * 粗制/平凡/浓稠药水与所有效果药水均返回 {@code false}，保留摆放。
     */
    public static boolean isBlockedWaterBottle(@Nullable ItemStack stack) {
        if (stack == null || stack.isEmpty() || !stack.is(Items.POTION)) {
            return false;
        }
        PotionContents contents = stack.get(DataComponents.POTION_CONTENTS);
        if (contents == null || contents.is(Potions.WATER)) {
            return true;
        }
        return contents.potion().isEmpty() && contents.customEffects().isEmpty();
    }
}
