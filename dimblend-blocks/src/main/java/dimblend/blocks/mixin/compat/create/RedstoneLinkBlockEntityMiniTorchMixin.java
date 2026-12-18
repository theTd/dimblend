package dimblend.blocks.mixin.compat.create;

import com.simibubi.create.content.redstone.link.RedstoneLinkBlockEntity;
import dimblend.blocks.compat.create.redstonelink.MiniTorchCarrier;
import dimblend.blocks.compat.create.redstonelink.RedstoneLinkNotGateRules;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Persists the mini-torch flag on Create's {@code RedstoneLinkBlockEntity} (the NBT key is always read and
 * written, regardless of {@code clientPacket}, so client packets, contraptions, blueprints and Sable
 * sublevels all keep the torch state).
 */
@Mixin(value = RedstoneLinkBlockEntity.class, remap = false)
public abstract class RedstoneLinkBlockEntityMiniTorchMixin implements MiniTorchCarrier {

    @Unique
    private boolean dimblend$miniTorch;

    @Inject(method = "write(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/HolderLookup$Provider;Z)V",
            at = @At("TAIL"), require = 1, allow = 1, remap = false)
    private void dimblend$writeMiniTorch(CompoundTag compound, HolderLookup.Provider registries,
            boolean clientPacket, CallbackInfo ci) {
        compound.putBoolean(RedstoneLinkNotGateRules.MINI_TORCH_NBT_KEY, this.dimblend$miniTorch);
    }

    @Inject(method = "read(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/HolderLookup$Provider;Z)V",
            at = @At("TAIL"), require = 1, allow = 1, remap = false)
    private void dimblend$readMiniTorch(CompoundTag compound, HolderLookup.Provider registries,
            boolean clientPacket, CallbackInfo ci) {
        this.dimblend$miniTorch = compound.getBoolean(RedstoneLinkNotGateRules.MINI_TORCH_NBT_KEY);
    }

    @Override
    public boolean dimblend$hasMiniTorch() {
        return this.dimblend$miniTorch;
    }

    @Override
    public void dimblend$setMiniTorch(boolean value) {
        this.dimblend$miniTorch = value;
        RedstoneLinkBlockEntity self = (RedstoneLinkBlockEntity) (Object) this;
        self.setChanged();
        self.sendData();
    }
}
