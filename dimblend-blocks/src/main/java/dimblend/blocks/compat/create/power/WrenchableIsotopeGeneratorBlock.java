package dimblend.blocks.compat.create.power;

import com.simibubi.create.content.equipment.wrench.IWrenchable;

import dimblend.blocks.power.isotope.IsotopeGeneratorBlock;
import dimblend.blocks.power.isotope.IsotopeGeneratorLayout;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Create 在场时注册的同位素发电机核心子类：实现 {@code IWrenchable}，让 Create 扳手潜行右键
 * 按多方块原子拆除语义拆走整台机器（见 {@link IsotopeWrenchDismantle}）。
 *
 * <p>{@code WrenchItem#useOn} 先判 {@code block instanceof IWrenchable} 并走
 * {@code onSneakWrenched}；本模块同时以 {@code data/create/tags/block/wrench_pickup.json}
 * （{@code replace:false}，只追加本模块 3 个方块）把核心与结构块加入 {@code create:wrench_pickup}，
 * 不覆盖 Create 自带条目，也不包含 {@code oil_pipe}。</p>
 *
 * <p>核心无朝向、不可旋转：非潜行右键 {@link #onWrenched} 返回 {@code PASS}。</p>
 */
public class WrenchableIsotopeGeneratorBlock extends IsotopeGeneratorBlock implements IWrenchable {
    public WrenchableIsotopeGeneratorBlock(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult onWrenched(BlockState state, UseOnContext context) {
        return InteractionResult.PASS;
    }

    @Override
    public InteractionResult onSneakWrenched(BlockState state, UseOnContext context) {
        return IsotopeWrenchDismantle.dismantle(state, context, IsotopeGeneratorLayout.CENTER_PART);
    }
}