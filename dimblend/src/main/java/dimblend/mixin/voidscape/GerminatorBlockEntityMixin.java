package dimblend.mixin.voidscape;

import dimblend.compat.VoidscapeBand;
import dimblend.compat.VoidscapeGerminator;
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
 * Voidscape 催熟机整段接管：{@code GerminatorBlockEntity.tick} 的 HEAD 直接 cancel，
 * 换成 {@link VoidscapeGerminator} 的 9x9x9 强制随机刻。
 *
 * <p><b>为什么是 HEAD + cancel 而不是 {@code @WrapMethod}。</b>原版 tick 的三段
 * （随机挑 6 个空位 → 虚空果分支 / 骨粉分支 → 推进成就）在改造里<b>一段都不保留</b>：
 * 采样上限、{@code above().isAir()} 过滤、{@code isInVoidDimension} 分流全部作废。
 * HEAD 注入带 {@code require = 1, allow = 1}，目标方法签名（static tick(Level, BlockPos,
 * BlockState, BlockEntity)）一旦变动就是启动期硬失败，不会静默退化成原版行为。</p>
 *
 * <p><b>为什么还保留 {@link VoidscapeBand#run}。</b>注入点所在的 lane 语义不变：在
 * {@code dimblend:rotating} 的虚空带里，被催熟的方块自己的随机刻仍要看到
 * {@code LevelUtil.isInVoidDimension} 为真（{@code LevelUtilMixin} 按这个线程栈上下文
 * 回答），否则同一条带里的虚空植物会在随机刻里判成「不在虚空」。</p>
 *
 * <p>目标类在 {@code localRuntime} 里，编译期不可见，故用 {@code targets} 字符串 +
 * {@code remap = false}；所有字段访问都在 {@code dimblend.compat} 里走反射句柄
 * （static 方法里拿不到 {@code @Shadow} 实例字段）。</p>
 */
@Mixin(targets = "tamaized.voidscape.block.entity.GerminatorBlockEntity", remap = false)
public abstract class GerminatorBlockEntityMixin {

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private static void dimblend$reworkGerminator(
            Level level,
            BlockPos blockPos,
            BlockState blockState,
            BlockEntity be,
            CallbackInfo ci
    ) {
        ci.cancel();
        VoidscapeBand.run(level, blockPos, () -> VoidscapeGerminator.tick(level, blockPos, be));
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
