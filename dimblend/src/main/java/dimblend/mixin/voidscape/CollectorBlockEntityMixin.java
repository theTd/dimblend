package dimblend.mixin.voidscape;

import dimblend.compat.VoidscapeCollectorCopy;
import dimblend.compat.VoidscapeTankRules;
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
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Voidscape 虚空复制器（{@code voidscape:machine_collector}）：{@code tick} 继续由
 * {@link VoidscapeCollectorCopy} 接管；储罐容量 10000 mB → 1000 mB；旧存档读档后把超容存量夹回 1000 mB。
 *
 * <p>目标类在 {@code localRuntime} 里、编译期不可见，故用 {@code targets} 字符串 +
 * {@code remap = false}。构造器签名与常量面已按 {@code Voidscape-1.21.1-1.9.588.jar} 的
 * {@code javap -p -c} 核实：{@code <init>(BlockPos, BlockState)V}，全类唯一一处
 * {@code sipush 10000} 在其 offset 25；{@code loadAdditional(CompoundTag, HolderLookup$Provider)V}
 * 是本类自己声明的重写方法（offset 31 返回）。</p>
 */
@Mixin(targets = "tamaized.voidscape.block.entity.CollectorBlockEntity", remap = false)
public abstract class CollectorBlockEntityMixin {

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private static void dimblend$copyBelow(
            Level level, BlockPos pos, BlockState state, BlockEntity be, CallbackInfo ci) {
        VoidscapeCollectorCopy.tick(level, pos, be);
        ci.cancel();
    }

    /** 构造器里 {@code new FluidTank(10000, ...)} 的容量实参：10000 → 1000。 */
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
