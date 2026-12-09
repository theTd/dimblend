package dimblend.client.bandrift;

import dimblend.client.mirage.MirageDisplayWindow;
import java.util.Locale;

/**
 * The six rift uniforms of the current frame, in the exact form every shader consumes:
 * {@code u_RiftMode}, {@code u_RiftPlane}, {@code u_RiftCenter}, {@code u_RiftRadii},
 * {@code u_RiftStyle} and {@code u_RiftCam}.
 *
 * <p>Written once per frame by {@link BandRiftRenderer} before the first masked terrain pass and
 * read by three consumers that all run later in the same frame: the Sodium chunk shader (through
 * {@code DefaultShaderInterfaceRiftUniformsMixin}), {@code dimblend:mirage_terrain} and
 * {@code dimblend:band_far_sky}. Keeping one holder is what guarantees the three passes agree on
 * the shell to the last bit — a divergent copy would show as a seam between real and mirage
 * geometry.</p>
 *
 * <p><b>Packed channels (D2).</b> The Sodium chunk program only ever receives these six vectors,
 * and the mixin that feeds them is fixed configuration, so the second aperture has to travel
 * inside channels that were either always zero or free:</p>
 * <ul>
 *   <li>{@code u_RiftPlane = (normalX, secCenterY, secCenterZ, planeW)} — {@code y/z} were always
 *       {@code 0} (the normal is axis-aligned), so every shader now multiplies
 *       {@code u_RiftPlane.x} explicitly instead of dotting {@code xyz};</li>
 *   <li>{@code u_RiftCenter = (secOpen, centerY, centerZ, open)} — {@code x} was unused;</li>
 *   <li>{@code u_RiftRadii = (secScale, radiusY, radiusZ, glitch)} — {@code x} was unused.</li>
 * </ul>
 * {@code secScale} is stored <em>relative</em> to the primary aperture's scale (the radii channels
 * already carry the primary hole), so the shader rebuilds the second ellipse as
 * {@code radii.yz * u_RiftRadii.x}.</p>
 *
 * <p>Arrays are exposed read-only for the uniform writers; nothing outside this class mutates
 * them, and no accessor allocates (Sodium uploads uniforms once per pass).</p>
 */
public final class VolumetricRiftState {
    /** Layer indices match {@code DefaultTerrainRenderPasses.ALL}: SOLID, CUTOUT, TRANSLUCENT. */
    public static final int LAYER_SOLID = 0;
    public static final int LAYER_CUTOUT = 1;
    public static final int LAYER_TRANSLUCENT = 2;

    private static final float[] PLANE = {1.0F, 0.0F, 0.0F, 0.0F};
    private static final float[] CENTER = {0.0F, 0.0F, 0.0F, 0.0F};
    private static final float[] RADII = {1.0F, 1.0F, 1.0F, 0.0F};
    private static final float[] STYLE = {0.55F, 0.80F, 1.0F, 0.0F};
    // Near passes use style.xy for the certified camera-relative Z interval; only far passes
    // consume style.rgb as a glow colour. All passes use style.w as the shader clock.
    private static final float[] NEAR_STYLE = new float[4];
    private static MirageDisplayWindow displayWindow;
    private static final float[] CAM = {0.0F, 0.0F, 0.0F, VolumetricRiftMath.RIM_WIDTH};

    private static boolean active;
    private static int mode;
    private static int lightOverride;
    private static int slabX = Integer.MIN_VALUE;
    private static String nearLane = "";
    private static String farLane = "";
    private static double distance;
    private static double open;
    private static double glitch;
    private static double farLaneDistance = Double.POSITIVE_INFINITY;
    /** The frame's shell, kept for {@link #reveals} (block entity culling runs after the passes). */
    private static VolumetricRiftMath.Params params = null;

    private static int farDraws;
    private static int farDrawsThisFrame;
    private static long farFrameStart;
    private static int lastFrameMicros;

    private VolumetricRiftState() {
    }

    /**
     * Publishes this frame's shell.
     *
     * @param shell      camera-relative shell from {@link VolumetricRiftMath#volume} (both holes)
     * @param glowRed    far-lane glow colour
     * @param nearLaneId lane name of the band the camera is in
     * @param farLaneId  lane name of the band across the seam
     * @param openFactor combined opening (the stronger of the two triggers)
     */
    public static void activate(
            VolumetricRiftMath.Params shell,
            float glowRed, float glowGreen, float glowBlue,
            int seamSlabX, String nearLaneId, String farLaneId,
            double seamDistance, double openFactor, double glitchDensity,
            double seconds) {
        active = true;
        params = shell;
        slabX = seamSlabX;
        nearLane = nearLaneId == null ? "" : nearLaneId;
        farLane = farLaneId == null ? "" : farLaneId;
        distance = seamDistance;
        open = openFactor;
        glitch = glitchDensity;
        setShellUniforms(shell, seamSlabX, glowRed, glowGreen, glowBlue);
    }

    static void setShellUniforms(VolumetricRiftMath.Params shell, int seamSlabX,
                                 float glowRed, float glowGreen, float glowBlue) {
        // Keep the shell for reveals() even when S2 is not active: the Phase-1 membrane fallback
        // publishes its aperture through here, and its gateway cubes have to be culled against the
        // same hole the membrane tears (otherwise the starfield covers the whole seam).
        params = shell;
        slabX = seamSlabX;
        PLANE[0] = shell.normalX();
        PLANE[1] = shell.secCenterY();
        PLANE[2] = shell.secCenterZ();
        PLANE[3] = shell.planeW();
        CENTER[0] = shell.secOpen();
        CENTER[1] = shell.centerY();
        CENTER[2] = shell.centerZ();
        CENTER[3] = shell.open();
        RADII[0] = shell.secScale();
        RADII[1] = shell.radiusY();
        RADII[2] = shell.radiusZ();
        RADII[3] = shell.glitch();
        STYLE[0] = glowRed;
        STYLE[1] = glowGreen;
        STYLE[2] = glowBlue;
        STYLE[3] = shell.seconds();
        CAM[0] = shell.camX();
        CAM[1] = shell.camY();
        CAM[2] = shell.camZ();
        CAM[3] = shell.rimWidth();
    }

    /** No active seam (or S2 not usable this frame): every mask is off. */
    public static void deactivate() {
        displayWindow = null;
        active = false;
        params = null;
        mode = VolumetricRiftMath.MODE_OFF;
        lightOverride = 0;
        slabX = Integer.MIN_VALUE;
        nearLane = "";
        farLane = "";
        distance = 0.0;
        open = 0.0;
        glitch = 0.0;
        CENTER[0] = 0.0F;
        CENTER[3] = 0.0F;
    }

    public static boolean active() {
        return active;
    }

    /**
     * True when this frame published a shell at all, active (S2) or fallback (MEMBRANE).
     *
     * <p>{@link #reveals} works off this rather than {@link #active}: the membrane fallback is not
     * S2, but it still owns a real aperture on the same plane, and the gateway cubes in front of it
     * must be culled to that hole instead of being drawn as 293 independent doorways.</p>
     */
    public static boolean hasShell() {
        return params != null;
    }

    static VolumetricRiftMath.Params shell() {
        return params;
    }

    public static int mode() {
        return mode;
    }

    public static void setMode(int riftMode) {
        mode = riftMode;
    }

    public static int lightTextureOverride() {
        return lightOverride;
    }

    public static void setLightTextureOverride(int textureId) {
        lightOverride = textureId;
    }

    public static int slabX() {
        return slabX;
    }

    public static String nearLane() {
        return nearLane;
    }

    public static String farLane() {
        return farLane;
    }

    public static double distance() {
        return distance;
    }

    /** Combined opening of both triggers; what the far pass and the reverse mask gate on. */
    public static double open() {
        return open;
    }

    public static double glitch() {
        return glitch;
    }

    /** Primary (player) hole opening, camera-relative radius scaling excluded. */
    public static float primaryOpen() {
        return CENTER[3];
    }

    /** Secondary (Sable) hole opening. */
    public static float secondaryOpen() {
        return CENTER[0];
    }

    /** Secondary hole's radius scale relative to the primary hole. */
    public static float secondaryScale() {
        return RADII[0];
    }

    /** World X of the mask plane this frame, or {@code NaN} when there is no shell. */
    public static double cloakPlaneX() {
        if (!active || slabX == Integer.MIN_VALUE) {
            return Double.NaN;
        }
        // planeW is |cloakX - cameraX| and normalX says which way the camera looks at the wall.
        return CAM[0] + PLANE[0] * PLANE[3];
    }

    public static float[] plane() {
        return PLANE;
    }

    public static float[] center() {
        return CENTER;
    }

    public static float[] radii() {
        return RADII;
    }

    static void setDisplayWindow(MirageDisplayWindow window, double cameraZ) {
        displayWindow = window;
        NEAR_STYLE[0] = window.relativeStart(cameraZ);
        NEAR_STYLE[1] = window.relativeEnd(cameraZ);
    }

    public static float[] style() {
        if (mode == VolumetricRiftMath.MODE_NEAR_REAL || mode == VolumetricRiftMath.MODE_NEAR_MIRAGE) {
            NEAR_STYLE[3] = STYLE[3];
            return NEAR_STYLE;
        }
        return STYLE;
    }

    /** Updates the shader clock without touching the other style channels. */
    public static void setSeconds(float seconds) {
        STYLE[3] = seconds;
    }

    public static float[] cam() {
        return CAM;
    }

    /**
     * Whether a whole block at world {@code (x,y,z)} is revealed by this frame's aperture, i.e.
     * whether its block entity (the gateway starfield) may be drawn.
     *
     * <p>Used by {@code WarpGateMembraneRenderer#shouldRender}: outside the hole the gate cube is
     * coplanar with the mirage tableau, so drawing it there would win the {@code LEQUAL} depth test
     * and paint starfield over the landscape — the "closed seam leaks starfield" bug.</p>
     */
    public static boolean reveals(double cameraX, double cameraY, double cameraZ,
                                  double x, double y, double z) {
        VolumetricRiftMath.Params shell = params;
        if (shell == null) {
            return false;
        }
        // Outside certified S2 coverage the real wall and its gateway cells still own the image.
        if (active && displayWindow != null && !displayWindow.contains((int) Math.floor(z / 16.0))) return true;
        return VolumetricRiftMath.reveals(shell,
                (float) (x - cameraX), (float) (y - cameraY), (float) (z - cameraZ));
    }

    /** Called once before the far frame's first pass; resets the per-frame draw counter. */
    public static void beginFarFrame() {
        farDrawsThisFrame = 0;
        farFrameStart = System.nanoTime();
    }

    /** Called by the second-pass scheduler per {@code renderLayer} / far-sky / mirage draw. */
    public static void noteFarDraw() {
        farDraws++;
        farDrawsThisFrame++;
    }

    public static void endFarFrame() {
        lastFrameMicros = farFrameStart == 0L
                ? 0
                : (int) Math.min(Integer.MAX_VALUE, (System.nanoTime() - farFrameStart) / 1000L);
        farFrameStart = 0L;
    }

    public static int farDraws() {
        return farDraws;
    }

    public static int farDrawsThisFrame() {
        return farDrawsThisFrame;
    }

    public static int lastFrameMicros() {
        return lastFrameMicros;
    }

    public static void setFarLaneDistance(double blocks) {
        farLaneDistance = blocks;
    }

    public static double farLaneDistance() {
        return farLaneDistance;
    }

    /** One-line uniform dump for {@code /dimblendrift diag}. */
    public static String describe() {
        return String.format(Locale.ROOT,
                "rift=%s mode=%d slabX=%s near=%s far=%s dist=%.1f "
                        + "open=%.3f (player=%.3f sable=%.3f x%.2f) glitch=%.3f "
                        + "plane=%.2f,%.2f,%.2f w=%.3f radii=%.2f,%.2f",
                active ? "active" : "idle", mode,
                slabX == Integer.MIN_VALUE ? "?" : Integer.toString(slabX),
                nearLane, farLane, distance, open,
                CENTER[3], CENTER[0], RADII[0], glitch,
                PLANE[0], PLANE[1], PLANE[2], PLANE[3], RADII[1], RADII[2]);
    }
}
