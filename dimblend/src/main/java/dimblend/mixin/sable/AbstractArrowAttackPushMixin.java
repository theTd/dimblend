package dimblend.mixin.sable;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dimblend.compat.SableAttackPushCapRules;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;

/**
 * Opens an attack-push scope around arrow block impacts. Sable's own
 * {@code AbstractArrowMixin} redirects {@code setDeltaMovement} inside
 * {@code onHitBlock} to {@code RigidBodyHandle#applyImpulseAtPoint}; wrapping the vanilla
 * method covers that redirect without touching Sable's mixin class.
 */
@Mixin(AbstractArrow.class)
public abstract class AbstractArrowAttackPushMixin {
    @WrapMethod(method = "onHitBlock", require = 1, allow = 1)
    private void dimblend$attackPushScope(BlockHitResult result, Operation<Void> original) {
        SableAttackPushCapRules.runInAttackScope(() -> original.call(result));
    }
}
