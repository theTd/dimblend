package dimblend.mixin.sable;

import com.llamalad7.mixinextras.sugar.Local;
import dimblend.coop.TrainRelogRecovery;
import java.util.Optional;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** First point of a login where the player holds the dimension they were saved in. */
@Mixin(PlayerList.class)
public abstract class PlayerListLoginPointMixin {
    @Inject(
            method = "placeNewPlayer(Lnet/minecraft/network/Connection;Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/server/network/CommonListenerCookie;)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/server/level/ServerPlayer;setServerLevel(Lnet/minecraft/server/level/ServerLevel;)V",
                    shift = At.Shift.AFTER),
            require = 1, allow = 1)
    private void dimblend$restoreLoginPoint(Connection connection, ServerPlayer player, CommonListenerCookie cookie,
                                            CallbackInfo ci, @Local(ordinal = 0) Optional<CompoundTag> savedPlayer) {
        TrainRelogRecovery.onLevelAssigned(player, savedPlayer);
    }
}
