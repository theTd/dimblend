package dimblend.blocks.power.solar;

import java.util.List;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.block.Block;

/** 光伏发电板物品：决策 Q6 指定的单行灰字说明（译名「有阳光就能发电」等三语见 lang）。 */
public class SolarPanelItem extends BlockItem {
    public static final String TOOLTIP_LINE_1 = "block.dimblend_blocks.solar_panel.tooltip.1";

    public SolarPanelItem(Block block, Properties properties) {
        super(block, properties);
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        super.appendHoverText(stack, context, tooltip, flag);
        tooltip.add(Component.translatable(TOOLTIP_LINE_1).withStyle(ChatFormatting.GRAY));
    }
}