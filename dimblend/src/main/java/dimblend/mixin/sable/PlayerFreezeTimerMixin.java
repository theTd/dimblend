package dimblend.mixin.sable;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import java.util.UUID;
import net.minecraft.world.entity.player.Player;
import org.joml.Vector3dc;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Gives every freeze its own 160 ticks, on both sides. Sable never resets the counter, so after
 * one freeze ran out, the next one on the same player object ended on its first tick: a player
 * warped from a lost train to a bed on another train fell before that train had loaded.
 *
 * <p>Both methods are merged into {@code Player} by Sable's {@code player_freezing.PlayerMixin}
 * (default priority 1000), hence the higher priority. Its counter cannot be shadowed, because
 * shadows are resolved before other mixins are merged; its one read is intercepted instead.</p>
 */
@Mixin(value = Player.class, priority = 1100)
public abstract class PlayerFreezeTimerMixin {
    @Unique
    private boolean dimblend$freezeChanged;

    @Inject(method = "sable$freezeTo(Ljava/util/UUID;Lorg/joml/Vector3dc;)V", at = @At("HEAD"),
            require = 1, allow = 1)
    private void dimblend$restartTimer(UUID subLevelId, Vector3dc anchor, CallbackInfo ci) {
        this.dimblend$freezeChanged = true;
    }

    @ModifyExpressionValue(method = "sable$tickStopFreezing()V",
            at = @At(value = "FIELD", target = "Lnet/minecraft/world/entity/player/Player;sable$frozenTicks:I",
                    opcode = Opcodes.GETFIELD),
            require = 1, allow = 1)
    private int dimblend$countFromZero(int frozenTicks) {
        if (!this.dimblend$freezeChanged) {
            return frozenTicks;
        }
        this.dimblend$freezeChanged = false;
        return 0;
    }
}
