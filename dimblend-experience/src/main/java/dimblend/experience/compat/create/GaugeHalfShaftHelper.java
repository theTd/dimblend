package dimblend.experience.compat.create;

import com.simibubi.create.content.equipment.wrench.IWrenchable;
import com.simibubi.create.content.kinetics.base.DirectionalAxisKineticBlock;
import com.simibubi.create.content.kinetics.base.IRotate;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import com.simibubi.create.content.kinetics.gauge.GaugeBlock;
import com.simibubi.create.content.kinetics.gauge.GaugeBlockEntity;
import dimblend.experience.DimBlend;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.BlockEvent;
import org.jetbrains.annotations.Nullable;

/**
 * 应力表 / 转速表（{@link GaugeBlock}）单端半轴运行时协调器。
 * 仅在 {@code create} 在场时由 {@link DimBlend} 显式注册，避免无 Create 环境类加载失败。
 */
public final class GaugeHalfShaftHelper {

    private static final ThreadLocal<Direction> LAST_PLACED_ON_SIDE = new ThreadLocal<>();

    private GaugeHalfShaftHelper() {
    }

    public static void register() {
        NeoForge.EVENT_BUS.addListener(GaugeHalfShaftHelper::onGaugePlace);
    }

    /** 由 {@code GaugeBlock#getStateForPlacement} 记录玩家贴靠的那一侧方向（指向被贴靠的邻居）。 */
    public static void rememberPlacementClick(Direction clickedFace) {
        if (clickedFace != null) {
            LAST_PLACED_ON_SIDE.set(clickedFace.getOpposite());
        } else {
            LAST_PLACED_ON_SIDE.remove();
        }
    }

    public static Direction consumePlacementClick() {
        Direction dir = LAST_PLACED_ON_SIDE.get();
        LAST_PLACED_ON_SIDE.remove();
        return dir;
    }

    public static boolean hasShaftTowards(LevelReader world, BlockPos pos, BlockState state, Direction face) {
        if (!(state.getBlock() instanceof GaugeBlock gauge)) {
            return false;
        }
        Direction.Axis axis = gauge.getRotationAxis(state);
        if (face.getAxis() != axis) {
            return false;
        }
        boolean shaftNegative = false;
        if (world != null && pos != null) {
            BlockEntity be = getBlockEntityNonBlocking(world, pos);
            if (be instanceof GaugeShaftSideAccess access) {
                shaftNegative = access.dimblend$isShaftNegative();
            }
        }
        return face == GaugeHalfShaftRules.shaftDirection(axis, shaftNegative);
    }

    public static Direction shaftDirectionOf(GaugeBlockEntity be) {
        BlockState state = be.getBlockState();
        Direction.Axis axis = state.getBlock() instanceof GaugeBlock gauge
                ? gauge.getRotationAxis(state)
                : Direction.Axis.X;
        boolean shaftNegative = be instanceof GaugeShaftSideAccess access && access.dimblend$isShaftNegative();
        return GaugeHalfShaftRules.shaftDirection(axis, shaftNegative);
    }

    public static void onGaugePlace(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        if (!(event.getPlacedBlock().getBlock() instanceof GaugeBlock)) {
            return;
        }
        Direction preferred = consumePlacementClick();
        BlockEntity be = level.getBlockEntity(event.getPos());
        if (be instanceof GaugeBlockEntity gauge) {
            resolveAndApply(level, event.getPos(), event.getPlacedBlock(), gauge, preferred);
        }
    }

    /** 首次服务端 tick 兜底（覆盖蓝图、/setblock、旧档加载等不走 EntityPlaceEvent 的情况）。 */
    public static void ensureResolvedOnTick(GaugeBlockEntity gauge) {
        if (!(gauge instanceof GaugeShaftSideAccess access) || access.dimblend$isShaftSideResolved()) {
            return;
        }
        Level level = gauge.getLevel();
        if (level == null || level.isClientSide) {
            return;
        }
        resolveAndApply(level, gauge.getBlockPos(), gauge.getBlockState(), gauge, null);
    }

    private static void resolveAndApply(
            Level level, BlockPos pos, BlockState state, GaugeBlockEntity gauge, @Nullable Direction preferred) {
        if (!(state.getBlock() instanceof GaugeBlock gaugeBlock)
                || !(gauge instanceof GaugeShaftSideAccess access)) {
            return;
        }
        Direction.Axis axis = gaugeBlock.getRotationAxis(state);
        Direction posDir = Direction.fromAxisAndDirection(axis, Direction.AxisDirection.POSITIVE);
        Direction negDir = posDir.getOpposite();

        NeighborProbe posProbe = probeNeighbor(level, pos, posDir);
        NeighborProbe negProbe = probeNeighbor(level, pos, negDir);
        boolean chosenNeg = GaugeHalfShaftRules.resolveShaftNegative(
                axis,
                posProbe.hasShaft(),
                negProbe.hasShaft(),
                posProbe.rotating(),
                negProbe.rotating(),
                preferred);

        boolean changed = access.dimblend$isShaftNegative() != chosenNeg;
        if (changed) {
            // 必须在旧半轴方向仍生效时断链并从旧 KineticNetwork.members 摘除，再翻面重连
            gauge.detachKinetics();
            gauge.removeSource();
            gauge.clearKineticInformation();
        }
        access.dimblend$setShaftNegative(chosenNeg);
        access.dimblend$setShaftSideResolved(true);
        if (changed) {
            gauge.updateSpeed = true;
            gauge.attachKinetics();
        }
        gauge.setChanged();
        gauge.sendData();
    }

    /**
     * 扳手右键旋转应力表 / 转速表（同时更新朝向与单端半轴，且豁免停机限制）。
     */
    public static InteractionResult handleWrenchRotate(BlockState state, UseOnContext context) {
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        if (!(state.getBlock() instanceof GaugeBlock)) {
            return InteractionResult.PASS;
        }
        if (level.isClientSide) {
            return InteractionResult.SUCCESS;
        }
        BlockEntity be = level.getBlockEntity(pos);
        if (!(be instanceof GaugeBlockEntity gauge) || !(be instanceof GaugeShaftSideAccess access)) {
            return InteractionResult.PASS;
        }
        Direction facing = state.getValue(DirectionalAxisKineticBlock.FACING);
        boolean axisAlongFirst = state.getValue(DirectionalAxisKineticBlock.AXIS_ALONG_FIRST_COORDINATE);
        boolean shaftNegative = access.dimblend$isShaftNegative();

        GaugeHalfShaftRules.RotationResult result = GaugeHalfShaftRules.computeWrenchRotation(
                facing, axisAlongFirst, shaftNegative, context.getClickedFace());
        BlockState nextState = state
                .setValue(DirectionalAxisKineticBlock.FACING, result.facing())
                .setValue(DirectionalAxisKineticBlock.AXIS_ALONG_FIRST_COORDINATE, result.axisAlongFirst());
        if (!nextState.canSurvive(level, pos)) {
            return InteractionResult.PASS;
        }

        // 必须在旧半轴方向仍生效时断链并从旧 KineticNetwork.members 摘除，避免旧网络残留成员
        gauge.detachKinetics();
        gauge.removeSource();
        gauge.clearKineticInformation();
        access.dimblend$setShaftNegative(result.shaftNegative());
        access.dimblend$setShaftSideResolved(true);

        if (!nextState.equals(state)) {
            BlockState updated = ((IWrenchable) state.getBlock()).updateAfterWrenched(nextState, context);
            KineticBlockEntity.switchToBlockState(level, pos, updated);
            // switchToBlockState 可能复用同一 BE，也可能刷新状态；无论如何确保半轴位与网络刷新
            BlockEntity after = level.getBlockEntity(pos);
            if (after instanceof GaugeBlockEntity afterGauge && after instanceof GaugeShaftSideAccess afterAccess) {
                if (afterGauge != gauge) {
                    afterGauge.removeSource();
                    afterGauge.clearKineticInformation();
                }
                afterAccess.dimblend$setShaftNegative(result.shaftNegative());
                afterAccess.dimblend$setShaftSideResolved(true);
                afterGauge.updateSpeed = true;
                afterGauge.attachKinetics();
                afterGauge.setChanged();
                afterGauge.sendData();
            }
        } else {
            gauge.updateSpeed = true;
            gauge.attachKinetics();
            gauge.setChanged();
            gauge.sendData();
        }
        IWrenchable.playRotateSound(level, pos);
        return InteractionResult.SUCCESS;
    }

    private record NeighborProbe(boolean hasShaft, boolean rotating) {
    }

    private static NeighborProbe probeNeighbor(Level level, BlockPos gaugePos, Direction dir) {
        BlockPos neighborPos = gaugePos.relative(dir);
        if (level.getChunkSource().getChunkNow(neighborPos.getX() >> 4, neighborPos.getZ() >> 4) == null) {
            return new NeighborProbe(false, false);
        }
        BlockState neighborState = level.getBlockState(neighborPos);
        Block block = neighborState.getBlock();
        boolean hasShaft = block instanceof IRotate rotate
                && rotate.hasShaftTowards(level, neighborPos, neighborState, dir.getOpposite());
        if (!hasShaft) {
            return new NeighborProbe(false, false);
        }
        boolean rotating = level.getBlockEntity(neighborPos) instanceof KineticBlockEntity kbe
                && KineticPlacementGuardRules.isRotating(kbe.getSpeed(), kbe.getTheoreticalSpeed());
        return new NeighborProbe(true, rotating);
    }

    @Nullable
    private static BlockEntity getBlockEntityNonBlocking(LevelReader world, BlockPos pos) {
        if (world instanceof Level level) {
            var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
            return chunk == null ? null : chunk.getBlockEntity(pos);
        }
        if (world instanceof BlockGetter getter) {
            return getter.getBlockEntity(pos);
        }
        return null;
    }
}
