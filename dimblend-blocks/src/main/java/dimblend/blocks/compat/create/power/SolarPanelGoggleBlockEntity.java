package dimblend.blocks.compat.create.power;

import java.util.List;

import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;

import dimblend.blocks.power.PowerGoggleLayout;
import dimblend.blocks.power.solar.SolarPanelBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 光伏发电板的 Create 护目镜子类（Create 在场时由 {@code SolarPanels.newSolarPanelBlockEntity} 创建）。
 *
 * <p>只在客户端返回 true 并拼装四行（标题 / 本块发电 / 联排总发电 / 储能），数值全部来自
 * BE 上每秒同步一次的显示快照字段（{@code displaySelfRate} 等），不额外发网络包。</p>
 */
public class SolarPanelGoggleBlockEntity extends SolarPanelBlockEntity implements IHaveGoggleInformation {
    public SolarPanelGoggleBlockEntity(BlockPos pos, BlockState state) {
        super(pos, state);
    }

    @Override
    public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
        Level level = getLevel();
        if (level == null || !level.isClientSide) {
            return false;
        }
        tooltip.add(PowerGoggleLayout.solarHeader());
        tooltip.add(PowerGoggleLayout.solarSelfRate(getDisplaySelfRate()));
        tooltip.add(PowerGoggleLayout.solarGroupRate(getDisplayGroupCount(), getDisplayGroupRate()));
        tooltip.add(PowerGoggleLayout.solarStored(getDisplayGroupStored(), getDisplayGroupMax()));
        return true;
    }
}