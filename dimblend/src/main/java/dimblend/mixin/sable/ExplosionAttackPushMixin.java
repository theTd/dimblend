package dimblend.mixin.sable;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dimblend.compat.SableAttackPushCapRules;
import net.minecraft.world.level.Explosion;
import org.spongepowered.asm.mixin.Mixin;

/**
 * Opens an attack-push scope around {@code Explosion#explode}. Sable's explosion mixin
 * applies {@code RigidBodyHandle#applyImpulseAtPoint} from its block-explosion hook inside
 * this method, so the scope makes those pushes obey the 1 m/s attack cap.
 */
@Mixin(Explosion.class)
public abstract class ExplosionAttackPushMixin {
    @WrapMethod(method = "explode", require = 1, allow = 1)
    private void dimblend$attackPushScope(Operation<Void> original) {
        SableAttackPushCapRules.runInAttackScope(() -> original.call());
    }
}
