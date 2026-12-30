package dimblend.experience.compat.create;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.simibubi.create.content.kinetics.RotationPropagator;
import com.simibubi.create.content.kinetics.base.IRotate;
import com.simibubi.create.content.kinetics.base.KineticBlock;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import com.simibubi.create.content.kinetics.gauge.GaugeBlock;

import dimblend.experience.Config;
import dimblend.experience.mixin.compat.create.RotationPropagatorInvoker;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * 零转速动力方块放置守卫（2026-12-28 用户需求，仿 {@code CdgPlacementGuard}）：
 * 把一个可传递应力的 Create/附属 动力方块放到正在转动的网络上 → 放行放置、下一 tick 末
 * 破坏自身并按 loot 掉落（{@code destroyBlock(pos, true)}）。
 *
 * <p>不取消 {@code EntityPlaceEvent}（避免客户端预测鬼影）；放置当 tick {@code getSpeed()} 恒 0，
 * 网络转速首个服务端 tick 才由 {@code attachKinetics} 写入，故沿用 PENDING → READY → 判定 的
 * 两跳延迟。多格放置（{@link BlockEvent.EntityMultiPlaceEvent}）逐快照检查每一格。</p>
 *
 * <p>过滤：旧状态已是动力学方块 / 新旧同一方块（扳手换轴、外壳包覆、杆↔带转换）一律跳过。
 * 独立放置的发电机（水车、手摇、创造马达、柴油机等自身产速且放置时四邻无转动方块）不拆。</p>
 */
public final class KineticPlacementGuard {

    public static void register() {
        NeoForge.EVENT_BUS.addListener(KineticPlacementGuard::onPlace);
        NeoForge.EVENT_BUS.addListener(KineticPlacementGuard::onServerTick);
    }

    /** 待判定项：hadSpinningNeighbor 在放置瞬间采样，creative 记录放置者模式。 */
    private record PendingCheck(ServerLevel level, BlockPos pos, Block placedBlock,
            boolean hadSpinningNeighbor, boolean creative) {
    }

    private static final List<PendingCheck> PENDING = new ArrayList<>();
    private static final List<PendingCheck> READY = new ArrayList<>();

    public static void onPlace(BlockEvent.EntityPlaceEvent event) {
        if (!Config.isLoaded() || !Config.KINETIC_PLACEMENT_GUARD.get()) {
            return;
        }
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        boolean creative = event.getEntity() instanceof Player player && player.isCreative();
        if (event instanceof BlockEvent.EntityMultiPlaceEvent multi) {
            Set<BlockPos> placedPositions = new HashSet<>();
            for (var snapshot : multi.getReplacedBlockSnapshots()) {
                placedPositions.add(snapshot.getPos().immutable());
            }
            for (var snapshot : multi.getReplacedBlockSnapshots()) {
                considerSnapshot(level, snapshot.getPos(), snapshot.getState(), snapshot.getCurrentState(),
                        creative, placedPositions);
            }
            return;
        }
        var snapshot = event.getBlockSnapshot();
        considerSnapshot(level, event.getPos(), snapshot.getState(), snapshot.getCurrentState(),
                creative, Set.of(event.getPos().immutable()));
    }

    private static void considerSnapshot(ServerLevel level, BlockPos pos, BlockState oldState,
            BlockState newState, boolean creative, Set<BlockPos> placedInSameEvent) {
        Block block = newState.getBlock();
        if (block instanceof GaugeBlock) {
            return;
        }
        boolean kinetic = isKinetic(block);
        if (!KineticPlacementGuardRules.isCandidateBlock(kinetic, namespace(block),
                KineticPlacementGuardRules.ACTIVE_SCOPE_MODE)) {
            return;
        }
        if (KineticPlacementGuardRules.isInPlaceConversion(isKinetic(oldState.getBlock()),
                oldState.getBlock() == block)) {
            return;
        }
        boolean hadSpinningConnectedNeighbor = hasSpinningConnectedNeighbor(level, pos, placedInSameEvent);
        PENDING.add(new PendingCheck(level, pos.immutable(), block, hadSpinningConnectedNeighbor, creative));
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (!READY.isEmpty()) {
            List<PendingCheck> batch = List.copyOf(READY);
            READY.clear();
            for (PendingCheck pending : batch) {
                checkAndDestroy(pending);
            }
        }
        READY.addAll(PENDING);
        PENDING.clear();
    }

    private static boolean isKinetic(Block block) {
        return block instanceof IRotate || block instanceof KineticBlock;
    }

    private static String namespace(Block block) {
        ResourceLocation id = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(block);
        return id == null ? "" : id.getNamespace();
    }

    /**
     * 检查与本次放置方块存在真实动力学传动连接的外部邻居是否已经在转（或过载理论转速非零）。
     *
     * <p>复用 Create 的 {@code RotationPropagator#getPotentialNeighbourLocations} 与
     * {@code RotationPropagator#isConnected}：无轴向/齿轮/链带连接的旁侧旋转轴、以及面向本方的
     * 断开离合器均返回 {@code false}，绝不误拆旁侧独立放置的水车/引擎等动力源；同时排除同一次
     * 多格放置自身成员，且全程 {@code getChunkNow} 非阻塞读取。</p>
     */
    private static boolean hasSpinningConnectedNeighbor(ServerLevel level, BlockPos pos,
            Set<BlockPos> placedInSameEvent) {
        LevelChunk selfChunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (selfChunk == null || !(selfChunk.getBlockEntity(pos) instanceof KineticBlockEntity placed)) {
            return false;
        }
        for (BlockPos neighbor : RotationPropagatorInvoker.dimblend$getPotentialNeighbourLocations(placed)) {
            if (placedInSameEvent.contains(neighbor)) {
                continue;
            }
            LevelChunk chunk = level.getChunkSource().getChunkNow(neighbor.getX() >> 4, neighbor.getZ() >> 4);
            if (chunk == null) {
                continue;
            }
            if (!(chunk.getBlockEntity(neighbor) instanceof KineticBlockEntity kbe)) {
                continue;
            }
            if (!KineticPlacementGuardRules.isRotating(kbe.getSpeed(), kbe.getTheoreticalSpeed())) {
                continue;
            }
            // isConnected 校验真实传动连接（含 hasShaftTowards + 齿轮箱/分轴 getAxisModifier != 0 +
            // 齿轮啮合 + 链条 + 速度控制器 + 自定义连接），双向检查覆盖大齿轮↔调速器，无连接旁邻不会命中。
            if (RotationPropagator.isConnected(kbe, placed) || RotationPropagator.isConnected(placed, kbe)) {
                return true;
            }
        }
        return false;
    }

    private static void checkAndDestroy(PendingCheck pending) {
        ServerLevel level = pending.level();
        BlockPos pos = pending.pos();
        LevelChunk chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null) {
            return;
        }
        BlockState state = level.getBlockState(pos);
        if (state.getBlock() != pending.placedBlock()) {
            return; // 被别的监听/玩家立即替换：不再处理
        }
        if (!(level.getBlockEntity(pos) instanceof KineticBlockEntity kbe)) {
            return;
        }
        if (KineticPlacementGuardRules.shouldBreak(pending.creative(), pending.hadSpinningNeighbor(),
                kbe.getSpeed(), kbe.getTheoreticalSpeed(), kbe.isSource(), kbe.hasSource(),
                KineticPlacementGuardRules.ACTIVE_SCOPE_MODE)) {
            level.destroyBlock(pos, true);
        }
    }

    private KineticPlacementGuard() {
    }
}