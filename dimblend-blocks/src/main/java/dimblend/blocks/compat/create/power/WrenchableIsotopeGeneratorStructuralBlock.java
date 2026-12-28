package dimblend.blocks.compat.create.power;

import com.simibubi.create.content.equipment.wrench.IWrenchable;

import dimblend.blocks.power.isotope.IsotopeGeneratorLayout;
import dimblend.blocks.power.isotope.IsotopeGeneratorStructuralBlock;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Create 在场时注册的同位素发电机结构块子类：实现 {@code IWrenchable}，潜行扳手右键任意
 * 结构块（含 4 个端口）与拆核心等价——整台 3×3×3 原子坍缩并只掉 1 个 {@code isotope_generator}。
 */
public class WrenchableIsotopeGeneratorStructuralBlock extends IsotopeGeneratorStructuralBlock implements IWrenchable {
    public WrenchableIsotopeGeneratorStructuralBlock(Properties properties) {
        super(properties);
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