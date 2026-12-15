package dimblend.compat;

import dev.ryanhcode.sable.api.physics.PhysicsPipeline;
import dev.ryanhcode.sable.api.physics.PhysicsPipelineBody;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/**
 * Runtime glue that applies {@link SableAttackPushCapRules} to a live Sable
 * {@link ServerSubLevel} through its physics pipeline.
 *
 * <p>The mixins snapshot the body's world linear velocity before the attack impulse or
 * kick, let the original velocity change run, read the post-attack velocity and call
 * {@link #applyClampDelta} to add the correcting delta with zero angular velocity.
 */
public final class SableAttackPushCap {
    private static final Vector3dc ZERO_ANGULAR = new Vector3d();

    private SableAttackPushCap() {
    }

    /** Only Sable server sub-levels are capped; other pipeline bodies are left untouched. */
    public static boolean canCap(PhysicsPipelineBody body) {
        return body instanceof ServerSubLevel;
    }

    /** Reads the current world linear velocity into a fresh vector. */
    public static Vector3d snapshotVelocity(PhysicsPipeline pipeline, PhysicsPipelineBody body) {
        return pipeline.getLinearVelocity(body, new Vector3d());
    }

    /**
     * Computes the cap correction from the pre/post velocities and applies it through the
     * pipeline with zero angular velocity. A no-op correction allocates nothing extra.
     *
     * <p>Normal velocities take one additive call. Huge post velocities (where a single
     * {@code target - post} delta loses precision or overflows) first add {@code -post} to
     * cancel the body velocity to exact zero, then add the exact absolute target.
     */
    public static void applyClampDelta(
            PhysicsPipeline pipeline,
            PhysicsPipelineBody body,
            Vector3dc preVelocity,
            Vector3dc postVelocity) {
        if (!canCap(body)) {
            return;
        }
        SableAttackPushCapRules.Adjustment adjustment = SableAttackPushCapRules.computeAdjustment(
                preVelocity.x(), preVelocity.y(), preVelocity.z(),
                postVelocity.x(), postVelocity.y(), postVelocity.z());
        if (adjustment.isNoOp()) {
            return;
        }
        if (adjustment.resetPostFirst()) {
            pipeline.addLinearAndAngularVelocity(
                    body,
                    new Vector3d(-postVelocity.x(), -postVelocity.y(), -postVelocity.z()),
                    ZERO_ANGULAR);
            if (adjustment.x() != 0.0D || adjustment.y() != 0.0D || adjustment.z() != 0.0D) {
                pipeline.addLinearAndAngularVelocity(
                        body,
                        new Vector3d(adjustment.x(), adjustment.y(), adjustment.z()),
                        ZERO_ANGULAR);
            }
            return;
        }
        pipeline.addLinearAndAngularVelocity(
                body,
                new Vector3d(adjustment.x(), adjustment.y(), adjustment.z()),
                ZERO_ANGULAR);
    }
}
