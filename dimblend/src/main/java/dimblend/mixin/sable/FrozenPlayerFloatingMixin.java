package dimblend.mixin.sable;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.ryanhcode.sable.mixinterface.player_freezing.PlayerFreezeExtension;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * A player waiting for a train to load is not flying. Their last packet before the freeze reports
 * them in the air where the train will be, and a frozen client sends no other, so a server
 * without {@code allow-flight} kicked them after 80 ticks, half way through Sable's wait.
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class FrozenPlayerFloatingMixin {
    @Shadow
    public ServerPlayer player;

    @ModifyExpressionValue(method = "tick()V",
            at = @At(value = "FIELD",
                    target = "Lnet/minecraft/server/network/ServerGamePacketListenerImpl;clientIsFloating:Z",
                    opcode = Opcodes.GETFIELD),
            require = 1, allow = 1)
    private boolean dimblend$frozenIsNotFloating(boolean floating) {
        return floating && ((PlayerFreezeExtension) this.player).sable$getFrozenToSubLevel() == null;
    }
}
