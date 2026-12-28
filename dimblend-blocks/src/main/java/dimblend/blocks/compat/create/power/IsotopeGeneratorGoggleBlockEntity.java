package dimblend.blocks.compat.create.power;

import java.util.List;

import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;

import dimblend.blocks.power.PowerGoggleLayout;
import dimblend.blocks.power.isotope.IsotopeGeneratorBlockEntity;
import dimblend.blocks.power.isotope.IsotopeGeneratorRules;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 同位素发电机核心的 Create 护目镜子类（Create 在场时由 {@code IsotopeGenerators.newIsotopeBlockEntity} 创建）。
 *
 * <p>客户端拼四行：标题 / 状态（运行中 / 休眠结冰）/ 输出 FE/s / 储能 stored / 100,000 FE。
 * 状态读客户端同步的 {@code ACTIVE} 方块属性，储能读每秒同步一次的显示字段。</p>
 */
public class IsotopeGeneratorGoggleBlockEntity extends IsotopeGeneratorBlockEntity implements IHaveGoggleInformation {
    public IsotopeGeneratorGoggleBlockEntity(BlockPos pos, BlockState state) {
        super(pos, state);
    }

    @Override
    public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
        Level level = getLevel();
        if (level == null || !level.isClientSide) {
            return false;
        }
        tooltip.add(PowerGoggleLayout.isotopeHeader());
        tooltip.add(PowerGoggleLayout.isotopeStatus(isActiveState()));
        tooltip.add(PowerGoggleLayout.isotopeOutput(currentOutputPerSecond()));
        tooltip.add(PowerGoggleLayout.isotopeStored(getDisplayEnergy(), IsotopeGeneratorRules.CAPACITY));
        return true;
    }
}