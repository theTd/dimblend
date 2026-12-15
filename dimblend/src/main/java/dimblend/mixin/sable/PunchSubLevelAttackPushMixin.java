package dimblend.mixin.sable;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.ryanhcode.sable.api.physics.PhysicsPipeline;
import dev.ryanhcode.sable.api.physics.PhysicsPipelineBody;
import dev.ryanhcode.sable.network.packets.tcp.ServerboundPunchSubLevelPacket;
import dimblend.compat.SableAttackPushCap;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Caps the three direct {@code PhysicsPipeline#applyImpulse} calls made by a Sable
 * punch/tool hit (standing sub-level, hit+standing, hit sub-level).
 */
@Mixin(ServerboundPunchSubLevelPacket.class)
public abstract class PunchSubLevelAttackPushMixin {
    @WrapOperation(
            method = "handle",
            at = @At(
                    value = "INVOKE",
                    target = "Ldev/ryanhcode/sable/api/physics/PhysicsPipeline;"
                            + "applyImpulse(Ldev/ryanhcode/sable/api/physics/PhysicsPipelineBody;"
                            + "Lorg/joml/Vector3dc;Lorg/joml/Vector3dc;)V"
            ),
            require = 3,
            allow = 3
    )
    private void dimblend$capPunchImpulse(
            PhysicsPipeline pipeline,
            PhysicsPipelineBody body,
            Vector3dc point,
            Vector3dc impulse,
            Operation<Void> original
    ) {
        if (!SableAttackPushCap.canCap(body)) {
            original.call(pipeline, body, point, impulse);
            return;
        }
        Vector3d pre = SableAttackPushCap.snapshotVelocity(pipeline, body);
        original.call(pipeline, body, point, impulse);
        Vector3d post = SableAttackPushCap.snapshotVelocity(pipeline, body);
        SableAttackPushCap.applyClampDelta(pipeline, body, pre, post);
    }
}
