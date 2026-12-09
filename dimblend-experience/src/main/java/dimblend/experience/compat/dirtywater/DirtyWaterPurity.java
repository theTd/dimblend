package dimblend.experience.compat.dirtywater;

import dev.minhnh.yetanotherthirst.compat.FluidPurityHelper;
import dev.minhnh.yetanotherthirst.core.purity.WaterPurity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.fluids.FluidStack;

/** YAT purity conversion at item, fluid and world boundaries. */
public final class DirtyWaterPurity {

    /** 物品是否为 YAT 识别的装水容器（水桶/水瓶/水碗）。 */
    public static boolean isWaterContainer(ItemStack stack) {
        return !stack.isEmpty() && WaterPurity.isWaterFilledContainer(stack);
    }

    /** 读取装水物品容器的纯度。 */
    public static int itemPurity(ItemStack stack) {
        return WaterPurity.getPurity(stack);
    }

    /** 把纯度写进水流体栈（原样返回该栈）。 */
    public static FluidStack stampFluidPurity(FluidStack stack, int purity) {
        if (!stack.isEmpty()) {
            FluidPurityHelper.addPurity(stack, purity);
        }
        return stack;
    }

    /** 方块位置的水纯度（世界水源/炼药锅；YAT 负责把 {@code BLOCK_PURITY = purity + 1} 解码）。 */
    public static int blockPurity(Level level, BlockPos pos) {
        return WaterPurity.getBlockPurity(level, pos);
    }

    private DirtyWaterPurity() {
    }
}
