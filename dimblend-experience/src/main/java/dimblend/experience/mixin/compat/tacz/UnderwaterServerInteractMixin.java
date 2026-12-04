package dimblend.experience.mixin.compat.tacz;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

import dimblend.experience.compat.tacz.UnderwaterGunHands;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;

/**
 * 服务端实体交互的空手视图。
 *
 * <p>只包 {@code ServerboundInteractPacket#dispatch} 这一处：它位于合法性、距离与
 * game-mode 检查之后，是同一个包内所有分支（常规/At/武器）唯一的派发点。</p>
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class UnderwaterServerInteractMixin {

    @Shadow
    public ServerPlayer player;

    @WrapOperation(
            method = "handleInteract(Lnet/minecraft/network/protocol/game/ServerboundInteractPacket;)V",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/network/protocol/game/ServerboundInteractPacket;"
                            + "dispatch(Lnet/minecraft/network/protocol/game/ServerboundInteractPacket$Handler;)V"),
            require = 1,
            allow = 1)
    private void dimblend$dispatchWithEmptyHands(ServerboundInteractPacket packet,
            ServerboundInteractPacket.Handler handler, Operation<Void> original) {
        UnderwaterGunHands.Scope scope = UnderwaterGunHands.enter(this.player);
        try {
            original.call(packet, handler);
        } finally {
            UnderwaterGunHands.exit(scope);
        }
    }
}
