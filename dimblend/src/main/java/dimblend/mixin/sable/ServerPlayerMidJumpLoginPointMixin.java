package dimblend.mixin.sable;

import dimblend.coop.TrainRelogRecovery;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Complements Sable's hook at the same place. Order does not matter: Sable writes a login point
 * only for a tracked player, this one only when there is none, and both use the player's UUID.
 */
@Mixin(ServerPlayer.class)
public abstract class ServerPlayerMidJumpLoginPointMixin {
    @Inject(method = "addAdditionalSaveData(Lnet/minecraft/nbt/CompoundTag;)V", at = @At("TAIL"),
            require = 1, allow = 1)
    private void dimblend$saveMidJumpLoginPoint(CompoundTag tag, CallbackInfo ci) {
        TrainRelogRecovery.onPlayerSaved((ServerPlayer) (Object) this, tag);
    }
}
