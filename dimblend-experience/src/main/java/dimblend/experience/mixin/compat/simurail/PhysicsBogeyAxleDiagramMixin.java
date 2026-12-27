package dimblend.experience.mixin.compat.simurail;

import com.crystaelix.simurail.api.math.Frame3d;
import com.crystaelix.simurail.content.bogey.PhysicsBogeyAxle;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dimblend.experience.compat.simurail.BogeyDiagramForceMath;
import dimblend.experience.compat.simurail.TrainForceGroups;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** Sample only the body impulse. Simurail reuses and negates the accumulator for the other body. */
@Mixin(value = PhysicsBogeyAxle.class, remap = false)
public abstract class PhysicsBogeyAxleDiagramMixin {
    @Shadow @Final private Frame3d bogeyTrackFrame;
    @Shadow @Final private Frame3d globalTrackFrame;
    @Shadow @Final private Frame3d bogeyAxleFrame;
    @Shadow @Final private Frame3d globalAxleFrame;
    @Shadow private double speed;

    // ecd2dd3: driveForce is live at fma (291 / 660), out of scope by the rigid-body call.
    @WrapOperation(
            method = "updateTrackForces(Ldev/ryanhcode/sable/sublevel/ServerSubLevel;Ldev/ryanhcode/sable/api/physics/handle/RigidBodyHandle;D)V",
            at = @At(value = "INVOKE", target = "Lorg/joml/Vector3d;fma(DLorg/joml/Vector3dc;)Lorg/joml/Vector3d;"),
            require = 1, allow = 1)
    private Vector3d dimblend$recordTrack(Vector3d accumulator, double net, Vector3dc direction,
                                          Operation<Vector3d> original, ServerSubLevel body,
                                          RigidBodyHandle handle, double dt, @Local(index = 27) double driveForce) {
        if (body.isTrackingIndividualQueuedForces()) {
            dimblend$recordAxle(body, bogeyTrackFrame.position, globalTrackFrame.direction.x, driveForce, dt, net);
        }
        return original.call(accumulator, net, direction);
    }

    @WrapOperation(
            method = "updateWorldForces(Ldev/ryanhcode/sable/sublevel/ServerSubLevel;Ldev/ryanhcode/sable/api/physics/handle/RigidBodyHandle;D)V",
            at = @At(value = "INVOKE", target = "Lorg/joml/Vector3d;fma(DLorg/joml/Vector3dc;)Lorg/joml/Vector3d;"),
            require = 1, allow = 1)
    private Vector3d dimblend$recordGround(Vector3d accumulator, double net, Vector3dc direction,
                                           Operation<Vector3d> original, ServerSubLevel body,
                                           RigidBodyHandle handle, double dt, @Local(index = 36) double driveForce) {
        if (body.isTrackingIndividualQueuedForces()) {
            dimblend$recordAxle(body, bogeyAxleFrame.position, globalAxleFrame.direction.x, driveForce, dt, net);
        }
        return original.call(accumulator, net, direction);
    }

    @Unique
    private void dimblend$recordAxle(ServerSubLevel body, Vector3dc point, double worldDirectionX,
                                     double driveForce, double dt, double net) {
        var impulses = BogeyDiagramForceMath.split(driveForce, dt, net, speed, BogeyDiagramForceMath.MODE);
        Vector3d drive = BogeyDiagramForceMath.project(impulses.drive(), worldDirectionX, body.logicalPose());
        Vector3d brake = BogeyDiagramForceMath.project(impulses.brake(), worldDirectionX, body.logicalPose());
        if (BogeyDiagramForceMath.visible(drive)) {
            body.getOrCreateQueuedForceGroup(TrainForceGroups.BOGEY_DRIVE.get())
                    .recordPointForce(new Vector3d(point), drive);
        }
        if (BogeyDiagramForceMath.visible(brake)) {
            body.getOrCreateQueuedForceGroup(TrainForceGroups.BOGEY_BRAKE.get())
                    .recordPointForce(new Vector3d(point), brake);
        }
    }
}
