package dimblend.client.bandrift;

/**
 * Pure state and curve math behind the band-rift membrane. No Minecraft types, no
 * client initialisation: everything here runs in a plain unit test.
 *
 * <p>The membrane at a band boundary column opens on one distance-driven curve, evaluated once per
 * <b>trigger</b>:</p>
 * <ul>
 *   <li>{@code dist >= profile.farDistance} — closed starfield curtain ({@code target = 0});</li>
 *   <li>{@code farDistance > dist > openNear} — unstable random-holes preview
 *       ({@code target = 0.45 * smoothstep(far, openNear, dist)});</li>
 *   <li>{@code dist <= openNear} — fully torn open ({@code target = 1}), latched until the
 *       distance exceeds {@code openNear + 4.5} (hysteresis, so a train hovering on the
 *       threshold does not strobe).</li>
 * </ul>
 *
 * <p>A fast approach tears the membrane early: {@code openNear} grows with the closing speed by
 * {@link #APPROACH_LEAD_SECONDS} of travel (capped at {@code profile.approachLeadMax}), so a
 * 20 m/s train starts opening ~38 blocks out instead of ~16.</p>
 *
 * <h2>Two independent triggers</h2>
 * <p>D2 asks for two separate holes, each with its own approach curve, so neither can starve the
 * other: the <b>player</b> trigger ({@link #PLAYER}) keeps its pre-D2 numbers exactly (44 / 16 / 22)
 * and only half the aperture size, and the <b>Sable</b> trigger doubles every distance (88 / 32 / 44)
 * for the full aperture size — a train crosses a band boundary at 40-100 blocks per second, far
 * outside a walking player's window. Both are plain {@link BandRiftSpring} instances, so latch, burst
 * and preview state stay per trigger; the renderer takes the union.</p>
 *
 * <p>The train trigger has two windows, chosen by where the box is relative to the seam plane:
 * {@link #SABLE} while it is still approaching (88 blocks of warning), {@link #SABLE_REVERSE} once
 * it has passed (44 blocks, the player's window) so the doorway closes behind the last carriage
 * instead of following it into the next band. The renderer owns a separate spring per window and
 * hands the current opening across on a side flip, so the switch is invisible.</p>
 *
 * <p>The opening itself is a <b>critically damped</b> second-order response, integrated with
 * the exact analytic step (not Euler): a stable, frame-rate independent ease-in whose
 * overshoot is structurally impossible. {@code dt} is sanitised first — a stalled frame, a
 * NaN clock or a time-travelling value cannot inject energy into the spring.</p>
 */
public final class BandRiftSpring {
    /**
     * The distance curve of one trigger: where it is closed, where it latches fully open, how far
     * ahead the closing-speed lead reaches, and what fraction of the vault cross-section its hole
     * spans.
     */
    public record Profile(String id, double farDistance, double openNearBase,
                          double approachLeadMax, double apertureScale) {
        public Profile {
            if (!(farDistance > openNearBase + approachLeadMax)) {
                // Guarantees the latched-open band never swallows the closed curtain: at least the
                // lead margin of pure "closed" stays between them.
                throw new IllegalArgumentException(id + ": farDistance must exceed openNearBase + approachLeadMax");
            }
        }
    }

    /** Player trigger: the pre-D2 curve, half-size hole (a peephole where the player stands). */
    public static final Profile PLAYER = new Profile("player", 44.0, 16.0, 22.0, 0.5);
    /** Sable trigger: every distance doubled, full-size hole (the vault doorway). */
    public static final Profile SABLE = new Profile("sable", 88.0, 32.0, 44.0, 1.0);
    /**
     * Sable trigger once the box has passed the plane: the same window as the player (44 / 16 / 22)
     * with the full-size doorway. A train leaving the seam must lose its doorway at the same
     * distance it gained it, instead of carrying it 88 blocks into the next band.
     */
    public static final Profile SABLE_REVERSE = new Profile("sable_reverse", 44.0, 16.0, 22.0, 1.0);

    /** Distance where the player membrane is fully closed. */
    public static final double FAR_DISTANCE = PLAYER.farDistance();
    /** Close-range tear threshold at zero closing speed, player trigger. */
    public static final double OPEN_NEAR_BASE = PLAYER.openNearBase();
    /** Seconds of closing travel used as the speed-based early-open lead. */
    public static final double APPROACH_LEAD_SECONDS = 1.35;
    /**
     * Cap on the lead, in blocks, player trigger. Kept at {@code 22} so {@code 16 + 22 = 38 < 44}:
     * the fastest approach still reaches full open ~6 blocks before the closed curtain would begin.
     */
    public static final double APPROACH_LEAD_MAX = PLAYER.approachLeadMax();
    /** Latch release margin past the close-range threshold. */
    public static final double LATCH_RELEASE = 4.5;
    /** Peak opening of the mid-distance "unstable holes" preview state. */
    public static final double PREVIEW_TARGET = 0.45;

    /** {@code solidScale} ramps in over this range of {@code openFactor}. */
    public static final double SOLID_EDGE_LOW = 0.42;
    public static final double SOLID_EDGE_HIGH = 0.98;
    /** Peak random glitch-cell density (fraction of 1/4-block cells). */
    public static final double GLITCH_PEAK = 0.34;
    /** {@code openFactor} where the glitch density ramp is saturated. */
    public static final double GLITCH_RAMP = 0.52;
    /** How much the torn core suppresses the remaining random holes. */
    public static final double GLITCH_SOLID_SUPPRESS = 0.85;

    /** Camera distance where the remaining membrane starts fading out. */
    public static final double CAMERA_FADE_START = 1.20;
    /** Camera distance where the remaining membrane is gone. */
    public static final double CAMERA_FADE_END = 2.20;
    /** Sub-level box distance to the plane where the carriage fade starts. */
    public static final double CARRIAGE_FADE_START = 0.50;
    /** Sub-level box distance to the plane where the carriage fade ends. */
    public static final double CARRIAGE_FADE_END = 3.00;

    /** Distance from the crossed plane after which the burst may fire again. */
    public static final double BURST_REARM = 6.0;
    /**
     * The train trigger swaps windows only this far past the plane, so a box straddling
     * {@code slabX + 0.5} cannot strobe between the 88-block and 44-block springs every frame.
     */
    public static final double SABLE_SIDE_HYSTERESIS = 2.0;
    /**
     * Largest camera travel per frame that is still read as motion rather than as a teleport.
     * A 120 m/s train moves 2 blocks per tick and 30 blocks across a 5 fps stall; a respawn, a
     * {@code /tp} or a band jump moves thousands. Anything beyond this re-anchors the crossing
     * sample instead of firing a burst through the whole world.
     */
    public static final double TELEPORT_DISTANCE = 64.0;
    /** Burst intensity time constant (~0.26 s to 5% of the peak). */
    public static final double BURST_TAU = 0.085;
    /** Crossing flash time constant (~0.36 s to 5% of the peak). */
    public static final double FLASH_TAU = 0.12;
    /** Scene copy stops once the RGB distortion has decayed to this intensity. */
    static final double GLITCH_BLIT_CUTOFF = 0.03;
    static final double FLASH_DRAW_CUTOFF = 0.001;

    static boolean needsGlitchBlit(double burst) {
        return burst > GLITCH_BLIT_CUTOFF;
    }

    /** Fog colour / distance blend time constant. */
    public static final double FOG_TAU = 0.75;

    /** Critically damped angular frequency, 1/s. */
    private static final double SPRING_OMEGA = 9.0;
    /** Longest step the spring or a blend may take; longer frames are treated as this. */
    private static final double MAX_STEP_SECONDS = 0.25;

    private final Profile profile;

    private double openFactor;
    private double velocity;
    private boolean latched;

    private double burstIntensity;
    private double flashIntensity;
    private boolean burstArmed;
    private boolean hasCamera;
    private double lastCameraX;

    public BandRiftSpring() {
        this(PLAYER);
    }

    public BandRiftSpring(Profile profile) {
        this.profile = profile == null ? PLAYER : profile;
    }

    public Profile profile() {
        return this.profile;
    }

    /** Opens the membrane toward its distance target for one frame; returns the new factor. */
    public double advance(double distanceBlocks, double approachSpeed, double dtSeconds) {
        double distance = Double.isFinite(distanceBlocks)
                ? Math.max(0.0, distanceBlocks) : this.profile.farDistance();
        double speed = Double.isFinite(approachSpeed) ? Math.max(0.0, approachSpeed) : 0.0;
        double closeRange = openNear(this.profile, speed);
        updateLatch(distance, closeRange);
        double goal = latched ? 1.0 : target(this.profile, distance, closeRange, false);
        double dt = sanitizeDt(dtSeconds);
        if (dt <= 0.0) {
            return this.openFactor;
        }
        // Exact critically damped step: x(t) = goal + (c1 + c2 t) e^(-w t).
        double error = this.openFactor - goal;
        double c2 = this.velocity + SPRING_OMEGA * error;
        double decay = Math.exp(-SPRING_OMEGA * dt);
        this.openFactor = goal + (error + c2 * dt) * decay;
        this.velocity = (c2 - SPRING_OMEGA * (error + c2 * dt)) * decay;
        if (this.openFactor <= 0.0) {
            this.openFactor = 0.0;
            if (this.velocity < 0.0) {
                this.velocity = 0.0;
            }
        } else if (this.openFactor >= 1.0) {
            this.openFactor = 1.0;
            if (this.velocity > 0.0) {
                this.velocity = 0.0;
            }
        }
        return this.openFactor;
    }

    /** Drops the opening state (and the latch) but keeps any in-flight burst. */
    public void resetOpening() {
        this.openFactor = 0.0;
        this.velocity = 0.0;
        this.latched = false;
    }

    public void reset() {
        resetOpening();
        this.burstIntensity = 0.0;
        this.flashIntensity = 0.0;
        this.burstArmed = false;
        this.hasCamera = false;
        this.lastCameraX = 0.0;
    }

    /** Forces the opening factor for the manual {@code /dimblendrift open <value>} override. */
    public void forceOpen(double factor) {
        this.openFactor = clamp(factor, 0.0, 1.0);
        this.velocity = 0.0;
        this.latched = this.openFactor >= 1.0;
    }

    /**
     * Advances the crossing burst/flash decay and fires once per pass through {@code planeX}.
     * Re-arms after the camera is more than {@link #BURST_REARM} blocks away, so a train that
     * straddles the plane for a while glitches exactly once.
     *
     * @return true when this call fired the burst
     */
    public boolean updateBurst(double cameraX, double planeX, double dtSeconds) {
        double dt = sanitizeDt(dtSeconds);
        this.burstIntensity = decay(this.burstIntensity, dt, BURST_TAU);
        this.flashIntensity = decay(this.flashIntensity, dt, FLASH_TAU);
        if (!Double.isFinite(cameraX) || !Double.isFinite(planeX)) {
            this.hasCamera = false;
            return false;
        }
        if (this.hasCamera) {
            double previousOffset = this.lastCameraX - planeX;
            double offsetNow = cameraX - planeX;
            boolean crossedPlane = (previousOffset < 0.0) != (offsetNow < 0.0);
            if (crossedPlane && Math.abs(cameraX - this.lastCameraX) > TELEPORT_DISTANCE) {
                // One frame moved the camera further than any vehicle can *and* landed on the other
                // side of the plane: a respawn, a /tp or a band jump crossed without travelling
                // through the seam. Re-anchor, disarm and suppress the burst; ordinary driving
                // across the same plane on later frames still fires normally.
                this.lastCameraX = cameraX;
                this.burstArmed = false;
                return false;
            }
        }
        double offset = cameraX - planeX;
        if (!this.burstArmed && Math.abs(offset) > BURST_REARM) {
            this.burstArmed = true;
        }
        boolean fired = false;
        if (this.hasCamera && this.burstArmed) {
            double previous = this.lastCameraX - planeX;
            boolean crossed = (previous < 0.0 && offset >= 0.0) || (previous > 0.0 && offset <= 0.0);
            if (crossed) {
                this.burstIntensity = 1.0;
                this.flashIntensity = 1.0;
                this.burstArmed = false;
                fired = true;
            }
        }
        this.lastCameraX = cameraX;
        this.hasCamera = true;
        return fired;
    }

    /** Manual burst for the {@code /dimblendrift burst} capture aid. */
    public void triggerBurst() {
        this.burstIntensity = 1.0;
        this.flashIntensity = 1.0;
        this.burstArmed = false;
    }

    public double openFactor() {
        return this.openFactor;
    }

    public double velocity() {
        return this.velocity;
    }

    public boolean latched() {
        return this.latched;
    }

    public double burstIntensity() {
        return this.burstIntensity;
    }

    public double flashIntensity() {
        return this.flashIntensity;
    }

    /** True while the burst is armed, i.e. a crossing would fire. */
    public boolean burstArmed() {
        return this.burstArmed;
    }

    /** Close-range threshold of the player trigger for a given closing speed. */
    public static double openNear(double approachSpeed) {
        return openNear(PLAYER, approachSpeed);
    }

    /** Close-range threshold for a given closing speed under {@code profile}. */
    public static double openNear(Profile profile, double approachSpeed) {
        double speed = Double.isFinite(approachSpeed) ? Math.max(0.0, approachSpeed) : 0.0;
        return profile.openNearBase()
                + clamp(speed * APPROACH_LEAD_SECONDS, 0.0, profile.approachLeadMax());
    }

    /** Target opening of the player trigger for a distance, before the latch short-circuits it. */
    public static double target(double distanceBlocks, double openNear, boolean latched) {
        return target(PLAYER, distanceBlocks, openNear, latched);
    }

    /** Target opening for a distance under {@code profile}, before the latch short-circuits it. */
    public static double target(Profile profile, double distanceBlocks, double openNear, boolean latched) {
        if (latched) {
            return 1.0;
        }
        double distance = Math.max(0.0, distanceBlocks);
        if (distance >= profile.farDistance()) {
            return 0.0;
        }
        return PREVIEW_TARGET * smoothstep(profile.farDistance(), openNear, distance);
    }

    /**
     * Which train window a box is in (item 8).
     *
     * <p>A fresh box is decided purely by where it is relative to the plane. Afterwards the window
     * only flips {@value #SABLE_SIDE_HYSTERESIS} blocks past the plane either way, so a box
     * straddling {@code slabX + 0.5} cannot strobe between the 88-block and 44-block springs.</p>
     *
     * @param reverse  previous decision (ignored for a fresh box)
     * @param freshBox first frame of this box
     * @param centreX  box centre in world X
     * @param plane    the seam plane, {@code slabX + 0.5}
     * @return true when the box is past the plane and must use {@link #SABLE_REVERSE}
     */
    public static boolean sableReverseWindow(boolean reverse, boolean freshBox, double centreX, double plane) {
        if (freshBox) {
            return centreX > plane;
        }
        if (!reverse && centreX > plane + SABLE_SIDE_HYSTERESIS) {
            return true;
        }
        if (reverse && centreX < plane - SABLE_SIDE_HYSTERESIS) {
            return false;
        }
        return reverse;
    }

    /** {@code smoothstep} that also accepts {@code edge0 > edge1} (descending ramp). */
    public static double smoothstep(double edge0, double edge1, double value) {
        if (edge0 == edge1) {
            return value >= edge0 ? 1.0 : 0.0;
        }
        double t = clamp((value - edge0) / (edge1 - edge0), 0.0, 1.0);
        return t * t * (3.0 - 2.0 * t);
    }

    /** Fraction of the cross-section torn out as one solid core. */
    public static double solidScale(double openFactor) {
        return smoothstep(SOLID_EDGE_LOW, SOLID_EDGE_HIGH, clamp(openFactor, 0.0, 1.0));
    }

    /** Fraction of 1/4-block cells punched out at random before the core tears. */
    public static double glitchDensity(double openFactor) {
        double open = clamp(openFactor, 0.0, 1.0);
        double ramp = clamp(open / GLITCH_RAMP, 0.0, 1.0);
        return GLITCH_PEAK * ramp * ramp * (1.0 - GLITCH_SOLID_SUPPRESS * solidScale(open));
    }

    /**
     * Alpha multiplier for the remaining membrane.
     *
     * <p>Fades to zero when the camera is closer than {@link #CAMERA_FADE_END} to the plane, or
     * when the Sable sub-level the camera rides either straddles the plane ({@code overlaps})
     * or comes within {@link #CARRIAGE_FADE_END} of it. This is the whole "never poke into the
     * carriage" rule: we fade the membrane, we never clip the vehicle's geometry.</p>
     *
     * @param cameraAbsDistToSlab absolute X distance from the camera to the gate plane
     * @param subLevelOverlapsSlab whether the ridden sub-level box spans the plane
     * @param subLevelDistToSlab gap between that box and the plane; anything at or above
     *     {@link #CARRIAGE_FADE_END} (or no sub-level at all) means "no fade"
     * @return 1 = full membrane, 0 = fully faded out
     */
    public static double carriageFade(double cameraAbsDistToSlab, boolean subLevelOverlapsSlab, double subLevelDistToSlab) {
        double camera = clamp((cameraAbsDistToSlab - CAMERA_FADE_START) / (CAMERA_FADE_END - CAMERA_FADE_START), 0.0, 1.0);
        double carriage;
        if (subLevelOverlapsSlab) {
            carriage = 0.0;
        } else {
            carriage = clamp((subLevelDistToSlab - CARRIAGE_FADE_START) / (CARRIAGE_FADE_END - CARRIAGE_FADE_START), 0.0, 1.0);
        }
        double t = Math.min(camera, carriage);
        return t * t * (3.0 - 2.0 * t);
    }

    /** Exponential blend toward {@code target} for one frame; the fog transition step. */
    public static double fogBlendStep(double current, double target, double dtSeconds) {
        if (!Double.isFinite(current)) {
            return target;
        }
        if (!Double.isFinite(target)) {
            return current;
        }
        double dt = sanitizeDt(dtSeconds);
        if (dt <= 0.0) {
            return current;
        }
        double alpha = 1.0 - Math.exp(-dt / FOG_TAU);
        return current + (target - current) * alpha;
    }

    /** Clamps a frame delta into {@code [0, MAX_STEP_SECONDS]}; NaN, inf and negatives become 0. */
    public static double sanitizeDt(double dtSeconds) {
        if (!Double.isFinite(dtSeconds) || dtSeconds <= 0.0) {
            return 0.0;
        }
        return Math.min(dtSeconds, MAX_STEP_SECONDS);
    }

    private void updateLatch(double distance, double openNear) {
        if (this.latched) {
            if (distance > openNear + LATCH_RELEASE) {
                this.latched = false;
            }
        } else if (distance <= openNear) {
            this.latched = true;
        }
    }

    private static double decay(double value, double dt, double tau) {
        if (dt <= 0.0) {
            return value;
        }
        double decayed = value * Math.exp(-dt / tau);
        return decayed < 1.0E-4 ? 0.0 : decayed;
    }

    private static double clamp(double value, double min, double max) {
        return value < min ? min : Math.min(value, max);
    }
}
