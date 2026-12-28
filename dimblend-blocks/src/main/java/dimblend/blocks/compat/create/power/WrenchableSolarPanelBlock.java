package dimblend.blocks.compat.create.power;

import com.simibubi.create.content.equipment.wrench.IWrenchable;

import dimblend.blocks.power.solar.SolarPanelBlock;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Create 在场时注册的光伏发电板子类：实现 {@code IWrenchable}，让 Create 扳手把它识别为
 * 可拆卸方块（{@code WrenchItem#useOn} 先判 {@code block instanceof IWrenchable}，潜行右键走
 * {@code onSneakWrenched}）；另由本模块 {@code data/create/tags/block/wrench_pickup.json}
 * （{@code replace:false}，只追加本模块方块）把它加入 {@code create:wrench_pickup}。
 *
 * <p>面板无朝向、无旋转状态，右键不旋转：{@link #onWrenched} 直接返回 {@code PASS}，
 * 不走 {@code IWrenchable} 默认的「切方块状态」逻辑。潜行扳手拆走沿用 {@code onSneakWrenched}
 * 默认实现（掉落本方块 + {@code destroyBlock}）。</p>
 */
public class WrenchableSolarPanelBlock extends SolarPanelBlock implements IWrenchable {
    public WrenchableSolarPanelBlock(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult onWrenched(BlockState state, UseOnContext context) {
        return InteractionResult.PASS;
    }
}