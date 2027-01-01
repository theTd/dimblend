package dimblend.experience.mixin.compat.create;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.content.fluids.FluidNetwork;
import com.simibubi.create.content.fluids.PipeConnection;
import dimblend.experience.compat.firefightingadd.PipelineTurbineFlowTracker;
import dimblend.experience.compat.firefightingadd.PipelineTurbineFluidRules;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;
import net.createmod.catnip.data.Pair;
import net.createmod.catnip.math.BlockFace;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Slice;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Create {@link FluidNetwork} 真实输液路径精确刻追踪（Batch 0101）：
 * <ul>
 *   <li>仅在 {@code EXECUTE} 阶段有端点实际接收流体（{@code fill > 0}）且流体满足
 *       {@link PipelineTurbineFluidRules#isAllowedFluid(FluidStack)} 时，沿当前网络真实出流边
 *       逆向回溯至起点，将本刻活跃路径上的管道坐标登记进 {@link PipelineTurbineFlowTracker}
 *       （同刻多目标共享去重集合，避免重复遍历共用干管）；</li>
 *   <li>本刻评估结束（含缸满、源枯竭、流体切换为禁流等提前返回路径）或网络 {@code reset()} 时，
 *       立刻失效所有上一刻活跃但本刻未再输液的坐标，确保首个无输液刻即刻清零。</li>
 * </ul>
 */
@Mixin(value = FluidNetwork.class, remap = false)
public abstract class FluidNetworkPipelineFlowMixin {

    @Unique
    private static final int DIMBLEND_MAX_BACKTRACK_NODES = 4096;

    @Shadow
    Level world;

    @Shadow
    BlockFace start;

    @Shadow
    int pauseBeforePropagation;

    @Shadow
    Set<BlockPos> visited;

    @Shadow
    FluidStack fluid;

    @Shadow
    @Nullable
    private PipeConnection get(BlockFace location) {
        throw new AssertionError();
    }

    @Unique
    @Nullable
    private BlockFace dimblend$currentTargetFace;

    @Unique
    private Set<BlockPos> dimblend$lastActivePositions = new HashSet<>();

    @Unique
    private Set<BlockPos> dimblend$thisTickActivePositions = new HashSet<>();

    @Unique
    private boolean dimblend$evaluatedThisTick;

    @Inject(method = "reset()V", at = @At("HEAD"), require = 1, allow = 1, remap = false)
    private void dimblend$invalidateOnReset(CallbackInfo ci) {
        this.dimblend$currentTargetFace = null;
        this.dimblend$evaluatedThisTick = false;
        if (this.world instanceof ServerLevel serverLevel && !this.dimblend$lastActivePositions.isEmpty()) {
            long now = serverLevel.getGameTime();
            for (BlockPos pos : this.dimblend$lastActivePositions) {
                PipelineTurbineFlowTracker.invalidateIfNotFlowedAt(serverLevel, pos, now);
            }
        }
        this.dimblend$lastActivePositions.clear();
        this.dimblend$thisTickActivePositions.clear();
    }

    @Inject(method = "tick()V", at = @At("HEAD"), require = 1, allow = 1, remap = false)
    private void dimblend$beginTickEvaluation(CallbackInfo ci) {
        this.dimblend$currentTargetFace = null;
        this.dimblend$thisTickActivePositions.clear();
        this.dimblend$evaluatedThisTick = this.pauseBeforePropagation <= 0;
    }

    @Inject(method = "tick()V", at = @At("RETURN"), require = 7, allow = 7, remap = false)
    private void dimblend$finishTickEvaluation(CallbackInfo ci) {
        this.dimblend$currentTargetFace = null;
        if (!this.dimblend$evaluatedThisTick) {
            return;
        }
        this.dimblend$evaluatedThisTick = false;
        if (this.world instanceof ServerLevel serverLevel && !this.dimblend$lastActivePositions.isEmpty()) {
            long now = serverLevel.getGameTime();
            for (BlockPos prevPos : this.dimblend$lastActivePositions) {
                if (!this.dimblend$thisTickActivePositions.contains(prevPos)) {
                    PipelineTurbineFlowTracker.invalidateIfNotFlowedAt(serverLevel, prevPos, now);
                }
            }
        }
        Set<BlockPos> swap = this.dimblend$lastActivePositions;
        this.dimblend$lastActivePositions = this.dimblend$thisTickActivePositions;
        this.dimblend$thisTickActivePositions = swap;
        this.dimblend$thisTickActivePositions.clear();
    }

    @WrapOperation(
            method = "tick()V",
            at = @At(value = "INVOKE", target = "Lnet/createmod/catnip/data/Pair;getSecond()Ljava/lang/Object;"),
            slice = @Slice(from = @At(value = "INVOKE",
                    target = "Lnet/neoforged/neoforge/fluids/capability/IFluidHandler;getTanks()I")),
            require = 1,
            allow = 1,
            remap = false
    )
    private Object dimblend$captureCurrentTargetFace(Pair<?, ?> pair, Operation<Object> original) {
        this.dimblend$currentTargetFace = pair.getFirst() instanceof BlockFace face ? face : null;
        return original.call(pair);
    }

    @WrapOperation(
            method = "tick()V",
            at = @At(value = "INVOKE",
                    target = "Lnet/neoforged/neoforge/fluids/capability/IFluidHandler;fill("
                            + "Lnet/neoforged/neoforge/fluids/FluidStack;"
                            + "Lnet/neoforged/neoforge/fluids/capability/IFluidHandler$FluidAction;)I"),
            require = 1,
            allow = 1,
            remap = false
    )
    private int dimblend$recordAllowedExecutedFlow(IFluidHandler targetHandler, FluidStack resource,
            IFluidHandler.FluidAction action, Operation<Integer> original) {
        int filled = original.call(targetHandler, resource, action);
        BlockFace targetFace = this.dimblend$currentTargetFace;
        if (action == IFluidHandler.FluidAction.EXECUTE
                && filled > 0
                && targetFace != null
                && this.world instanceof ServerLevel serverLevel
                && !this.fluid.isEmpty()
                && PipelineTurbineFluidRules.isAllowedFluid(this.fluid)) {
            this.dimblend$markUpstreamFlowPath(serverLevel, targetFace.getPos());
        }
        return filled;
    }

    @Unique
    private void dimblend$markUpstreamFlowPath(ServerLevel serverLevel, BlockPos targetPipePos) {
        BlockPos seed = targetPipePos.immutable();
        if (!this.dimblend$thisTickActivePositions.add(seed)) {
            return;
        }
        BlockPos startPos = this.start != null ? this.start.getPos() : null;
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        queue.add(seed);
        int budget = DIMBLEND_MAX_BACKTRACK_NODES;
        while (!queue.isEmpty() && budget-- > 0) {
            BlockPos cur = queue.poll();
            PipelineTurbineFlowTracker.recordActiveFlow(serverLevel, cur);
            if (cur.equals(startPos)) {
                continue;
            }
            for (Direction dir : Direction.values()) {
                BlockPos prev = cur.relative(dir);
                if (this.dimblend$thisTickActivePositions.contains(prev)) {
                    continue;
                }
                if (!this.visited.contains(prev) && !prev.equals(startPos)) {
                    continue;
                }
                PipeConnection outConn = this.get(new BlockFace(prev, dir.getOpposite()));
                if (outConn == null) {
                    continue;
                }
                FluidStack outbound = outConn.provideOutboundFlow();
                if (!outbound.isEmpty() && FluidStack.isSameFluidSameComponents(outbound, this.fluid)) {
                    BlockPos imm = prev.immutable();
                    if (this.dimblend$thisTickActivePositions.add(imm)) {
                        queue.add(imm);
                    }
                }
            }
        }
    }
}
