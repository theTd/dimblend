package dimblend.mixin.sable;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dimblend.coop.TrainRelogRecovery;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;

/**
 * Keeps the login point away from Sable's own hook in the same method. Wraps the whole method
 * rather than its head and return, so the tag is also restored when loading throws.
 */
@Mixin(Entity.class)
public abstract class EntityLoginPointMixin {
    @WrapMethod(method = "load(Lnet/minecraft/nbt/CompoundTag;)V", require = 1, allow = 1)
    private void dimblend$hideLoginPoint(CompoundTag tag, Operation<Void> original) {
        if ((Object) this instanceof ServerPlayer player) {
            TrainRelogRecovery.loadPlayer(player, tag, () -> original.call(tag));
        } else {
            original.call(tag);
        }
    }
}
