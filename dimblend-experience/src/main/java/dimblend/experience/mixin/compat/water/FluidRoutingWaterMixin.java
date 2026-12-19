package dimblend.experience.mixin.compat.water;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import com.simibubi.create.content.fluids.FlowSource;
import com.simibubi.create.content.fluids.FluidNetwork;
import com.simibubi.create.content.fluids.FluidTransportBehaviour;
import com.simibubi.create.content.fluids.OpenEndedPipe;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import dimblend.experience.compat.water.FilterWaterStatus;
import dimblend.experience.compat.water.PipeWaterStatus;
import dimblend.experience.compat.water.WaterFluids;
import dimblend.experience.compat.water.WaterRules;
import net.createmod.catnip.data.Pair;
import net.createmod.catnip.math.BlockFace;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = FluidNetwork.class, remap = false)
public abstract class FluidRoutingWaterMixin {

    @Shadow
    private Level world;

    @Shadow
    private BlockFace start;

    @Shadow
    private FluidStack fluid;

    @WrapOperation(method = "tick", at = @At(value = "NEW", target = "(Ljava/util/Collection;)Ljava/util/ArrayList;"),
            require = 1, allow = 1)
    private ArrayList<Pair<BlockFace, FlowSource>> dimblend$pruneBeforeSplitting(
            Collection<Pair<BlockFace, FlowSource>> targets, Operation<ArrayList<Pair<BlockFace, FlowSource>>> original,
            @Share("dimblend$simulatedOutputs") LocalRef<ArrayList<Pair<BlockFace, FlowSource>>> simulatedOutputs) {
        var planned = simulatedOutputs.get();
        if (planned != null) {
            return original.call(planned);
        }
        var outputs = original.call(targets);
        if (!WaterFluids.dirty(fluid)) {
            return outputs;
        }

        // A cached Create target can outlive a change in pressure, a pipe or a pump.
        // Validate current flow before simulating, then use that plan for the committed transfer.
        Set<BlockFace> reachable = dimblend$reachableDirtyOutputs();
        Set<BlockFace> seen = new HashSet<>();
        outputs.removeIf(pair -> {
            BlockFace face = pair.getFirst();
            if (!reachable.contains(face) || !seen.add(face) || !world.isLoaded(face.getConnectedPos())) {
                return true;
            }
            // 批次 1220（Q5）：开口端（OpenEndedPipe，脏水/净水）排入世界一律直接销毁（同排入空的创造
            // 模式流体储罐），视同白名单接收槽放行——不记脏水拒绝，护目镜不再显示「太脏了 堵住了」。
            if (pair.getSecond() instanceof OpenEndedPipe) {
                return false;
            }
            if (WaterRules.acceptsDirtyPipeWater(WaterFluids.blockId(world.getBlockState(face.getConnectedPos())))) {
                return false;
            }
            PipeWaterStatus.reject(world, face);
            return true;
        });
        simulatedOutputs.set(new ArrayList<>(outputs));
        return outputs;
    }

    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/neoforged/neoforge/fluids/capability/IFluidHandler;fill(Lnet/neoforged/neoforge/fluids/FluidStack;Lnet/neoforged/neoforge/fluids/capability/IFluidHandler$FluidAction;)I"),
            require = 1, allow = 1)
    private int dimblend$measureFilterSupply(IFluidHandler target,
            FluidStack offered, FluidAction action,
            Operation<Integer> original,
            @Local(name = "pair") Pair<BlockFace, FlowSource> endpoint, @Local(name = "toTransfer") int share) {
        if (action.simulate() && WaterFluids.dirty(offered)) {
            FilterWaterStatus.record(world, endpoint.getFirst().getConnectedPos(), share);
        }
        return original.call(target, offered, action);
    }

    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/neoforged/neoforge/fluids/capability/IFluidHandler;drain(ILnet/neoforged/neoforge/fluids/capability/IFluidHandler$FluidAction;)Lnet/neoforged/neoforge/fluids/FluidStack;"),
            require = 1, allow = 1)
    private FluidStack dimblend$checkFallbackSource(IFluidHandler source, int limit, FluidAction action,
            Operation<FluidStack> original) {
        if (limit <= 0) {
            return FluidStack.EMPTY;
        }
        FluidStack candidate = original.call(source, limit, FluidAction.SIMULATE);
        if (!FluidStack.isSameFluidSameComponents(candidate, fluid)) {
            return FluidStack.EMPTY;
        }
        return action.simulate() ? candidate : original.call(source, limit, action);
    }

    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/neoforged/neoforge/fluids/capability/IFluidHandler;drain(Lnet/neoforged/neoforge/fluids/FluidStack;Lnet/neoforged/neoforge/fluids/capability/IFluidHandler$FluidAction;)Lnet/neoforged/neoforge/fluids/FluidStack;"),
            require = 1, allow = 1)
    private FluidStack dimblend$skipEmptyRequest(IFluidHandler source, FluidStack request, FluidAction action,
            Operation<FluidStack> original) {
        return request.isEmpty() ? FluidStack.EMPTY : original.call(source, request, action);
    }

    @Unique
    private Set<BlockFace> dimblend$reachableDirtyOutputs() {
        Set<BlockFace> outputs = new HashSet<>();
        Set<BlockFace> visited = new HashSet<>();
        var pending = new ArrayDeque<BlockFace>();
        pending.add(start);
        while (!pending.isEmpty()) {
            BlockFace entry = pending.removeFirst();
            if (!visited.add(entry) || !world.isLoaded(entry.getPos())) {
                continue;
            }
            var pipe = BlockEntityBehaviour.get(world, entry.getPos(), FluidTransportBehaviour.TYPE);
            if (pipe == null || !dimblend$hasFlow(pipe, entry.getFace(), true)) {
                continue;
            }
            if (WaterRules.blocksDirtyPipeFlow(WaterFluids.blockId(world.getBlockState(entry.getPos())))) {
                PipeWaterStatus.reject(world, entry);
                PipeWaterStatus.reject(world, entry.getOpposite());
                continue;
            }
            for (Direction direction : Direction.values()) {
                if (direction == entry.getFace() || !dimblend$hasFlow(pipe, direction, false)) {
                    continue;
                }
                var exit = new BlockFace(entry.getPos(), direction);
                outputs.add(exit);
                if (world.isLoaded(exit.getConnectedPos())
                        && WaterRules.blocksDirtyPipeFlow(WaterFluids.blockId(world.getBlockState(exit.getConnectedPos())))) {
                    PipeWaterStatus.reject(world, exit);
                } else {
                    pending.addLast(exit.getOpposite());
                }
            }
        }
        return outputs;
    }

    @Unique
    private boolean dimblend$hasFlow(FluidTransportBehaviour pipe, Direction face, boolean inbound) {
        var flow = pipe.getFlow(face);
        return flow != null && flow.complete && flow.inbound == inbound
                && FluidStack.isSameFluidSameComponents(flow.fluid, fluid);
    }
}
