package dimblend.mixin.voidscape;

import dimblend.compat.VoidscapeTankRules;
import dimblend.compat.VoidscapeUndeadInfusion;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "tamaized.voidscape.block.entity.InfuserBlockEntity", remap = false)
public abstract class InfuserBlockEntityMixin {

    @Inject(method = "tick", at = @At("HEAD"), require = 1, allow = 1)
    private static void dimblend$remoteUndead(
            Level level, BlockPos pos, BlockState state, BlockEntity be, CallbackInfo ci) {
        VoidscapeUndeadInfusion.onInfuserTickHead(level, pos, be);
    }

    @Redirect(
            method = "tick",
            at = @At(value = "INVOKE", target = "Ljava/util/concurrent/atomic/AtomicBoolean;get()Z"),
            require = 1,
            allow = 1)
    private static boolean dimblend$remoteCountsAsProcess(AtomicBoolean process) {
        return VoidscapeUndeadInfusion.mergeProcessResult(process);
    }

    /** 构造器里 {@code new FluidTank(10000, ...)} 的容量实参（offset 25，全类唯一一处 10000）：10000 → 1000。 */
    @ModifyConstant(
            method = "<init>(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)V",
            constant = @Constant(intValue = 10000),
            remap = false,
            require = 1,
            allow = 1)
    private int dimblend$shrinkFluidTankCapacity(int original) {
        return VoidscapeTankRules.SHRUNK_CAPACITY_MB;
    }

    /** 旧存档里超过 1000 mB 的存量在 {@code readFromNBT} 之后抽掉，避免超容 {@code fill} 返回负数。 */
    @Inject(
            method = "loadAdditional(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/HolderLookup$Provider;)V",
            at = @At("TAIL"),
            remap = false,
            require = 1,
            allow = 1)
    private void dimblend$clampLoadedFluid(CompoundTag tag, HolderLookup.Provider registries, CallbackInfo ci) {
        VoidscapeTankRules.clampLoadedFluid(this);
    }
}
