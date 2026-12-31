package dimblend.experience.mixin.compat.cca;

import com.mrh0.createaddition.blocks.alternator.AlternatorBlockEntity;
import com.mrh0.createaddition.energy.InternalEnergyStorage;
import dimblend.experience.Config;
import dimblend.experience.compat.cca.AlternatorExtractOnlyEnergyStorage;
import net.minecraft.core.Direction;
import net.neoforged.neoforge.energy.IEnergyStorage;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * D9 交流发电机内部储能上限（2026-11-11 用户需求：500K FE）与严格只输出防外部充能保护（2026-12-31）：
 *
 * <p>构造返回后：① 将对外暴露的 {@code capability} 替换为 {@link AlternatorExtractOnlyEnergyStorage}
 * （同时拦截 {@code getEnergyStorage} 与 {@code isEnergyInput}），确保任何外部模组/线缆/接线器都无法向交流发电机
 * 注入电力（含强转 {@code InternalEnergyStorage} 绕过的防御），交流发电机只能通过转速自行产生并存储；
 * ② 将内部 {@code energy} 容量抬到 {@code alternatorCapacityFe}（默认 500000）。</p>
 */
@Mixin(AlternatorBlockEntity.class)
public abstract class AlternatorCapacityMixin {

    @Shadow(remap = false)
    @Final
    private InternalEnergyStorage energy;

    @Shadow(remap = false)
    @Final
    @Mutable
    private IEnergyStorage capability;

    /** 构造返回后：封死外部电力输入（只输出包装）并抬高内部储电上限。 */
    @Inject(
            method = "<init>(Lnet/minecraft/world/level/block/entity/BlockEntityType;"
                    + "Lnet/minecraft/core/BlockPos;"
                    + "Lnet/minecraft/world/level/block/state/BlockState;)V",
            at = @At("RETURN"),
            require = 1,
            allow = 1)
    private void dimblend$applyConfiguredCapacityAndExtractOnlyCap(CallbackInfo ci) {
        this.capability = new AlternatorExtractOnlyEnergyStorage(this.energy);
        if (!Config.isLoaded()) {
            return;
        }
        this.energy.setCapacity(Config.ALTERNATOR_CAPACITY_FE.get());
    }

    /** 经 IEnergyProvider#getEnergyStorage 查询时同样返回严格只输出包装，防止外部绕过 capability 注入电力。 */
    @Inject(
            method = "getEnergyStorage(Lnet/minecraft/core/Direction;)Lnet/neoforged/neoforge/energy/IEnergyStorage;",
            at = @At("HEAD"),
            cancellable = true,
            remap = false,
            require = 1,
            allow = 1)
    private void dimblend$exposeExtractOnlyEnergyStorage(
            @Nullable Direction direction, CallbackInfoReturnable<IEnergyStorage> cir) {
        cir.setReturnValue(this.capability);
    }

    /** 明确声明交流发电机任何面都不接受外部电力输入。 */
    @Inject(
            method = "isEnergyInput(Lnet/minecraft/core/Direction;)Z",
            at = @At("HEAD"),
            cancellable = true,
            remap = false,
            require = 1,
            allow = 1)
    private void dimblend$rejectExternalEnergyInput(
            @Nullable Direction side, CallbackInfoReturnable<Boolean> cir) {
        cir.setReturnValue(false);
    }

    /** 读档只回填存量，这里把存量钳到容量（配置下调后的存量兼容）。 */
    @Inject(
            method = "read(Lnet/minecraft/nbt/CompoundTag;"
                    + "Lnet/minecraft/core/HolderLookup$Provider;Z)V",
            at = @At("TAIL"),
            require = 1,
            allow = 1)
    private void dimblend$clampStoredEnergyToCapacity(CallbackInfo ci) {
        if (!Config.isLoaded()) {
            return;
        }
        int capacity = Config.ALTERNATOR_CAPACITY_FE.get();
        int stored = this.energy.getEnergyStored();
        if (stored > capacity) {
            this.energy.setEnergy(capacity);
        }
    }
}
