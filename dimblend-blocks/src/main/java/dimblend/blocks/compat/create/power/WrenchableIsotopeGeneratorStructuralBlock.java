package dimblend.blocks.compat.create.power;

import com.simibubi.create.api.equipment.goggles.IProxyHoveringInformation;
import com.simibubi.create.content.equipment.wrench.IWrenchable;

import dimblend.blocks.power.isotope.IsotopeGeneratorBlock;
import dimblend.blocks.power.isotope.IsotopeGeneratorLayout;
import dimblend.blocks.power.isotope.IsotopeGeneratorStructuralBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Create 在场时注册的同位素发电机结构块子类：
 * <ul>
 *   <li>实现 {@code IWrenchable}：潜行扳手右键任意结构块（含 4 个端口）与拆核心等价——整台 3×3×3 原子坍缩并只掉 1 个 {@code isotope_generator}；</li>
 *   <li>实现 {@code IProxyHoveringInformation}：佩戴工程师护目镜看向外侧任意结构块时，把信息源代理到内核 {@code IsotopeGeneratorGoggleBlockEntity}。</li>
 * </ul>
 */
public class WrenchableIsotopeGeneratorStructuralBlock extends IsotopeGeneratorStructuralBlock
        implements IWrenchable, IProxyHoveringInformation {
    public WrenchableIsotopeGeneratorStructuralBlock(Properties properties) {
        super(properties);
    }

    @Override
    public BlockPos getInformationSource(Level level, BlockPos pos, BlockState state) {
        if (state.hasProperty(PART)) {
            int part = state.getValue(PART);
            if (part != IsotopeGeneratorLayout.CENTER_PART) {
                BlockPos corePos = IsotopeGeneratorLayout.corePosOf(pos, part);
                if (level.getBlockState(corePos).getBlock() instanceof IsotopeGeneratorBlock) {
                    return corePos;
                }
            }
        }
        return pos;
    }

    @Override
    public InteractionResult onWrenched(BlockState state, UseOnContext context) {
        return InteractionResult.PASS;
    }

    @Override
    public InteractionResult onSneakWrenched(BlockState state, UseOnContext context) {
        return IsotopeWrenchDismantle.dismantle(state, context,
                state.getValue(IsotopeGeneratorStructuralBlock.PART));
    }
}