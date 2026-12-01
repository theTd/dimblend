package dimblend.experience.mixin.compat.coldsweat;

import com.momosoftworks.coldsweat.common.blockentity.HearthBlockEntity;
import dimblend.experience.compat.coldsweat.SableHearthOccupancy;
import dimblend.experience.compat.coldsweat.SableHearthOccupancy.LocationState;
import dimblend.experience.compat.coldsweat.SableHearthRules;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = HearthBlockEntity.class, remap = false)
public abstract class HearthSablePlayerGateMixin {
    @Unique
    private boolean dimblend$sableOccupancyInitialized;

    @Unique
    private boolean dimblend$sablePreviouslyOccupied;

    @Inject(method = "tick(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;)V",
            at = @At("HEAD"), require = 1, allow = 1)
    private void dimblend$recheckSableOccupancy(Level level, BlockPos pos, CallbackInfo ci) {
        if (!(level instanceof ServerLevel serverLevel) || !HearthBlockEntity.class.equals(getClass())) {
            return;
        }
        HearthBlockEntity hearth = (HearthBlockEntity) (Object) this;
        // The first tick calls init(), which already checks input after discovering the smokestack.
        if (hearth.ticksExisted == 0) {
            return;
        }
        LocationState state = SableHearthOccupancy.inspect(serverLevel, pos);
        if (state == LocationState.NOT_ON_SABLE) {
            dimblend$sableOccupancyInitialized = false;
            return;
        }

        boolean occupied = state == LocationState.ON_SABLE_OCCUPIED;
        boolean signalActive = hearth.isHeatingOn() || hearth.isCoolingOn();
        boolean burning = hearth.isUsingHotFuel() || hearth.isUsingColdFuel();
        boolean recheck = SableHearthRules.shouldRecheckInputSignal(
                dimblend$sableOccupancyInitialized, dimblend$sablePreviouslyOccupied, occupied, signalActive || burning);
        dimblend$sableOccupancyInitialized = true;
        dimblend$sablePreviouslyOccupied = occupied;

        if (recheck) {
            hearth.checkInputSignal();
            if (!occupied && !signalActive && burning) {
                // Cold Sweat's signal sync only sends an update when the redstone flags change.
                hearth.updateFuelState();
            }
        }
    }

    @Inject(method = "hasHeatingSignal()Z", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$gateHeatingSignal(CallbackInfoReturnable<Boolean> cir) {
        if (dimblend$isEmptySableHearth()) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "hasCoolingSignal()Z", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$gateCoolingSignal(CallbackInfoReturnable<Boolean> cir) {
        if (dimblend$isEmptySableHearth()) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "isSmartEnabled()Z", at = @At("RETURN"), cancellable = true, require = 1, allow = 1)
    private void dimblend$pauseSmartHeatingAndCooling(CallbackInfoReturnable<Boolean> cir) {
        // Smart mode can start burning without redstone and bypasses checkInputSignal().
        if (cir.getReturnValueZ() && dimblend$isEmptySableHearth()) {
            cir.setReturnValue(false);
        }
    }

    @Unique
    private boolean dimblend$isEmptySableHearth() {
        if (!HearthBlockEntity.class.equals(getClass())) {
            return false;
        }
        HearthBlockEntity hearth = (HearthBlockEntity) (Object) this;
        return hearth.getLevel() instanceof ServerLevel level
                && !SableHearthOccupancy.allowsRedstoneSignal(level, hearth.getBlockPos());
    }
}
