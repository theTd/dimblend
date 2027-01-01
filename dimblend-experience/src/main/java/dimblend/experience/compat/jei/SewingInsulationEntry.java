package dimblend.experience.compat.jei;

import java.util.List;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/** 裁缝台 JEI 隔热材料列表的单张卡片条目。 */
record SewingInsulationEntry(
        ResourceLocation id,
        List<ItemStack> items,
        ColdSweatSewingJeiFormatting.GroupedMaterial spec) {
}
