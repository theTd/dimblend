package dimblend.experience.mixin.compat.firefighting;

import java.util.concurrent.ThreadLocalRandom;

import com.simibubi.create.content.fluids.FluidTransportBehaviour;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import dimblend.experience.compat.firefighting.PipePressureEpochAccess;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 给 Create 的管道行为加一个单调递增的压力纪元：
 * {@code wipePressure()} 每次调用都让纪元加一，并随管道自身的存档 NBT 持久化。
 * 虚空抽水机据此判断自己加进去的那一份压力是否已被 Create 整网清掉；
 * 若纪元已经变化，释放时直接跳过减法，绝不误伤新压力源。
 */
@Mixin(value = FluidTransportBehaviour.class, remap = false)
public abstract class FluidTransportPressureEpochMixin implements PipePressureEpochAccess {

    @Unique
    private long dimblend$pressureEpoch = dimblend$nextEpoch(0L);

    @Unique
    private static long dimblend$nextEpoch(long previous) {
        long next;
        do {
            next = ThreadLocalRandom.current().nextLong();
        } while (next == 0L || next == previous);
        return next;
    }

    @Override
    public long dimblend$pressureEpoch() {
        return this.dimblend$pressureEpoch;
    }

    @Inject(method = "wipePressure()V", at = @At("HEAD"), require = 1, allow = 1)
    private void dimblend$bumpPressureEpoch(CallbackInfo ci) {
        this.dimblend$pressureEpoch = dimblend$nextEpoch(this.dimblend$pressureEpoch);
        BlockEntityBehaviour self = (BlockEntityBehaviour) (Object) this;
        if (self.blockEntity != null && self.blockEntity.getLevel() != null
                && !self.blockEntity.getLevel().isClientSide) {
            self.blockEntity.setChanged();
        }
    }

    @Inject(method = "write(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/HolderLookup$Provider;Z)V",
            at = @At("HEAD"), require = 1, allow = 1)
    private void dimblend$writePressureEpoch(CompoundTag tag, HolderLookup.Provider registries,
            boolean clientPacket, CallbackInfo ci) {
        if (!clientPacket) {
            tag.putLong("DimBlendPressureEpoch", this.dimblend$pressureEpoch);
        }
    }

    @Inject(method = "read(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/HolderLookup$Provider;Z)V",
            at = @At("HEAD"), require = 1, allow = 1)
    private void dimblend$readPressureEpoch(CompoundTag tag, HolderLookup.Provider registries,
            boolean clientPacket, CallbackInfo ci) {
        if (clientPacket) {
            return;
        }
        if (tag.contains("DimBlendPressureEpoch", Tag.TAG_LONG)) {
            long saved = tag.getLong("DimBlendPressureEpoch");
            if (saved != 0L) {
                this.dimblend$pressureEpoch = saved;
                return;
            }
        }
        this.dimblend$pressureEpoch = dimblend$nextEpoch(0L);
    }
}
