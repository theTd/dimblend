package dimblend.experience.mixin.compat.water;

import java.util.Arrays;
import java.util.function.Predicate;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.content.fluids.FluidTransportBehaviour;
import com.simibubi.create.content.fluids.PipeConnection;
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import dimblend.experience.compat.water.PipeWaterStatus;
import dimblend.experience.compat.water.PipeSourceWaterStatus;
import dimblend.experience.compat.water.WaterFluids;
import dimblend.experience.compat.water.WaterRules;
import net.createmod.catnip.math.BlockFace;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.fluids.FluidStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = FluidTransportBehaviour.class, remap = false)
public abstract class PipeBehaviourWaterMixin implements PipeWaterStatus {

    @Unique
    private final long[] dimblend$lastRejection = new long[6];

    @Unique
    private final long[] dimblend$lastDirectRejection = new long[6];

    @Unique
    private int dimblend$blockedFaces;

    @Unique
    private int dimblend$sourcePurity = -1;

    @Inject(method = "<init>", at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$initializeStatus(CallbackInfo ci) {
        Arrays.fill(dimblend$lastRejection, Long.MIN_VALUE);
        Arrays.fill(dimblend$lastDirectRejection, Long.MIN_VALUE);
    }

    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
            target = "Lcom/simibubi/create/content/fluids/PipeConnection;manageFlows(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/neoforged/neoforge/fluids/FluidStack;Ljava/util/function/Predicate;)Z"),
            require = 1, allow = 1)
    private boolean dimblend$pressurePumpFlow(PipeConnection connection, Level world, BlockPos pos,
            FluidStack internal, Predicate<FluidStack> extraction, Operation<Boolean> original) {
        BlockPos adjacent = pos.relative(connection.side);
        boolean blockedPump = WaterRules.blocksDirtyPipeFlow(WaterFluids.blockId(world.getBlockState(pos)));
        boolean adjacentPump = world.isLoaded(adjacent)
                && WaterRules.blocksDirtyPipeFlow(WaterFluids.blockId(world.getBlockState(adjacent)));
        if (!blockedPump && !adjacentPump) {
            return original.call(connection, world, pos, internal, extraction);
        }
        var face = new BlockFace(pos, connection.side);
        if (WaterFluids.dirty(internal) && connection.getPressure().getSecond() > 0) {
            PipeWaterStatus.reject(world, face);
            internal = FluidStack.EMPTY;
        }
        return original.call(connection, world, pos, internal, (Predicate<FluidStack>) candidate -> {
            if (WaterFluids.dirty(candidate)) {
                PipeWaterStatus.reject(world, face);
                PipeWaterStatus.reject(world, face.getOpposite());
                return false;
            }
            return extraction.test(candidate);
        });
    }

    @Override
    public void dimblend$rejectedDirtyWater(Direction face, long tick) {
        dimblend$lastRejection[face.get3DDataValue()] = tick;
    }

    @Override
    public void dimblend$rejectedDirectDirtyWater(Direction face, long tick) {
        dimblend$lastDirectRejection[face.get3DDataValue()] = tick;
    }

    @Override
    public int dimblend$blockedWaterFaces() {
        return dimblend$blockedFaces;
    }

    @Override
    public int dimblend$extractedPurity() {
        return dimblend$sourcePurity;
    }

    @Inject(method = "tick", at = @At("RETURN"), require = 5, allow = 5)
    private void dimblend$syncStatus(CallbackInfo ci) {
        FluidTransportBehaviour pipe = (FluidTransportBehaviour) (Object) this;
        SmartBlockEntity owner = pipe.blockEntity;
        Level level = owner.getLevel();
        if (level == null || level.isClientSide) {
            return;
        }
        int purity = -1;
        long now = level.getGameTime();
        int pressured = 0;
        if (pipe.interfaces != null) {
            for (var entry : pipe.interfaces.entrySet()) {
                Direction face = entry.getKey();
                int index = face.get3DDataValue();
                PipeConnection connection = entry.getValue();
                if (connection.hasPressure()) {
                    pressured |= 1 << index;
                }
                FluidStack drawn = connection.getProvidedFluid();
                if (connection instanceof PipeSourceWaterStatus source && source.dimblend$isOpenWaterSource()
                        && drawn.is(net.minecraft.world.level.material.Fluids.WATER)) {
                    purity = WaterFluids.purity(drawn);
                }
            }
        }
        // 直推面的拒绝不经过 Create 的背压回路（泵在水带远侧时 back 面根本没有压强），
        // 因此掩码由 WaterRules 统一结算，而不是只认 interfaces 里带压强的面。
        int blocked = WaterRules.blockedWaterFaces(dimblend$lastRejection, dimblend$lastDirectRejection,
                pressured, now);
        if (dimblend$blockedFaces != blocked || dimblend$sourcePurity != purity) {
            dimblend$blockedFaces = blocked;
            dimblend$sourcePurity = purity;
            owner.sendData();
        }
    }

    @Inject(method = "write", at = @At("HEAD"), require = 1, allow = 1)
    private void dimblend$writeStatus(CompoundTag tag, HolderLookup.Provider registries, boolean packet, CallbackInfo ci) {
        if (packet) {
            tag.putInt("DimBlendDirtyWaterFaces", dimblend$blockedFaces);
            tag.putInt("DimBlendSourceWaterPurity", dimblend$sourcePurity);
        }
    }

    @Inject(method = "read", at = @At("HEAD"), require = 1, allow = 1)
    private void dimblend$readStatus(CompoundTag tag, HolderLookup.Provider registries, boolean packet, CallbackInfo ci) {
        if (packet) {
            dimblend$blockedFaces = tag.getInt("DimBlendDirtyWaterFaces");
            dimblend$sourcePurity = tag.contains("DimBlendSourceWaterPurity") ? tag.getInt("DimBlendSourceWaterPurity") : -1;
        }
    }
}
