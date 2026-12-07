package dimblend.experience.mixin.compat.cdg;

import com.jesz.createdieselgenerators.CDGTags;
import com.jesz.createdieselgenerators.content.concrete.ConcreteEncasedFluidPipeBlock;
import com.jesz.createdieselgenerators.content.pumpjack.PumpjackHoleBlockEntity;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import com.simibubi.create.content.fluids.pipes.EncasedPipeBlock;
import com.simibubi.create.content.fluids.pipes.GlassFluidPipeBlock;
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import com.simibubi.create.foundation.fluid.SmartFluidTank;
import com.simibubi.create.foundation.utility.CreateLang;
import dimblend.experience.compat.cdg.PumpjackFracturingWater;
import dimblend.experience.compat.cdg.PumpjackHoleAccess;
import dimblend.experience.compat.cdg.PumpjackPipeSweep;
import dimblend.experience.compat.cdg.PumpjackPipeSweep.Segment;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = PumpjackHoleBlockEntity.class, remap = false)
public abstract class PumpjackHoleBlockEntityMixin extends SmartBlockEntity implements PumpjackHoleAccess {
    @Unique
    private static final ResourceLocation DIMBLEND_OIL_PIPE =
            ResourceLocation.fromNamespaceAndPath("dimblend_blocks", "oil_pipe");
    @Unique private static final String DIMBLEND_TOOLTIP = "tooltip.dimblend_experience.pumpjack_hole.";

    @Shadow private boolean valid;
    @Unique private final PumpjackPipeSweep dimblend$sweep = new PumpjackPipeSweep();
    @Unique private PumpjackFracturingWater dimblend$water;
    @Unique private IFluidHandler dimblend$ports;
    @Unique private boolean dimblend$needsWaterSync;
    @Unique private long dimblend$lastSipTick = Long.MIN_VALUE;

    private PumpjackHoleBlockEntityMixin(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    @Unique
    private PumpjackFracturingWater dimblend$water() {
        if (dimblend$water == null) {
            dimblend$water = new PumpjackFracturingWater(this::dimblend$onWaterChanged);
        }
        return dimblend$water;
    }

    @Unique
    private void dimblend$onWaterChanged() {
        setChanged();
        dimblend$needsWaterSync = true;
    }

    @Override
    public boolean dimblend$isAnchored() {
        return dimblend$sweep.isAnchored();
    }

    @Override
    public void dimblend$sipFracturingWater() {
        if (valid && level instanceof ServerLevel server && dimblend$lastSipTick != server.getGameTime()) {
            dimblend$lastSipTick = server.getGameTime();
            dimblend$water().sip();
        }
    }

    @Inject(method = "lambda$registerCapabilities$3", at = @At("RETURN"), cancellable = true,
            require = 2, allow = 2)
    private static void dimblend$exposeWaterPort(PumpjackHoleBlockEntity hole, Direction side,
            CallbackInfoReturnable<IFluidHandler> cir) {
        IFluidHandler oilPort = cir.getReturnValue();
        if (oilPort != null) {
            PumpjackHoleBlockEntityMixin self = (PumpjackHoleBlockEntityMixin) (Object) hole;
            if (self.dimblend$ports == null) {
                self.dimblend$ports = self.dimblend$water().capability(oilPort);
            }
            cir.setReturnValue(self.dimblend$ports);
        }
    }

    @WrapOperation(method = "pumpjackRotation(Z)V", at = @At(value = "INVOKE", target =
            "Lcom/simibubi/create/foundation/fluid/SmartFluidTank;fill(Lnet/neoforged/neoforge/fluids/FluidStack;"
                    + "Lnet/neoforged/neoforge/fluids/capability/IFluidHandler$FluidAction;)I"),
            require = 1, allow = 1)
    private int dimblend$extractWithWater(SmartFluidTank tank, FluidStack oil, IFluidHandler.FluidAction action,
            Operation<Integer> original, @Share("producedOil") LocalBooleanRef producedOil) {
        int produced = dimblend$water().extract(oil, stack -> original.call(tank, stack, action));
        if (produced > 0) {
            producedOil.set(true);
            dimblend$sweep.onExtraction(worldPosition.getY());
        }
        return produced;
    }

    @WrapWithCondition(method = "pumpjackRotation(Z)V", at = @At(value = "INVOKE", target =
            "Lcom/jesz/createdieselgenerators/world/OilChunksSavedData;setChunkOilAmount("
                    + "Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/level/ChunkPos;I)V"),
            require = 1, allow = 1)
    private boolean dimblend$depleteOnlyOnExtraction(ServerLevel level, ChunkPos chunk, int remaining,
            @Share("producedOil") LocalBooleanRef producedOil) {
        return producedOil.get();
    }

    @Inject(method = "pumpjackRotation(Z)V", at = @At("RETURN"), require = 3, allow = 3)
    private void dimblend$syncExtraction(boolean large, CallbackInfo ci,
            @Share("producedOil") LocalBooleanRef producedOil) {
        if (producedOil.get()) {
            dimblend$needsWaterSync = false;
            notifyUpdate();
        }
    }

    @WrapOperation(method = "tick()V", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/level/Level;getBlockState(Lnet/minecraft/core/BlockPos;)"
                    + "Lnet/minecraft/world/level/block/state/BlockState;"), require = 1, allow = 1)
    private BlockState dimblend$validateMixedColumn(Level level, BlockPos pos, Operation<BlockState> original) {
        return dimblend$withOilPipeConnections(original.call(level, pos), level, pos);
    }

    @Inject(method = "tick()V", at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$tickPipeSweep(CallbackInfo ci) {
        if (!(level instanceof ServerLevel server)) {
            return;
        }
        if (dimblend$sweep.isSweeping()) {
            Block oilPipe = BuiltInRegistries.BLOCK.getOptional(DIMBLEND_OIL_PIPE).orElse(null);
            if (oilPipe != null && dimblend$sweep.tick(server.getMinBuildHeight(),
                    y -> dimblend$segment(server, worldPosition.atY(y), oilPipe),
                    y -> dimblend$replacePipe(server, worldPosition.atY(y), oilPipe))) {
                setChanged();
            }
        }
        // Coalesce repeated fills and sips. Extraction sends the new anchor and water state immediately.
        if (dimblend$needsWaterSync && server.getGameTime() % 4 == 0) {
            dimblend$needsWaterSync = false;
            notifyUpdate();
        }
    }

    @Unique
    private Segment dimblend$segment(ServerLevel level, BlockPos pos, Block oilPipe) {
        BlockState state = dimblend$withOilPipeConnections(level.getBlockState(pos), level, pos);
        if (state.is(oilPipe)) {
            return Segment.OIL_PIPE;
        }
        // Match the native vertical-connection checks, which CDG applies before its pipe tag.
        Block block = state.getBlock();
        if (dimblend$usesVerticalConnections(block)) {
            return state.getValue(BlockStateProperties.UP) && state.getValue(BlockStateProperties.DOWN)
                    ? Segment.PIPE : Segment.GAP;
        }
        if (block instanceof GlassFluidPipeBlock) {
            return state.getValue(BlockStateProperties.AXIS) == Direction.Axis.Y ? Segment.PIPE : Segment.GAP;
        }
        if (state.is(CDGTags.PUMPJACK_PIPE)) {
            return Segment.PIPE;
        }
        return state.is(CDGTags.OIL_DEPOSIT) ? Segment.DEPOSIT : Segment.GAP;
    }

    @Unique
    private boolean dimblend$usesVerticalConnections(Block block) {
        return block instanceof PipeBlock || block instanceof EncasedPipeBlock
                || block instanceof ConcreteEncasedFluidPipeBlock;
    }

    @Unique
    private BlockState dimblend$withOilPipeConnections(BlockState state, Level level, BlockPos pos) {
        if (!dimblend$usesVerticalConnections(state.getBlock())) {
            return state;
        }
        // Create's fluid network can close a connection to a converted segment with no fluid capability.
        // In the CDG column scan, the same vertical join still carries the pumpjack rod.
        boolean up = state.getValue(BlockStateProperties.UP);
        boolean down = state.getValue(BlockStateProperties.DOWN);
        if (up && down) {
            return state;
        }
        boolean joinsUp = up || DIMBLEND_OIL_PIPE.equals(BuiltInRegistries.BLOCK.getKey(
                level.getBlockState(pos.above()).getBlock()));
        boolean joinsDown = down || DIMBLEND_OIL_PIPE.equals(BuiltInRegistries.BLOCK.getKey(
                level.getBlockState(pos.below()).getBlock()));
        return joinsUp && joinsDown ? state.setValue(BlockStateProperties.UP, true)
                .setValue(BlockStateProperties.DOWN, true) : state;
    }

    @Unique
    private boolean dimblend$replacePipe(ServerLevel server, BlockPos pos, Block oilPipe) {
        // OilPipeBlock.updateShape derives both vertical connections through the vanilla neighbor pass.
        BlockState replacement = Block.updateFromNeighbourShapes(oilPipe.defaultBlockState(), server, pos);
        return server.setBlock(pos, replacement, Block.UPDATE_ALL);
    }

    @Inject(method = "write(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/HolderLookup$Provider;Z)V",
            at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket,
            CallbackInfo ci) {
        dimblend$water().write(tag, registries);
        dimblend$sweep.write(tag);
    }

    @Inject(method = "read(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/HolderLookup$Provider;Z)V",
            at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket,
            CallbackInfo ci) {
        dimblend$water().read(tag, registries);
        dimblend$sweep.read(tag, worldPosition.getY());
    }

    @Inject(method = "addToGoggleTooltip(Ljava/util/List;Z)Z", at = @At("HEAD"), cancellable = true,
            require = 1, allow = 1)
    private void dimblend$showServerGoggleStatus(List<Component> tooltip, boolean sneaking,
            CallbackInfoReturnable<Boolean> cir) {
        // CDG's original tooltip uses Create's client font to indent its lines.
        if (level == null || !level.isClientSide) {
            cir.setReturnValue(dimblend$appendGoggleStatus(tooltip, false));
        }
    }

    @Inject(method = "addToGoggleTooltip(Ljava/util/List;Z)Z", at = @At("RETURN"), cancellable = true,
            require = 3, allow = 3)
    private void dimblend$showWaterAndAnchor(List<Component> tooltip, boolean sneaking,
            CallbackInfoReturnable<Boolean> cir) {
        if (dimblend$appendGoggleStatus(tooltip, true)) {
            cir.setReturnValue(true);
        }
    }

    @Unique
    private boolean dimblend$appendGoggleStatus(List<Component> tooltip, boolean indent) {
        if (valid) {
            PumpjackFracturingWater water = dimblend$water();
            MutableComponent line = water.credit() > 0
                    ? Component.translatable(DIMBLEND_TOOLTIP + "water_with_credit", water.amount(),
                            PumpjackFracturingWater.TANK_CAPACITY, water.credit())
                    : Component.translatable(DIMBLEND_TOOLTIP + "water", water.amount(),
                            PumpjackFracturingWater.TANK_CAPACITY);
            dimblend$addGoggleLine(tooltip, line.withStyle(ChatFormatting.GRAY), indent);
        }
        if (dimblend$isAnchored()) {
            dimblend$addGoggleLine(tooltip,
                    Component.translatable(DIMBLEND_TOOLTIP + "anchored").withStyle(ChatFormatting.GOLD), indent);
        }
        return valid || dimblend$isAnchored();
    }

    @Unique
    private void dimblend$addGoggleLine(List<Component> tooltip, MutableComponent line, boolean indent) {
        if (indent) {
            CreateLang.builder().add(line).forGoggles(tooltip);
        } else {
            tooltip.add(line);
        }
    }
}
