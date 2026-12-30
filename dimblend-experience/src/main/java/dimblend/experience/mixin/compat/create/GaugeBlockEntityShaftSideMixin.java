package dimblend.experience.mixin.compat.create;

import com.simibubi.create.content.kinetics.gauge.GaugeBlockEntity;
import dimblend.experience.compat.create.GaugeHalfShaftHelper;
import dimblend.experience.compat.create.GaugeShaftSideAccess;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 为 {@link GaugeBlockEntity} 持久化并同步单端半轴朝向（{@code DimBlendShaftNegative}）。
 */
@Mixin(value = GaugeBlockEntity.class, remap = false)
public abstract class GaugeBlockEntityShaftSideMixin implements GaugeShaftSideAccess {

    @Unique
    private boolean dimblend$shaftNegative;

    @Unique
    private boolean dimblend$shaftSideResolved;

    @Override
    public boolean dimblend$isShaftNegative() {
        return dimblend$shaftNegative;
    }

    @Override
    public void dimblend$setShaftNegative(boolean negative) {
        dimblend$shaftNegative = negative;
    }

    @Override
    public boolean dimblend$isShaftSideResolved() {
        return dimblend$shaftSideResolved;
    }

    @Override
    public void dimblend$setShaftSideResolved(boolean resolved) {
        dimblend$shaftSideResolved = resolved;
    }

    @Inject(method = "write(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/HolderLookup$Provider;Z)V",
            at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$writeShaftSide(
            CompoundTag compound, HolderLookup.Provider registries, boolean clientPacket, CallbackInfo ci) {
        compound.putBoolean("DimBlendShaftNegative", dimblend$shaftNegative);
        compound.putBoolean("DimBlendShaftResolved", dimblend$shaftSideResolved);
    }

    @Inject(method = "read(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/HolderLookup$Provider;Z)V",
            at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$readShaftSide(
            CompoundTag compound, HolderLookup.Provider registries, boolean clientPacket, CallbackInfo ci) {
        if (compound.contains("DimBlendShaftNegative")) {
            dimblend$shaftNegative = compound.getBoolean("DimBlendShaftNegative");
        }
        if (compound.contains("DimBlendShaftResolved")) {
            dimblend$shaftSideResolved = compound.getBoolean("DimBlendShaftResolved");
        }
    }

    @Inject(method = "tick()V", at = @At("HEAD"), require = 1, allow = 1)
    private void dimblend$resolveShaftSideOnFirstTick(CallbackInfo ci) {
        if (!dimblend$shaftSideResolved) {
            GaugeHalfShaftHelper.ensureResolvedOnTick((GaugeBlockEntity) (Object) this);
        }
    }
}
