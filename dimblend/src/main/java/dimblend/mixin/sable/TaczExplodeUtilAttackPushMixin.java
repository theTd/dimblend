package dimblend.mixin.sable;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dimblend.compat.SableAttackPushCapRules;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;

/**
 * Opens an attack-push scope around TACZ's {@code ExplodeUtil#createExplosion(e, e, f, f,
 * z, z, vec)}. {@code tacz_aero_compat} injects its explosive-round kick at the head of
 * this method and calls {@code RigidBodyHandle#addLinearAndAngularVelocity}; wrapping the
 * whole merged method in a scope makes that kick obey the same attack cap. Gated in
 * {@code SableMixinPlugin} on the TACZ class being present.
 */
@Mixin(targets = "com.tacz.guns.util.ExplodeUtil", remap = false)
public abstract class TaczExplodeUtilAttackPushMixin {
    @WrapMethod(
            method = "createExplosion(Lnet/minecraft/world/entity/Entity;"
                    + "Lnet/minecraft/world/entity/Entity;FFZZLnet/minecraft/world/phys/Vec3;)V",
            require = 1,
            allow = 1
    )
    private static void dimblend$attackPushScope(
            Entity source,
            Entity exploder,
            float radius,
            float damage,
            boolean destroyBlocks,
            boolean fire,
            Vec3 position,
            Operation<Void> original
    ) {
        SableAttackPushCapRules.runInAttackScope(
                () -> original.call(source, exploder, radius, damage, destroyBlocks, fire, position));
    }
}
