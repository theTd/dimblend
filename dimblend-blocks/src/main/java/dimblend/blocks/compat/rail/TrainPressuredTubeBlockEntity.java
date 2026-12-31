package dimblend.blocks.compat.rail;

import java.util.List;

import org.jetbrains.annotations.Nullable;

import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import com.simibubi.create.content.decoration.bracket.BracketedBlockEntityBehaviour;
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;

/**
 * 列车加压管道的方块实体。
 *
 * <p>三件事：挂 Create 的支架行为；按面决定是否暴露流体接口；护目镜弹窗只报"管内是什么流体"。</p>
 *
 * <p>暴露规则是整套"只让高压水泵进出"设计的关键：只有当该面<b>连接位为真</b>且邻方块是
 * 朝同轴的高压水泵时才返回 {@link IFluidHandler}，其余情况一律 {@code null}。Create 的
 * {@code FluidPropagator} 因此把管道当成 closed end，普通机械泵既不会把它当管道，
 * 也不会往里面灌液或喷粒子。</p>
 *
 * <p><b>护目镜</b>（Create 6.0.10 {@code com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation}，
 * 实读 jar 与源码）：服务端一律 {@code false}（专用服/逻辑端不参与 overlay），客户端读
 * {@link TrainTubeClientBridge} 提供的快照。空管返回 {@code false}——连弹窗都不出现；
 * 非空则两行：灰字 {@code 加压管道流体：} + 灰字流体名。刻意不用
 * {@code containedFluidTooltip}：那套会补一行"量 / 容量"，与"管路只显示类型"的口径冲突。</p>
 */
public class TrainPressuredTubeBlockEntity extends SmartBlockEntity implements IHaveGoggleInformation {

    public TrainPressuredTubeBlockEntity(BlockPos pos, BlockState state) {
        super(TrainTubes.TUBE_BE.get(), pos, state);
    }

    @Override
    public void addBehaviours(List<BlockEntityBehaviour> behaviours) {
        behaviours.add(new BracketedBlockEntityBehaviour(this, state -> TrainTubeBracketRules.canHaveBracket(state)));
    }

    // ------------------------------------------------------------------ 护目镜

    /**
     * 戴工程师护目镜看管道：只显示管内流体的类型（两行，常显）。
     *
     * <p>护栏顺序都是刻意的：</p>
     * <ol>
     *   <li>非客户端（专用服 / 逻辑端）直接 {@code false}：overlay 是纯客户端渲染路径，
     *       服务端不该、也不能去读客户端缓存；</li>
     *   <li>空管 / 尚无快照 → {@code false}：Create 的 {@code GoggleOverlayRenderer} 在 tooltip
     *       为空时连弹窗都不画，这正是"空管完全隐藏"的口径；</li>
     *   <li>非空 → 两行灰字，且<b>不</b>带容量/量。</li>
     * </ol>
     */
    @Override
    public void onLoad() {
        super.onLoad();
        if (this.level instanceof ServerLevel serverLevel) {
            TrainTubeNetworkManager.registerTube(serverLevel, getBlockPos());
        }
    }

    @Override
    public void remove() {
        if (this.level instanceof ServerLevel serverLevel) {
            TrainTubeNetworkManager.unregisterTube(serverLevel, getBlockPos());
        }
        super.remove();
    }

    @Override
    public void onChunkUnloaded() {
        if (this.level instanceof ServerLevel serverLevel) {
            TrainTubeNetworkManager.unregisterTube(serverLevel, getBlockPos());
        }
        super.onChunkUnloaded();
    }

    @Override
    public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
        Level level = getLevel();
        if (level == null || !level.isClientSide) {
            return false;
        }
        TrainTubeClimateStatus climate = TrainTubeClientBridge.climateFor(level.dimension(), this);
        if (climate != null && climate.isActive()) {
            tooltip.add(TrainTubeGoggleLayout.climateModeLine(climate.mode()));
            if (climate.mode() != TrainTubeClimateMode.NEUTRALIZED) {
                tooltip.add(TrainTubeGoggleLayout.climateVentSupplyLine(
                        climate.activeVents(), climate.totalVents(), climate.totalCapacity()));
            }
            return true;
        }
        FluidStack fluid = TrainTubeClientBridge.fluidFor(level.dimension(), this);
        if (fluid == null || fluid.isEmpty()) {
            return false;
        }
        tooltip.add(TrainTubeGoggleLayout.headerLine());
        tooltip.add(TrainTubeGoggleLayout.fluidLine(fluid.getHoverName()));
        return true;
    }

    /** 供能力注册回调使用：{@code side == null} 永远不给接口（中心访问一律视为无能力）。 */
    @Nullable
    public IFluidHandler fluidHandlerFor(@Nullable Direction side) {
        if (side == null) {
            return null;
        }
        if (!(this.level instanceof ServerLevel serverLevel)) {
            return null;
        }
        BlockState state = getBlockState();
        if (!(state.getBlock() instanceof TrainPressuredTubeBlock)) {
            return null;
        }
        if (!TrainPressuredTubeBlock.isConnected(state, side)) {
            return null;
        }
        BlockState neighbor = TrainTubeNetworkManager.stateOrNull(level, getBlockPos().relative(side));
        if (!TrainTubes.isHighPressurePump(neighbor, side.getAxis())) {
            return null;
        }
        return new TrainTubeFluidHandler(serverLevel, getBlockPos());
    }
}
