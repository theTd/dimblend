package dimblend.experience.compat.firefighting;

import com.simibubi.create.content.equipment.wrench.IWrenchable;
import com.simibubi.create.content.fluids.FluidPropagator;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/**
 * 消防附属（{@code createfirefightingadd}）高压水泵与流量计扳手旋转修复（2026-12-30 追加需求）。
 *
 * <p>根因（{@code createfirefightingadd-0.2.1-beta.jar} 字节码核实）：
 * {@code FireFightingWrenchableBlock#onWrenched} 直接返回 {@code InteractionResult.PASS}，
 * 屏蔽了 {@code HighPressurePumpBlock}（继承 {@code PumpBlock}）与 {@code FlowMeterBlock}
 * 的扳手旋转能力。此处只针对高压水泵与流量计恢复旋转，不影响同接口的其他消防方块。</p>
 */
public final class FireFightingWrenchRotation {

    private static final ResourceLocation HIGH_PRESSURE_PUMP =
            ResourceLocation.fromNamespaceAndPath("createfirefightingadd", "high_pressure_pump");
    private static final ResourceLocation FLUID_FLOW_METER =
            ResourceLocation.fromNamespaceAndPath("createfirefightingadd", "fluid_flow_meter");
    private static final ResourceLocation FLOW_METER =
            ResourceLocation.fromNamespaceAndPath("createfirefightingadd", "flow_meter");

    private FireFightingWrenchRotation() {
    }

    public static boolean isTargetBlock(Block block) {
        if (block == null) {
            return false;
        }
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(block);
        return HIGH_PRESSURE_PUMP.equals(id) || FLUID_FLOW_METER.equals(id) || FLOW_METER.equals(id);
    }

    public static boolean isHighPressurePump(Block block) {
        return block != null && HIGH_PRESSURE_PUMP.equals(BuiltInRegistries.BLOCK.getKey(block));
    }

    public static boolean isFlowMeter(Block block) {
        if (block == null) {
            return false;
        }
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(block);
        return FLUID_FLOW_METER.equals(id) || FLOW_METER.equals(id);
    }

    /**
     * 计算旋转后的目标方块状态：
     * <ul>
     *   <li>高压水泵：点击垂直于当前轴的侧面时沿点击面旋转 90°（换轴向），点击当前轴两端面时反转泵送方向
     *       （兼顾改轴与反转，比纯反转更顺手；若只点击端面则与机械动力普通水泵一致反转）；</li>
     *   <li>流量计：点击垂直于当前轴的侧面时沿点击面旋转 90°，点击两端面时反转朝向。</li>
     * </ul>
     */
    public static BlockState computeRotatedState(BlockState originalState, Direction targetedFace) {
        if (originalState == null || targetedFace == null
                || !originalState.hasProperty(BlockStateProperties.FACING)) {
            return originalState;
        }
        Direction current = originalState.getValue(BlockStateProperties.FACING);
        if (current.getAxis() == targetedFace.getAxis()) {
            return originalState.setValue(BlockStateProperties.FACING, current.getOpposite());
        }
        Direction next = current.getClockWise(targetedFace.getAxis());
        return originalState.setValue(BlockStateProperties.FACING, next);
    }

    public static InteractionResult rotate(IWrenchable block, BlockState state, UseOnContext context) {
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        BlockState rotated = computeRotatedState(state, context.getClickedFace());
        if (rotated == state || !rotated.canSurvive(level, pos)) {
            return InteractionResult.PASS;
        }
        BlockState updated = block.updateAfterWrenched(rotated, context);
        if (isHighPressurePump(state.getBlock())) {
            KineticBlockEntity.switchToBlockState(level, pos, updated);
            FluidPropagator.propagateChangedPipe(level, pos, updated);
        } else {
            if (!level.isClientSide) {
                level.setBlock(pos, updated, 3);
            }
            FluidPropagator.propagateChangedPipe(level, pos, updated);
        }
        if (level.getBlockState(pos) != state) {
            IWrenchable.playRotateSound(level, pos);
        }
        return InteractionResult.SUCCESS;
    }
}
