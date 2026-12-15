package dimblend.compat;

/**
 * Pure clamping math and attack-scope tracking behind {@link SableAttackPushCap}.
 *
 * <p>Attack-induced pushes on a Sable sub-level are capped by the attack delta
 * {@code dv = post - pre}, not by rescaling the whole velocity vector:
 * <ul>
 *   <li>A stationary or slowly moving vehicle ({@code |pre| <= 1 m/s}) is clamped to the
 *       {@code 1 m/s} sphere along the ray from {@code pre} through {@code post}, preserving
 *       its existing motion component and capping only the push.</li>
 *   <li>A vehicle already moving faster than {@code 1 m/s} keeps its driving velocity: any
 *       forward attack component along its travel direction is stripped, and the remaining
 *       perpendicular/backward push is capped to {@code 1 m/s}. An attack can never boost
 *       or reverse the driving velocity.</li>
 * </ul>
 *
 * <p>All vector norms and unit directions use max-abs scaling so finite velocities up to
 * {@link Double#MAX_VALUE} never overflow to {@code +Infinity} and drop the cap. When the
 * pre/post velocities exceed {@code 1e300}, the delta is evaluated scaled by {@code 0.25}
 * so opposite-sign subtraction and dot products stay finite.
 *
 * <p>Nothing here touches Sable, JOML or Minecraft types, so the unit tests can exercise
 * the exact math and the scope nesting without loading those jars.
 */
public final class SableAttackPushCapRules {
    /** Hard ceiling for attack-induced linear speed when the pre-attack speed is at most this. */
    public static final double MAX_PUSH_SPEED = 1.0D;

    private static final double HUGE_THRESHOLD = 1.0E300D;
    private static final double HUGE_SCALE = 0.25D;
    private static final double SINGLE_STEP_TOLERANCE = 1.0E-12D;

    private static final ThreadLocal<Integer> ATTACK_SCOPE_DEPTH = new ThreadLocal<>();

    private SableAttackPushCapRules() {
    }

    /**
     * Exact clamped target velocity for a pre/post velocity pair.
     *
     * @param preX pre-attack world linear velocity x
     * @param preY pre-attack world linear velocity y
     * @param preZ pre-attack world linear velocity z
     * @param postX post-attack world linear velocity x
     * @param postY post-attack world linear velocity y
     * @param postZ post-attack world linear velocity z
     * @return the clamped target velocity, or {@code null} when any input is non-finite,
     *         {@code dv} is zero, or no clamp is required.
     */
    public static Velocity computeTarget(
            double preX, double preY, double preZ,
            double postX, double postY, double postZ) {
        if (!Double.isFinite(preX) || !Double.isFinite(preY) || !Double.isFinite(preZ)
                || !Double.isFinite(postX) || !Double.isFinite(postY) || !Double.isFinite(postZ)) {
            return null;
        }

        double preMax = maxAbs(preX, preY, preZ);
        double postMax = maxAbs(postX, postY, postZ);
        double scale = (preMax > HUGE_THRESHOLD || postMax > HUGE_THRESHOLD) ? HUGE_SCALE : 1.0D;

        // Scaled delta: 0.25 * 2 * MAX_VALUE * sqrt(3) < MAX_VALUE, so the difference and
        // later dot products with unit vectors cannot overflow on opposite-sign max values.
        double dvSx = scale * postX - scale * preX;
        double dvSy = scale * postY - scale * preY;
        double dvSz = scale * postZ - scale * preZ;
        double dvMax = maxAbs(dvSx, dvSy, dvSz);
        if (dvMax == 0.0D) {
            return null;
        }

        double preSpeed = scaledSpeed(preX, preY, preZ, preMax);

        if (preSpeed <= MAX_PUSH_SPEED) {
            double postSpeed = scaledSpeed(postX, postY, postZ, postMax);
            if (postSpeed <= MAX_PUSH_SPEED) {
                return null;
            }
            // Exact unit direction of dv via max-abs scaling.
            double wx = dvSx / dvMax;
            double wy = dvSy / dvMax;
            double wz = dvSz / dvMax;
            double dvNorm = Math.sqrt(wx * wx + wy * wy + wz * wz);
            wx /= dvNorm;
            wy /= dvNorm;
            wz /= dvNorm;

            // Solve |pre + L * w| = MAX_PUSH_SPEED along the unit delta direction w.
            double along = preX * wx + preY * wy + preZ * wz;
            double maxSq = MAX_PUSH_SPEED * MAX_PUSH_SPEED;
            double discriminant = along * along + maxSq - preSpeed * preSpeed;
            double length = -along + Math.sqrt(Math.max(0.0D, discriminant));
            double dvSpeed = (dvMax / scale) * dvNorm;
            if (Double.isFinite(dvSpeed) && length > dvSpeed) {
                length = dvSpeed;
            }
            if (length < 0.0D) {
                length = 0.0D;
            }
            return new Velocity(
                    preX + length * wx,
                    preY + length * wy,
                    preZ + length * wz);
        }

        // Driving regime: exact unit direction of pre via max-abs scaling.
        double ux = preX / preMax;
        double uy = preY / preMax;
        double uz = preZ / preMax;
        double preNorm = Math.sqrt(ux * ux + uy * uy + uz * uz);
        ux /= preNorm;
        uy /= preNorm;
        uz /= preNorm;

        double forwardS = dvSx * ux + dvSy * uy + dvSz * uz;
        double clampedX;
        double clampedY;
        double clampedZ;
        if (forwardS > 0.0D) {
            // Orthogonal projection via the vector triple product (u × dv) × u = dv - (dv · u) u.
            // Since pre is parallel to u, u × dv = u × (post - pre) = u × post: taking the cross
            // product against post directly keeps exact collinearity exact instead of inheriting
            // the rounding error of post - pre. Both vectors are rescaled by exact powers of two
            // (zero rounding) and the 2x2 determinants use Kahan's Math.fma algorithm.
            int preExp = Math.getExponent(preMax);
            double pX = Math.scalb(preX, -preExp);
            double pY = Math.scalb(preY, -preExp);
            double pZ = Math.scalb(preZ, -preExp);
            double pNorm = Math.sqrt(pX * pX + pY * pY + pZ * pZ);

            int postExp = Math.getExponent(postMax);
            double qX = Math.scalb(postX, -postExp);
            double qY = Math.scalb(postY, -postExp);
            double qZ = Math.scalb(postZ, -postExp);

            double cx = diffOfProducts(pY, qZ, pZ, qY);
            double cy = diffOfProducts(pZ, qX, pX, qZ);
            double cz = diffOfProducts(pX, qY, pY, qX);
            double cMax = maxAbs(cx, cy, cz);
            if (cMax == 0.0D) {
                // Post is exactly collinear with pre: pure forward boost, stripped entirely.
                clampedX = 0.0D;
                clampedY = 0.0D;
                clampedZ = 0.0D;
            } else {
                double cScaledNorm = scaledSpeed(cx, cy, cz, cMax);
                // True orthogonal push speed |pre × post| / |pre| in velocity units.
                double remSpeed = Math.scalb(cScaledNorm / pNorm, postExp);
                // Normalize c before the second cross product so tiny lateral pushes next to a
                // huge forward tailwind never underflow.
                double ncx = cx / cMax;
                double ncy = cy / cMax;
                double ncz = cz / cMax;
                double ncNorm = Math.sqrt(ncx * ncx + ncy * ncy + ncz * ncz);
                ncx /= ncNorm;
                ncy /= ncNorm;
                ncz /= ncNorm;

                double rx = ncy * uz - ncz * uy;
                double ry = ncz * ux - ncx * uz;
                double rz = ncx * uy - ncy * ux;
                double rMax = maxAbs(rx, ry, rz);
                double rnx = rx / rMax;
                double rny = ry / rMax;
                double rnz = rz / rMax;
                double rNorm = Math.sqrt(rnx * rnx + rny * rny + rnz * rnz);
                double urx = rnx / rNorm;
                double ury = rny / rNorm;
                double urz = rnz / rNorm;

                double cappedMag = (remSpeed > MAX_PUSH_SPEED) ? MAX_PUSH_SPEED : remSpeed;
                clampedX = urx * cappedMag;
                clampedY = ury * cappedMag;
                clampedZ = urz * cappedMag;
            }
        } else {
            double remMax = maxAbs(dvSx, dvSy, dvSz);
            if (remMax == 0.0D) {
                clampedX = 0.0D;
                clampedY = 0.0D;
                clampedZ = 0.0D;
            } else {
                double rx = dvSx / remMax;
                double ry = dvSy / remMax;
                double rz = dvSz / remMax;
                double remNorm = Math.sqrt(rx * rx + ry * ry + rz * rz);
                rx /= remNorm;
                ry /= remNorm;
                rz /= remNorm;
                double remSpeed = (remMax / scale) * remNorm;
                if (remSpeed > MAX_PUSH_SPEED) {
                    clampedX = MAX_PUSH_SPEED * rx;
                    clampedY = MAX_PUSH_SPEED * ry;
                    clampedZ = MAX_PUSH_SPEED * rz;
                } else {
                    return null;
                }
            }
        }

        double targetX = preX + clampedX;
        double targetY = preY + clampedY;
        double targetZ = preZ + clampedZ;
        if (!Double.isFinite(targetX) || !Double.isFinite(targetY) || !Double.isFinite(targetZ)) {
            return new Velocity(preX, preY, preZ);
        }
        return new Velocity(targetX, targetY, targetZ);
    }

    /**
     * Velocity delta to apply after an attack impulse or kick.
     *
     * @return {@code target - post} where {@code target} is {@code post} clamped according to
     *         the pre-attack speed; zero only when no clamp is needed, {@code dv} is zero, or
     *         any input is non-finite. When {@code target - post} itself overflows (huge
     *         opposite-sign velocities), returns {@code -post}, which cancels {@code post} to
     *         zero within the cap.
     */
    public static Delta computeDelta(
            double preX, double preY, double preZ,
            double postX, double postY, double postZ) {
        Velocity target = computeTarget(preX, preY, preZ, postX, postY, postZ);
        if (target == null) {
            return Delta.ZERO;
        }
        double dx = target.x() - postX;
        double dy = target.y() - postY;
        double dz = target.z() - postZ;
        if (Double.isFinite(dx) && Double.isFinite(dy) && Double.isFinite(dz)) {
            return new Delta(dx, dy, dz);
        }
        return new Delta(-postX, -postY, -postZ);
    }

    /**
     * Exact velocity correction expressed for {@code PhysicsPipeline#addLinearAndAngularVelocity}.
     *
     * <p>A single additive delta {@code target - post} loses precision (or overflows) when
     * {@code |post|} is huge, because IEEE-754 cancellation prevents landing on the target.
     * {@link Adjustment#resetPostFirst()} then signals the caller to add {@code -post} first
     * (cancelling {@code post} to exact zero) and then add the stored absolute target.
     */
    public static Adjustment computeAdjustment(
            double preX, double preY, double preZ,
            double postX, double postY, double postZ) {
        Velocity target = computeTarget(preX, preY, preZ, postX, postY, postZ);
        if (target == null) {
            return Adjustment.NO_OP;
        }
        double dx = target.x() - postX;
        double dy = target.y() - postY;
        double dz = target.z() - postZ;
        if (Double.isFinite(dx) && Double.isFinite(dy) && Double.isFinite(dz)) {
            double landedX = postX + dx;
            double landedY = postY + dy;
            double landedZ = postZ + dz;
            if (Double.isFinite(landedX) && Double.isFinite(landedY) && Double.isFinite(landedZ)
                    && Math.abs(landedX - target.x()) <= SINGLE_STEP_TOLERANCE
                    && Math.abs(landedY - target.y()) <= SINGLE_STEP_TOLERANCE
                    && Math.abs(landedZ - target.z()) <= SINGLE_STEP_TOLERANCE
                    && singleStepWithinCap(preX, preY, preZ, target, landedX, landedY, landedZ)) {
                return new Adjustment(false, dx, dy, dz);
            }
        }
        return new Adjustment(true, target.x(), target.y(), target.z());
    }

    /**
     * Guards the single-step fast path against landing above the hard push cap. In the slow
     * regime the target lies on (or inside) the {@code MAX_PUSH_SPEED} sphere, so rounding of
     * {@code post + (target - post)} must not leave the landed velocity strictly above it.
     */
    private static boolean singleStepWithinCap(
            double preX, double preY, double preZ,
            Velocity target,
            double landedX, double landedY, double landedZ) {
        double preSpeed = scaledSpeed(preX, preY, preZ, maxAbs(preX, preY, preZ));
        if (preSpeed > MAX_PUSH_SPEED) {
            return true;
        }
        double targetSpeed = scaledSpeed(
                target.x(), target.y(), target.z(), maxAbs(target.x(), target.y(), target.z()));
        double landedSpeed = scaledSpeed(
                landedX, landedY, landedZ, maxAbs(landedX, landedY, landedZ));
        return landedSpeed <= Math.max(MAX_PUSH_SPEED, targetSpeed) + SINGLE_STEP_TOLERANCE;
    }

    private static double maxAbs(double x, double y, double z) {
        return Math.max(Math.abs(x), Math.max(Math.abs(y), Math.abs(z)));
    }

    /** Computes a * b - c * d accurately even under total cancellation (Kahan's algorithm). */
    private static double diffOfProducts(double a, double b, double c, double d) {
        double cd = c * d;
        double err = Math.fma(-c, d, cd);
        double dop = Math.fma(a, b, -cd);
        return dop + err;
    }

    /**
     * Overflow-safe magnitude using max-abs scaling. A finite vector whose true norm exceeds
     * {@link Double#MAX_VALUE} may return {@code +Infinity}; callers only compare it against
     * {@link #MAX_PUSH_SPEED}.
     */
    private static double scaledSpeed(double x, double y, double z, double maxAbs) {
        if (maxAbs == 0.0D) {
            return 0.0D;
        }
        double sx = x / maxAbs;
        double sy = y / maxAbs;
        double sz = z / maxAbs;
        return maxAbs * Math.sqrt(sx * sx + sy * sy + sz * sz);
    }

    /**
     * Enters one nested attack-push scope on the current thread.
     *
     * <p>Callers must pair every call with {@link #exitAttackScope(int)} in a
     * {@code finally} block, passing the returned token back unchanged.
     *
     * @return the previous scope depth (0 for the outermost scope)
     */
    public static int enterAttackScope() {
        Integer current = ATTACK_SCOPE_DEPTH.get();
        int depth = current == null ? 0 : current;
        ATTACK_SCOPE_DEPTH.set(depth + 1);
        return depth;
    }

    /** Restores the attack scope depth saved by {@link #enterAttackScope()}. */
    public static void exitAttackScope(int previousDepth) {
        int depth = Math.max(0, previousDepth);
        if (depth == 0) {
            ATTACK_SCOPE_DEPTH.remove();
        } else {
            ATTACK_SCOPE_DEPTH.set(depth);
        }
    }

    /**
     * Runs {@code action} inside an attack-push scope and always restores the previous depth,
     * including when the action throws.
     */
    public static void runInAttackScope(Runnable action) {
        int previousDepth = enterAttackScope();
        try {
            action.run();
        } finally {
            exitAttackScope(previousDepth);
        }
    }

    /** Whether the current thread is inside at least one attack-push scope. */
    public static boolean attackScopeActive() {
        Integer depth = ATTACK_SCOPE_DEPTH.get();
        return depth != null && depth > 0;
    }

    /** World-linear-velocity delta to add to the post-attack velocity. */
    public record Delta(double x, double y, double z) {
        public static final Delta ZERO = new Delta(0.0D, 0.0D, 0.0D);

        public boolean isZero() {
            return x == 0.0D && y == 0.0D && z == 0.0D;
        }
    }

    /** Exact world-linear target velocity after clamping. */
    public record Velocity(double x, double y, double z) {
    }

    /**
     * Pipeline-ready correction: either a single additive delta applied to {@code post}, or
     * a two-step reset ({@code -post} to zero, then the absolute target stored in x/y/z).
     */
    public record Adjustment(boolean resetPostFirst, double x, double y, double z) {
        public static final Adjustment NO_OP = new Adjustment(false, 0.0D, 0.0D, 0.0D);

        public boolean isNoOp() {
            return !resetPostFirst && x == 0.0D && y == 0.0D && z == 0.0D;
        }
    }
}
