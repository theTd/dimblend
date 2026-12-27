package dimblend.experience.mixin.compat.create;

import com.simibubi.create.content.fluids.tank.FluidTankBlockEntity;
import dimblend.experience.compat.create.PlatinumFluidTankBoilerRules;
import net.minecraft.nbt.CompoundTag;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = FluidTankBlockEntity.class, remap = false)
public abstract class PlatinumTankBoilerMixin {
    @Shadow
    private void refreshCapability() {
        throw new AssertionError();
    }

    // 旧档及同步包只忽略锅炉子标签，保留库存和多方块信息。原 read 会排队刷新各成员的能力。
    @ModifyArg(method = "read", at = @At(value = "INVOKE",
            target = "Lcom/simibubi/create/content/fluids/tank/BoilerData;read(Lnet/minecraft/nbt/CompoundTag;I)V"),
            index = 0, require = 1, allow = 1)
    private CompoundTag dimblend$ignorePlatinumBoilerData(CompoundTag boiler) {
        var tank = (FluidTankBlockEntity) (Object) this;
        return PlatinumFluidTankBoilerRules.isPlatinum(tank.getBlockState()) ? new CompoundTag() : boiler;
    }

    @Inject(method = "updateBoilerState()V", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$disablePlatinumBoiler(CallbackInfo ci) {
        var tank = (FluidTankBlockEntity) (Object) this;
        if (!PlatinumFluidTankBoilerRules.isPlatinum(tank.getBlockState())) {
            return;
        }
        if (tank.boiler.isActive()) {
            tank.boiler.clear();
            // Create 6.0.10 的 clear() 只清 attachedEngines，汽笛也能独立激活锅炉。
            tank.boiler.attachedWhistles = 0;
            tank.boiler.needsHeatLevelUpdate = false;
            refreshCapability();
            tank.notifyUpdate();
        }
        ci.cancel();
    }
}
