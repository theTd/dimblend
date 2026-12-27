package dimblend.experience.compat.simurail;

import dev.ryanhcode.sable.companion.math.Pose3dc;
import org.joml.Vector3d;

/** Diagram impulses in the signed axle direction, before projection onto world X. */
public final class BogeyDiagramForceMath {
    public enum Mode { BY_SOURCE, BY_EFFECT }
    public static final Mode MODE = Mode.BY_SOURCE;

    public record Impulses(double drive, double brake) {}

    private BogeyDiagramForceMath() {}

    public static Impulses split(double driveForce, double dt, double netImpulse, double speed, Mode mode) {
        // The fma argument already includes brake hold's clamp. Never read the raw brake local.
        double drive = driveForce * dt;
        if (mode == Mode.BY_EFFECT && drive * speed < 0) {
            return new Impulses(0, netImpulse);
        }
        return new Impulses(drive, netImpulse - drive);
    }

    public static Vector3d project(double impulse, double worldDirectionX, Pose3dc pose) {
        return pose.transformNormalInverse(new Vector3d(impulse * worldDirectionX, 0, 0));
    }

    /** Match QueuedForceGroup.recordPointForce before creating a group for a zero reading. */
    public static boolean visible(Vector3d impulse) {
        return impulse.lengthSquared() > 0.001 * 0.001;
    }
}
