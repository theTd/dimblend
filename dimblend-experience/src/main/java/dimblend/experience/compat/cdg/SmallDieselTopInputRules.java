package dimblend.experience.compat.cdg;

import com.jesz.createdieselgenerators.CDGBlockEntityTypes;
import com.jesz.createdieselgenerators.content.diesel_engine.normal.DieselEngineBlock;
import com.jesz.createdieselgenerators.content.diesel_engine.normal.DieselEngineBlockEntity;
import com.simibubi.create.content.fluids.FluidTransportBehaviour;
import com.simibubi.create.content.fluids.pipes.FluidPipeBlock;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import com.simibubi.create.foundation.blockEntity.behaviour.fluid.SmartFluidTankBehaviour;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;

/**
 * 批次 1229 N2：小型柴油引擎允许从顶部输入液体；顶部存在流体输入源时：
 * <ol>
 *   <li>暴露 {@link Direction#UP} 侧流体接口（仅水平放置时生效，竖直放置维持原侧面端口）；</li>
 *   <li>顶部补齐一段 Create 原生管道接口与碰撞/轮廓盒，无缝贴合上方方块；</li>
 *   <li>隐藏并禁用顶部的旋转方向设置框（移除上方输入源后恢复）。</li>
 * </ol>
 */
public final class SmallDieselTopInputRules {

    /** 水平小型柴油机顶面高度为 13px，顶部连接管段补齐 13..16px 缝隙。 */
    public static final VoxelShape TOP_PIPE_SHAPE = Block.box(4.0D, 13.0D, 4.0D, 12.0D, 16.0D, 12.0D);

    /** Create: Fluid 流体连通器（无 FluidTransportBehaviour 且自身不注册 FluidHandler 能力，直接桥接两端）。 */
    public static final ResourceLocation COMMUNICATING_VESSEL_ID =
            ResourceLocation.fromNamespaceAndPath("fluid", "communicating_vessel");

    private SmallDieselTopInputRules() {
    }

    /** 仅竖直放置（AXIS == Y）的流体连通器会从上下两端接入下方柴油机顶部端口。 */
    public static boolean isVerticalCommunicatingVessel(
            @Nullable ResourceLocation blockId, @Nullable Direction.Axis axis) {
        return COMMUNICATING_VESSEL_ID.equals(blockId) && axis == Direction.Axis.Y;
    }

    /** 判定方块状态是否为竖直放置的 {@code fluid:communicating_vessel}（纯注册名+属性判定，无硬依赖）。 */
    public static boolean isVerticalCommunicatingVessel(@Nullable BlockState state) {
        if (state == null || state.isAir()) {
            return false;
        }
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        Direction.Axis axis = state.hasProperty(BlockStateProperties.AXIS)
                ? state.getValue(BlockStateProperties.AXIS)
                : null;
        return isVerticalCommunicatingVessel(id, axis);
    }

    /** 仅水平朝向的小型柴油机支持顶部液体输入。 */
    public static boolean allowsTopFluidInput(@Nullable Direction facing) {
        return facing != null && facing.getAxis().isHorizontal();
    }

    /** 顶部流体输入生效且存在上方流体源时，隐藏顶部旋转方向设置框。 */
    public static boolean hidesRotationBox(@Nullable Direction facing, boolean topFluidSourcePresent) {
        return allowsTopFluidInput(facing) && topFluidSourcePresent;
    }

    /** 追加注册小型柴油机水平朝向下的 UP 面流体能力（其他面返回 null 落穿 CDG 原注册）。 */
    public static void registerCapabilities(RegisterCapabilitiesEvent event) {
        event.registerBlockEntity(
                Capabilities.FluidHandler.BLOCK,
                CDGBlockEntityTypes.DIESEL_ENGINE.get(),
                (DieselEngineBlockEntity be, Direction side) -> {
                    if (side != Direction.UP) {
                        return null;
                    }
                    Direction facing = be.getBlockState().getValue(DieselEngineBlock.FACING);
                    if (!allowsTopFluidInput(facing)) {
                        return null;
                    }
                    SmartFluidTankBehaviour tank = be.getBehaviour(SmartFluidTankBehaviour.TYPE);
                    return tank == null ? null : tank.getCapability();
                });
    }

    /**
     * 检测小型柴油机正上方是否存在液体输入源（Create 管道/泵/阀门，或任何向下方提供
     * {@link Capabilities.FluidHandler#BLOCK} 能力的方块）。服务端严禁触发区块同步加载。
     */
    public static boolean hasTopFluidSource(@Nullable BlockGetter level, @Nullable BlockPos enginePos,
            @Nullable BlockState engineState) {
        if (level == null || enginePos == null || engineState == null
                || !engineState.hasProperty(DieselEngineBlock.FACING)) {
            return false;
        }
        Direction facing = engineState.getValue(DieselEngineBlock.FACING);
        if (!allowsTopFluidInput(facing)) {
            return false;
        }
        BlockPos above = enginePos.above();
        if (level instanceof ServerLevel serverLevel
                && serverLevel.getChunkSource().getChunkNow(above.getX() >> 4, above.getZ() >> 4) == null) {
            return false;
        }
        BlockState aboveState = level.getBlockState(above);
        if (aboveState.isAir()) {
            return false;
        }
        if (isVerticalCommunicatingVessel(aboveState)) {
            return true;
        }
        FluidTransportBehaviour transport = BlockEntityBehaviour.get(level, above, FluidTransportBehaviour.TYPE);
        if (transport != null) {
            return transport.canHaveFlowToward(aboveState, Direction.DOWN);
        }
        if (aboveState.getBlock() instanceof FluidPipeBlock) {
            return FluidPipeBlock.isOpenAt(aboveState, Direction.DOWN);
        }
        if (level instanceof Level realLevel) {
            return realLevel.getCapability(Capabilities.FluidHandler.BLOCK, above, Direction.DOWN) != null;
        }
        return false;
    }
}
