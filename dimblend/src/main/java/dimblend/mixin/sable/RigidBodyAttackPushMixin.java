package dimblend.mixin.sable;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.ryanhcode.sable.api.physics.PhysicsPipeline;
import dev.ryanhcode.sable.api.physics.PhysicsPipelineBody;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dimblend.compat.SableAttackPushCap;
import dimblend.compat.SableAttackPushCapRules;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Caps attack-induced pushes that enter through Sable's public body handle:
 *
 * <ul>
 *   <li>arrow hits and Sable explosions call {@code applyImpulseAtPoint} (two overloads);</li>
 *   <li>{@code tacz_aero_compat}'s explosive-round kick calls
 *       {@code addLinearAndAngularVelocity}.</li>
 * </ul>
 *
 * <p>Clamping only applies inside an active attack scope established by the arrow,
 * explosion and TACZ mixins. Normal driving (Simurail bogeys, warp gate motion, physics
 * constraints) therefore keeps its existing velocity behaviour.
 */
@Mixin(RigidBodyHandle.class)
public abstract class RigidBodyAttackPushMixin {
    @WrapOperation(
            method = "applyImpulseAtPoint(Lorg/joml/Vector3dc;Lorg/joml/Vector3dc;)V",
            at = @At(
                    value = "INVOKE",
                    target = "Ldev/ryanhcode/sable/api/physics/PhysicsPipeline;"
                            + "applyImpulse(Ldev/ryanhcode/sable/api/physics/PhysicsPipelineBody;"
                            + "Lorg/joml/Vector3dc;Lorg/joml/Vector3dc;)V"
            ),
            require = 1,
            allow = 1
    )
    private void dimblend$capJomlImpulseAtPoint(
            PhysicsPipeline pipeline,
            PhysicsPipelineBody body,
            Vector3dc point,
            Vector3dc impulse,
            Operation<Void> original
    ) {
        if (!SableAttackPushCapRules.attackScopeActive() || !SableAttackPushCap.canCap(body)) {
            original.call(pipeline, body, point, impulse);
            return;
        }
        Vector3d pre = SableAttackPushCap.snapshotVelocity(pipeline, body);
        original.call(pipeline, body, point, impulse);
        Vector3d post = SableAttackPushCap.snapshotVelocity(pipeline, body);
        SableAttackPushCap.applyClampDelta(pipeline, body, pre, post);
    }

    @WrapOperation(
            method = "applyImpulseAtPoint(Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;)V",
            at = @At(
                    value = "INVOKE",
                    target = "Ldev/ryanhcode/sable/api/physics/PhysicsPipeline;"
                            + "applyImpulse(Ldev/ryanhcode/sable/api/physics/PhysicsPipelineBody;"
                            + "Lorg/joml/Vector3dc;Lorg/joml/Vector3dc;)V"
            ),
            require = 1,
            allow = 1
    )
    private void dimblend$capVec3ImpulseAtPoint(
            PhysicsPipeline pipeline,
            PhysicsPipelineBody body,
            Vector3dc point,
            Vector3dc impulse,
            Operation<Void> original
    ) {
        if (!SableAttackPushCapRules.attackScopeActive() || !SableAttackPushCap.canCap(body)) {
            original.call(pipeline, body, point, impulse);
            return;
        }
        Vector3d pre = SableAttackPushCap.snapshotVelocity(pipeline, body);
        original.call(pipeline, body, point, impulse);
        Vector3d post = SableAttackPushCap.snapshotVelocity(pipeline, body);
        SableAttackPushCap.applyClampDelta(pipeline, body, pre, post);
    }

    @WrapOperation(
            method = "addLinearAndAngularVelocity(Lorg/joml/Vector3dc;Lorg/joml/Vector3dc;)V",
            at = @At(
                    value = "INVOKE",
                    target = "Ldev/ryanhcode/sable/api/physics/PhysicsPipeline;"
                            + "addLinearAndAngularVelocity(Ldev/ryanhcode/sable/api/physics/PhysicsPipelineBody;"
                            + "Lorg/joml/Vector3dc;Lorg/joml/Vector3dc;)V"
            ),
            require = 1,
            allow = 1
    )
    private void dimblend$capAddedVelocity(
            PhysicsPipeline pipeline,
            PhysicsPipelineBody body,
            Vector3dc linear,
            Vector3dc angular,
            Operation<Void> original
    ) {
        if (!SableAttackPushCapRules.attackScopeActive() || !SableAttackPushCap.canCap(body)) {
            original.call(pipeline, body, linear, angular);
            return;
        }
        Vector3d pre = SableAttackPushCap.snapshotVelocity(pipeline, body);
        original.call(pipeline, body, linear, angular);
        Vector3d post = SableAttackPushCap.snapshotVelocity(pipeline, body);
        SableAttackPushCap.applyClampDelta(pipeline, body, pre, post);
    }
}
