package dimblend.experience.exploration;

import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.AttachedStemBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.StemBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 干枯耕地保土判定（2026-11-30）。
 *
 * <p>MC 1.21.1 的 {@code FarmBlock#shouldMaintainFarmland} 只认 {@code #minecraft:maintains_farmland}。
 * 许多第三方作物（森罗物语厨房/国味/烧烤/次元酒窖/暮色/末地/下界/幽匿等）继承了原版
 * {@link CropBlock}（部分也进了 {@code #minecraft:crops}），却漏写 {@code #minecraft:maintains_farmland}。
 * 下界等缺水场景下耕地干到 {@code MOISTURE=0} 后，下一次 {@code randomTick} 会直接
 * {@code turnToDirt} 把耕地变回泥土，作物掉落并在 5 分钟后刷没，而原版胡萝卜/土豆安然无恙。</p>
 *
 * <p>修复口径：除原版标签外，凡是属于 {@code #minecraft:crops} 或继承
 * {@link CropBlock} / {@link StemBlock} / {@link AttachedStemBlock} 的方块，
 * 一律维持下方干枯耕地不变回泥土；空耕地、践踏与实心方块压顶行为不变。</p>
 */
public final class FarmlandMaintainRules {

    private FarmlandMaintainRules() {
    }

    /** 纯布尔判定，供无注册表单测钉死真值表。 */
    public static boolean shouldMaintain(boolean inMaintainsTag, boolean inCropsTag, boolean isCropOrStemBlock) {
        return inMaintainsTag || inCropsTag || isCropOrStemBlock;
    }

    /** 运行期判定耕地上方方块是否应当保住干枯耕地。 */
    public static boolean maintainsFarmland(BlockState above) {
        if (above == null || above.isAir()) {
            return false;
        }
        Block block = above.getBlock();
        boolean cropOrStem = block instanceof CropBlock
                || block instanceof StemBlock
                || block instanceof AttachedStemBlock;
        return shouldMaintain(
                above.is(BlockTags.MAINTAINS_FARMLAND),
                above.is(BlockTags.CROPS),
                cropOrStem);
    }
}
