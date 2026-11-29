package dimblend.blocks.compat.rail;

import java.util.List;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 列车加压管道的物品形态：放置同样受「仅能放在 Sable 子层级」约束（双端一致，零幽灵方块），
 * 悬浮提示五行灰字：前两行讲进液方式与跨车厢串联方式，后三行讲管路的三条硬机制
 * （别在加压时挪管道 / 先铺好再通液 / 两种流体会损坏管道并清空预存流体）。
 */
public class TrainPressuredTubeItem extends BlockItem {

    /** 悬浮提示的语言键顺序（常显、全灰字，与既有两行同一排布）。 */
    private static final String[] TOOLTIP_KEYS = {
            "block.dimblend_blocks.train_pressured_tube.tooltip.1",
            "block.dimblend_blocks.train_pressured_tube.tooltip.2",
            "block.dimblend_blocks.train_pressured_tube.tooltip.3",
            "block.dimblend_blocks.train_pressured_tube.tooltip.4",
            "block.dimblend_blocks.train_pressured_tube.tooltip.5",
    };

    public TrainPressuredTubeItem(Block block, Properties properties) {
        super(block, properties);
    }

    @Override
    public String getDescriptionId() {
        return "block.dimblend_blocks.train_pressured_tube";
    }

    @Override
    protected boolean canPlace(BlockPlaceContext context, BlockState state) {
        return TrainTubeSable.canPlace(context.getLevel(), context.getClickedPos(), context.getPlayer())
                && super.canPlace(context, state);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        for (String key : TOOLTIP_KEYS) {
            tooltip.add(Component.translatable(key).withStyle(ChatFormatting.GRAY));
        }
        super.appendHoverText(stack, context, tooltip, flag);
    }
}
