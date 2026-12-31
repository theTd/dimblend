package dimblend.blocks.compat.rail;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.function.Function;

import org.jetbrains.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 烟囱出风口（原版 {@code cold_sweat:smokestack} 与铜机壳烟囱）护目镜代理辅助（Batch 1231）：
 * 玩家戴工程师护目镜看向接入加压管道的烟囱出风口时，沿连通烟囱链路有界回溯至对应的
 * {@link TrainPressuredTubeBlockEntity}，仅当该管道处于有效温控气体状态（热气/冷气/中和）时
 * 才将护目镜目标代理到管道，从而在出风口直接看到「热气/冷气/中和」与「启动/总数/供应」信息。
 */
public final class TrainTubeOutletGoggleHelper {

    /** 烟囱回溯上限（防止异常超长烟囱链在每帧渲染造成开销）。 */
    public static final int MAX_SMOKESTACK_TRACE_STEPS = 64;

    private static final Direction[] ALL_DIRECTIONS = Direction.values();

    private TrainTubeOutletGoggleHelper() {
    }

    /**
     * 若 {@code startPos} 是连通至有效温控加压管道的烟囱，返回该管道的 {@link BlockPos}；
     * 否则（非烟囱、未连管道、管道为空或仅载液）返回 {@code null}。
     */
    @Nullable
    public static BlockPos findActiveClimateTubeForSmokestack(@Nullable Level level, @Nullable BlockPos startPos) {
        if (level == null || startPos == null || !level.isClientSide) {
            return null;
        }
        BlockState startState = TrainTubeNetworkManager.stateOrNull(level, startPos);
        if (!TrainTubes.isSmokestack(startState)) {
            return null;
        }
        return traceSmokestackToActiveTube(
                startPos,
                MAX_SMOKESTACK_TRACE_STEPS,
                TrainTubeHvacRules.ALLOW_SMOKESTACK_CHAINS,
                pos -> {
                    BlockState state = TrainTubeNetworkManager.stateOrNull(level, pos);
                    if (!TrainTubes.isSmokestack(state)) {
                        return null;
                    }
                    if (TrainTubes.isSmokestackBend(state)) {
                        return ALL_DIRECTIONS;
                    }
                    Direction facing = TrainTubes.smokestackFacing(state);
                    return facing == null ? null : new Direction[] { facing, facing.getOpposite() };
                },
                (pos, axis) -> TrainTubes.smokestackConnectsAlong(
                        TrainTubeNetworkManager.stateOrNull(level, pos), axis),
                (tubePos, faceTowardSmokestack) -> {
                    BlockState neighbor = TrainTubeNetworkManager.stateOrNull(level, tubePos);
                    if (!TrainTubes.isTube(neighbor)
                            || !TrainPressuredTubeBlock.isConnected(neighbor, faceTowardSmokestack)) {
                        return false;
                    }
                    BlockEntity be = level.getBlockEntity(tubePos);
                    if (!(be instanceof TrainPressuredTubeBlockEntity tube)) {
                        return false;
                    }
                    TrainTubeClimateStatus climate = TrainTubeClientBridge.climateFor(level.dimension(), tube);
                    return climate != null && climate.isActive();
                });
    }

    /**
     * 纯图遍历实现（独立可单测，不依赖世界或三方类）：
     * 从 {@code startPos} 出发，按烟囱允许的连出方向做广度优先回溯，命中首个满足
     * {@code isActiveClimateTube} 的邻接加压管道即返回其坐标；若 {@code allowChains == false}，
     * 仅检查 {@code startPos} 紧邻的管道，不再跨多节烟囱延伸。
     */
    @Nullable
    public static BlockPos traceSmokestackToActiveTube(
            BlockPos startPos,
            int maxSteps,
            boolean allowChains,
            Function<BlockPos, Direction[]> exitDirectionsForSmokestack,
            BiPredicate<BlockPos, Direction.Axis> smokestackConnectsAlong,
            BiPredicate<BlockPos, Direction> isActiveClimateTube) {
        if (startPos == null || maxSteps <= 0) {
            return null;
        }
        Direction[] startDirs = exitDirectionsForSmokestack.apply(startPos);
        if (startDirs == null || startDirs.length == 0) {
            return null;
        }
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        Set<Long> visited = new HashSet<>();
        BlockPos start = startPos.immutable();
        queue.add(start);
        visited.add(start.asLong());

        int steps = 0;
        while (!queue.isEmpty() && steps++ < maxSteps) {
            BlockPos current = queue.poll();
            Direction[] dirs = current.equals(start) ? startDirs : exitDirectionsForSmokestack.apply(current);
            if (dirs == null) {
                continue;
            }
            for (Direction dir : dirs) {
                if (dir == null) {
                    continue;
                }
                BlockPos neighbor = current.relative(dir);
                if (isActiveClimateTube.test(neighbor, dir.getOpposite())) {
                    return neighbor.immutable();
                }
                if (allowChains
                        && !visited.contains(neighbor.asLong())
                        && smokestackConnectsAlong.test(neighbor, dir.getAxis())) {
                    visited.add(neighbor.asLong());
                    queue.add(neighbor.immutable());
                }
            }
        }
        return null;
    }
}
