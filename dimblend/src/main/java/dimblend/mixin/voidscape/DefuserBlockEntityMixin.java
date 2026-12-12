package dimblend.mixin.voidscape;

import dimblend.compat.voidscape.VoidscapeGlobalDefuser;
import java.util.List;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Defuser: keep the 32-block mob scan, add every online player on the server.
 *
 * <p>The single {@code Level#getEntities(null, new AABB(pos).inflate(32.0))} call inside
 * {@code DefuserBlockEntity#tick} is the mod's whole defuse pass — it is the only place where
 * {@code Insanity#decrementInfusion}, the {@code DEFUSER_TRIGGER} advancement and the particle queue
 * run. Redirecting that one call instead of re-implementing the loop keeps the mod's per-tick
 * decrement rate, advancement and particle byte-for-byte, and it keeps {@code processTick} /
 * fluid drain working because the mod's own {@code AtomicBoolean} still sees a hit when a remote
 * player was defused. Non-player entities are exactly the mod's 32-block list.
 */
@Mixin(targets = "tamaized.voidscape.block.entity.DefuserBlockEntity", remap = false)
public abstract class DefuserBlockEntityMixin {

    @Redirect(
            method = "tick",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/Level;getEntities(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;)Ljava/util/List;"),
            require = 1,
            allow = 1)
    private static List<Entity> dimblend$defuseAllOnlinePlayers(Level level, Entity except, AABB area) {
        return VoidscapeGlobalDefuser.withAllOnlinePlayers(level, level.getEntities(except, area));
    }
}
