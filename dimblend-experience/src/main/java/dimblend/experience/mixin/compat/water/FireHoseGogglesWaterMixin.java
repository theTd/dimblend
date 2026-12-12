package dimblend.experience.mixin.compat.water;

import com.mikoalopex.createfirefightingadd.content.blocks.fire_hose.FireHoseBlock;
import com.mikoalopex.createfirefightingadd.content.blocks.fire_hose.FireHoseBlockEntity;
import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import com.simibubi.create.content.fluids.FluidTransportBehaviour;
import dimblend.experience.compat.water.FireHoseWaterStatus;
import dimblend.experience.compat.water.PipeWaterStatus;
import java.util.List;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;

/**
 * 消防水带护目镜的脏水堵塞提示（Slice 1）。
 *
 * <p>{@code FireHosePushWaterMixin} 拒绝脏水直推时会在水带自身对应的面登记拒绝；水带的
 * {@code HoseFluidTransferBehaviour} 继承自 {@code FluidTransportBehaviour}，拒绝表由
 * {@code PipeBehaviourWaterMixin} 维护并随 {@code sendData()} 同步到客户端，因此这里只读已同步的
 * 面掩码，不再做任何世界查询（护目镜每帧都会调用）。</p>
 *
 * <p>面掩码由两部分合并，读的是已经同步到客户端的结果：管网内被泵压着拒绝的面（须
 * {@code connection.hasPressure()} 为真，即泵确实在往这一面推），以及水带直推相邻容器被拒绝的面
 * （{@code PipeWaterStatus#rejectDirect}，直推路径不依赖背压，{@code pumpSide == 1} 这种不驱动
 * back 压强的构型同样亮灯）。两部分都只有两 tick 记忆，拒绝停止后文案自行消失。</p>
 */
@Mixin(FireHoseBlockEntity.class)
public abstract class FireHoseGogglesWaterMixin implements IHaveGoggleInformation, FireHoseWaterStatus {

    @Override
    public boolean addToGoggleTooltip(List<Component> tooltip, boolean sneaking) {
        FireHoseBlockEntity hose = (FireHoseBlockEntity) (Object) this;
        Level level = hose.getLevel();
        if (level == null) {
            return false;
        }
        BlockState state = hose.getBlockState();
        if (!state.hasProperty(FireHoseBlock.FACING)) {
            return false;
        }
        if (!(hose.getBehaviour(FluidTransportBehaviour.TYPE) instanceof PipeWaterStatus status)) {
            return false;
        }
        Direction output = state.getValue(FireHoseBlock.FACING).getOpposite();
        if ((status.dimblend$blockedWaterFaces() & (1 << output.get3DDataValue())) == 0) {
            return false;
        }
        tooltip.add(Component.literal("    ")
                .append(Component.translatable("tooltip.dimblend_experience.dirty_water_clogged")));
        return true;
    }
}
