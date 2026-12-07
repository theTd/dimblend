package dimblend.client.bandrift;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.shaders.Uniform;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.logging.LogUtils;
import dimblend.DimBlendRegistries;
import dimblend.api.BandRiftVisualTuning;
import dimblend.client.ClientBandLane;
import dimblend.client.ClientBandProgress;
import dimblend.client.mirage.ClientMirageManager;
import dimblend.client.mirage.MirageDisplayWindow;
import dimblend.client.mirage.MirageSectionMesh;
import dimblend.mirage.MirageCapGeometry;
import dimblend.mirage.MirageChunkKey;
import dimblend.worldgen.OakTrackCorridor;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.annotation.Nullable;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL30;
import org.slf4j.Logger;

/**
 * The band seam, drawn three different ways depending on {@link BandRiftMode}.
 *
 * The active rift draws near terrain and its mirage continuation, then stamps the
 * opaque aperture at the camera-facing wall depth before entities and translucency.
 * Player and Sable apertures share the per-fragment union and no longer snap to the
 * track centre: the player's hole follows the camera, the train's hole follows the
 * selected sub-level box.
 *
 * <h2>Which side gets the red film</h2>
 * <p>{@code cameraX > slabX + 0.5} is the reverse side. Forward, the aperture is left to the
 * End Gateway starfield doorway (block entities gated by {@link VolumetricRiftState#reveals}); the
 * red film is not drawn at all. Reverse, a 60 % red film covers the visible doorway, so the
 * starfield still reads through the remaining 40 %: {@link BandFarSkyRenderer} over the S2
 * aperture once S2 is active, and {@code band_rift}'s flat reverse-film pass at {@code cloakX}
 * ({@code slabX + 1.04}, strictly in front of the gateway east face at {@code slabX + 1.0}) both
 * while S2 is warming up ({@code !s2Active}, when all 293 gateway cells are uncloaked) and in
 * membrane fallback mode. Drawn in {@code AFTER_BLOCK_ENTITIES}, right after
 * {@code RenderType.endGateway()} flushes and before Fabulous {@code transparencyChain.process}
 * clears the main depth buffer, with blending on and depth writes off.</p>
 *
 * <h2>MEMBRANE / LEGACY</h2>
 * <p>MEMBRANE is the Phase-1 artefact (one batched octagonal membrane per visible seam, plus the
 * crossing burst); LEGACY draws nothing here and hands the gate column back to the vanilla
 * block-entity renderer. RIFT degrades to MEMBRANE automatically when Sodium is absent, the
 * shader injection missed, or the mirage/sky shaders failed to load.</p>
 *
 * <p>{@link dimblend.api.BandRiftVisualTuning} is an independent per-client gate: off behaves like
 * LEGACY for rendering and stops the mirage requests, without touching {@link BandRiftMode}, the
 * physical wall or crossing.</p>
 *
 * <p>Seam discovery is {@link ClientMirageManager}'s job (lane pair from the server, legacy block
 * probe as a fallback for old worlds); the restored {@code warp_gate} column is only what the
 * aperture reveals, not what this class searches for.</p>
 */
public final class BandRiftRenderer {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** Camera window where the Phase-1 membrane is drawn. */
    static final double MEMBRANE_RADIUS = 96.0;
    /** Max view distance where an uncloaked reverse doorway renders ({@code TheEndGatewayRenderer#getViewDistance}). */
    static final double DOORWAY_MASK_RADIUS = 256.0;
    private static final int FRAME_HISTORY = 120;
    private static final double MAX_TRACK_SPEED = 120.0;
    private static final double VELOCITY_RESPONSE = 12.0;
    private static final float BULGE_BLOCKS = 1.15F;
    private static final double CAVITY_RADIUS = 56.0;
    /** Reverse-side red film alpha: 40 % of the starfield doorway behind it stays visible. */
    static final float REVERSE_MASK_ALPHA = 0.60F;
    private static final long START_NANOS = System.nanoTime();
    /**
     * Floor for {@link #seamActivationRadius()}: the Sable trigger closes at 88 blocks
     * ({@code BandRiftSpring.SABLE.farDistance()}), so the seam has to stay "active" out to at
     * least that distance +16 headroom even at a tiny render distance.
     */
    private static final double SEAM_ACTIVATION_FLOOR = 104.0;
    @Nullable
    private static ClientMirageManager.ActiveSeam seam;
    /** Player trigger: pre-D2 distances, half-size hole following the player. */
    private static final BandRiftSpring SPRING = new BandRiftSpring(BandRiftSpring.PLAYER);
    /** Sable trigger: doubled distances, full-vault hole on the force-loaded sub-levels, approaching. */
    private static final BandRiftSpring SABLE_SPRING = new BandRiftSpring(BandRiftSpring.SABLE);
    /** Sable trigger once the box has passed the plane: player-sized window, full-size doorway. */
    private static final BandRiftSpring SABLE_REVERSE_SPRING =
            new BandRiftSpring(BandRiftSpring.SABLE_REVERSE);
    private static double playerOpen;
    private static double sableOpen;
    /** The stronger of the two holes; everything downstream gates on this. */
    private static double open;
    private static double solid;
    private static double glitch;
    private static double fade;
    private static boolean membraneChunkReady;
    private static boolean s2Active;
    private static double seamDistance;
    /** Reverse side this frame: {@code cameraX > slabX + 0.5}; the only red-film criterion. */
    private static boolean reverseSide;
    /** World X of the mask plane this frame (in front of the camera-facing wall face). */
    private static double cloakX;
    /** Camera X recorded by {@link #prepareFrame} for diagnostics consistency. */
    private static double frameCameraX = Double.NaN;

    /** Which reverse-side red-film path owns the current frame; shared by rendering and diagnostics. */
    enum ReverseMaskPath {
        NONE("none"),
        OFF_FORWARD("off(forward)"),
        INSIDE_WALL("none(inside-wall)"),
        S2_APERTURE("s2(0.60)"),
        DOORWAY_UNCLOAKED("doorway(0.60)"),
        MEMBRANE_HOLE("membrane(0.60)");

        private final String label;

        ReverseMaskPath(String label) {
            this.label = label;
        }

        String label() {
            return this.label;
        }

        boolean drawsRedFilm() {
            return this == S2_APERTURE || this == DOORWAY_UNCLOAKED || this == MEMBRANE_HOLE;
        }
    }

    @Nullable
    private static ClientForceLoadedSables.Box sableBox;
    private static double lastSableCentreX = Double.NaN;
    private static long lastSableId;
    /** Which Sable spring window the selected box is in (false = still approaching). */
    private static boolean sableReverse;
    /** Box identity the {@link #sableReverse} decision belongs to; 0 = none yet. */
    private static long sableReverseBoxId;
    /** The spring that owns this frame's Sable opening. */
    private static BandRiftSpring sableSpring = SABLE_SPRING;

    private static VertexBuffer membraneMesh;
    private static VertexBuffer glitchQuad;
    private static int screenTexture = -1;
    private static int screenFramebuffer = -1;
    private static int screenWidth;
    private static int screenHeight;

    private static ShaderInstance cachedRift;
    private static ShaderInstance cachedGlitch;
    private static Uniform riftExtent;
    private static Uniform riftOpen;
    private static Uniform riftFx;
    private static Uniform riftTint;
    private static Uniform glitchIntensity;
    private static Uniform glitchFlash;

    private static final float[] FRAME_MICROS = new float[FRAME_HISTORY];
    private static final float[] TINT = {0.42F, 0.78F, 1.0F};
    private static final float[] SABLE_BOX_X = new float[2];
    private static final Matrix4f GATE_MATRIX = new Matrix4f();
    private static final Matrix4f IDENTITY = new Matrix4f();

    private static long lastFrameNanos;
    private static double frameDt;
    private static double lastCameraX = Double.NaN;
    private static double velocityX;
    private static double manualOpen = -1.0;
    private static double manualPulse;
    private static double lastBurst;
    private static double lastFlash;
    private static double lastIntensity;
    private static int lastStageNanos;
    private static int frameCursor;
    private static boolean sableRiding;
    private static float sableBoxMinX;
    private static float sableBoxMaxX;
    private static boolean loggedMissingUniforms;

    private BandRiftRenderer() {
    }

    /**
     * Camera window where S2 activates: the render distance in blocks plus 32, so the whole
     * visible half-space past the seam is covered instead of a fixed 176 blocks. At the old
     * constant the far band's {@code Y=128} stone wall popped in at 177..205 blocks once a
     * 12-chunk render distance (192+ blocks) could see it.
     *
     * <p>Floored at {@link #SEAM_ACTIVATION_FLOOR}: the Sable spring is closed past 88 blocks, so
     * the seam must stay active out to that distance or the train's doorway would switch on
     * without a mask (revealing the raw wall instead of tearing it).</p>
     */
    private static double seamActivationRadius() {
        return Math.max(SEAM_ACTIVATION_FLOOR,
                MirageCapGeometry.seamActivationRadius(ClientMirageManager.rdChunks()));
    }

    /** Game-bus listener: every frame stage of one frame is handled here. */
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        RenderLevelStageEvent.Stage stage = event.getStage();
        if (stage == RenderLevelStageEvent.Stage.AFTER_SKY) {
            VolumetricRiftState.beginFarFrame();
            updateFrameDelta();
            prepareFrame(event);
        } else if (stage == RenderLevelStageEvent.Stage.AFTER_SOLID_BLOCKS) {
            renderSolidStage(event);
        } else if (stage == RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) {
            // Draw the reverse red film right after RenderType.endGateway() flushes into
            // minecraft:main and before translucent/Fabulous transparencyChain.process (which
            // clears and overwrites minecraft:main's depth buffer to ~0.5 before AFTER_LEVEL).
            renderReverseMask(event);
            if (s2Active) {
                VolumetricRiftState.setMode(VolumetricRiftMath.MODE_NEAR_REAL);
            }
        } else if (stage == RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
            renderTranslucentStage(event);
        } else if (stage == RenderLevelStageEvent.Stage.AFTER_LEVEL) {
            VolumetricRiftState.endFarFrame();
            renderGlitch();
        }
    }

    /** Game-bus listener: forget per-level values; discovery itself lives in the mirage manager. */
    public static void onClientTick(ClientTickEvent.Post event) {
        if (!active(Minecraft.getInstance().level)) {
            resetTransient();
        }
    }

    /** Game-bus listener: forget every per-level value (client level only — GL deletes run on render thread). */
    public static void onLevelUnload(LevelEvent.Unload event) {
        if (!event.getLevel().isClientSide()) {
            return;
        }
        reset();
    }

    /** Game-bus listener: same reset on disconnect. */
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        reset();
    }

    // ---- command surface ---------------------------------------------------------------------

    /** {@code /dimblendrift status}: the seam state plus the fog transition. */
    public static List<String> statusLines() {
        ArrayList<String> lines = new ArrayList<>();
        lines.add(String.format(Locale.ROOT,
                "mode=%s seam=%s dist=%.1f open=%.3f (player=%.3f sable=%.3f) solid=%.2f glitch=%.3f s2=%s frameUs=%.1f avgUs=%.1f maxUs=%.1f",
                BandRiftMode.current().id(),
                seam == null ? "none" : Integer.toString(seam.slabX()),
                seamDistance, open, playerOpen, sableOpen, solid, glitch, s2Active,
                lastStageNanos / 1000.0, averageMicros(), maxMicros()));
        lines.add(String.format(Locale.ROOT, "shaders=%s sodium=%s sable=%s burst=%.2f flash=%.2f visual=%s",
                BandRiftShaders.status(), SodiumRiftBridge.describe(), sableStatus(), lastBurst, lastFlash,
                visualStatus()));
        lines.add(sableTriggerLine());
        lines.add(BandFogTransition.statusLine());
        return lines;
    }

    /** {@code /dimblendrift diag}: every observable field the S2/M1 capture protocol asks for. */
    public static List<String> diagLines() {
        ArrayList<String> lines = new ArrayList<>();
        lines.add(String.format(Locale.ROOT, "mode=%s s2Active=%s slabX=%s",
                BandRiftMode.current().id(), s2Active,
                seam == null ? "none" : Integer.toString(seam.slabX())));
        lines.add(SodiumRiftBridge.describe());
        lines.add(VolumetricRiftState.describe());
        lines.add(String.format(Locale.ROOT, "westLane=%s eastLane=%s dist=%.1f open=%.3f cloakX=%.2f",
                seam == null ? "?" : seam.westLane(),
                seam == null ? "?" : seam.eastLane(),
                seamDistance, open, cloakX));
        boolean tableauReady = seam != null && ClientMirageManager.nearRowsReady(seam.slabX(), primarySide(frameCameraX), 2);
        boolean passageReady = seam != null && open > VolumetricRiftMath.CLOSED_OPEN
                && ClientMirageManager.nearRowsReady(seam.slabX(), primarySide(frameCameraX), 1);
        lines.add(String.format(Locale.ROOT,
                "visual=%s reverse=%s tableauReady=%s passageReady=%s redFilm=%s",
                visualStatus(), reverseSide, tableauReady, passageReady, redFilmStatus()));
        lines.add(sableTriggerLine());
        if (seam != null) lines.add(ClientMirageManager.describeRows(seam.slabX(), primarySide(frameCameraX)));
        lines.add(ClientMirageManager.describe());
        lines.add(String.format(Locale.ROOT,
                "farPassDraws=%d farFrameDraws=%d worldFrameUs=%d shaders=%s bandLightUpdates=%d",
                VolumetricRiftState.farDraws(), VolumetricRiftState.farDrawsThisFrame(),
                VolumetricRiftState.lastFrameMicros(), BandRiftShaders.status(), BandLightTexture.updates()));
        lines.add(BandFogTransition.statusLine());
        return lines;
    }

    public static void setManualOpen(double value) {
        manualOpen = Mth.clamp(value, 0.0, 1.0);
    }

    public static void clearManualOpen() {
        manualOpen = -1.0;
    }

    /** Fires the crossing burst for the current seam, or a bare screen pulse when none is near. */
    public static void manualBurst() {
        if (seam != null) {
            SPRING.triggerBurst();
        }
        manualPulse = 1.0;
        LOGGER.info("[bandrift-burst] manual seam={}", seam == null ? "none" : seam.slabX());
    }

    // ---- frame preparation --------------------------------------------------------------------

    private static void prepareFrame(RenderLevelStageEvent event) {
        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel level = minecraft.level;
        if (!active(level)) {
            clearSeam();
            return;
        }
        if (!BandRiftVisualTuning.enabled()) {
            // Visual off (item 10) = the LEGACY picture: tear the shell down this frame — which
            // also clears every latch — and let vanilla terrain and the vanilla gateway own the
            // seam. BandRiftMode is never rewritten; turning the visual back on re-arms from this
            // clean state on the next frame.
            clearSeam();
            return;
        }
        ClientMirageManager.tickBakeStep();
        Vec3 cameraPos = event.getCamera().getPosition();
        double cameraX = cameraPos.x;
        double previousCameraX = frameCameraX;
        frameCameraX = cameraX;
        double velocity = measureVelocity(cameraX, frameDt);
        double dt = frameDt;
        manualPulse = manualPulse < 1.0E-4 ? 0.0 : manualPulse * Math.exp(-dt / 0.12);

        ClientMirageManager.ActiveSeam nearest = ClientMirageManager.nearestSeam(cameraX);
        if (nearest == null) {
            clearSeam();
            return;
        }
        boolean handoff = seam != null && seam.slabX() == nearest.slabX()
                && (previousCameraX < nearest.slabX()) != (cameraX < nearest.slabX());
        if (seam == null || seam.slabX() != nearest.slabX()) {
            SPRING.reset();
            SABLE_SPRING.reset();
            SABLE_REVERSE_SPRING.reset();
            lastSableCentreX = Double.NaN;
            sableReverse = false;
            sableReverseBoxId = 0L;
            sableSpring = SABLE_SPRING;
        }
        seam = nearest;
        seamDistance = nearest.distance();
        // The restored wall column occupies X = slabX .. slabX + 1, so the mask plane is its
        // camera-facing face pushed CLOAK_OFFSET towards the camera (VolumetricRiftMath#cloakPlaneX):
        // the wall then stays strictly "far side" and is hidden by the near pass outside the hole.
        // Crossing detection stays on the wall's west face, so the burst fires once per pass.
        int slabX = nearest.slabX();
        double plane = slabX;
        cloakX = VolumetricRiftMath.cloakPlaneX(slabX, cameraX);
        double approach = approachSpeed(velocity, plane - cameraX);
        if (manualOpen >= 0.0) {
            SPRING.forceOpen(manualOpen);
            playerOpen = manualOpen;
        } else {
            playerOpen = SPRING.advance(seamDistance, approach, dt);
        }
        double springOpen = advanceSableSpring(level, slabX, dt);
        VolumetricRiftMath.Aperture secondaryAperture = sableAperture(sableBox, springOpen,
                sableSpring.profile().apertureScale());
        sableOpen = secondaryAperture.open();
        open = Math.max(playerOpen, sableOpen);
        if (SPRING.updateBurst(cameraX, plane, dt)) {
            playCrossing(level, nearest.slabX());
            LOGGER.info("[bandrift-burst] slabX={} speed={}", nearest.slabX(),
                    String.format(Locale.ROOT, "%.1f", velocity));
        }
        solid = BandRiftSpring.solidScale(open);
        glitch = BandRiftSpring.glitchDensity(open);
        boolean tracked = sableTrackedBox(minecraft.player);
        boolean overlaps = tracked && SABLE_BOX_X[0] <= plane && SABLE_BOX_X[1] >= plane;
        double subLevelDistance = tracked
                ? Math.max(0.0, Math.max(SABLE_BOX_X[0] - plane, plane - SABLE_BOX_X[1]))
                : Double.POSITIVE_INFINITY;
        fade = BandRiftSpring.carriageFade(seamDistance, overlaps, subLevelDistance);
        membraneChunkReady = realChunksReady(level, nearest.slabX(), cameraX);

        double maxBurst = Math.max(manualPulse, SPRING.burstIntensity());
        lastBurst = maxBurst;
        lastFlash = Math.max(manualPulse, SPRING.flashIntensity());
        lastIntensity = Math.max(maxBurst, SPRING.burstIntensity());

        String nearLane = nearest.nearLane(cameraX);
        String farLane = nearest.farLane(cameraX);
        byte primarySide = cameraX < nearest.slabX()
                ? MirageChunkKey.WEST_BAND_INTO_EAST : MirageChunkKey.EAST_BAND_INTO_WEST;
        boolean passageOpen = open > VolumetricRiftMath.CLOSED_OPEN;
        boolean s2Capable = BandRiftMode.current() == BandRiftMode.RIFT
                && SodiumRiftBridge.available()
                && BandRiftShaders.s2Ready()
                && sodiumShadersInjected();
        MirageDisplayWindow window = s2Capable && seamDistance <= seamActivationRadius()
                ? ClientMirageManager.displayWindow(slabX, primarySide, Mth.floor(cameraPos.z) >> 4, passageOpen, handoff)
                : null;
        boolean activate = window != null;
        reverseSide = cameraX > plane + 0.5;
        s2Active = activate;
        if (!activate) {
            VolumetricRiftState.deactivate();
            if (!membraneFallback() || open <= VolumetricRiftMath.CLOSED_OPEN || seamDistance > MEMBRANE_RADIUS) {
                return;
            }
        }
        float[] glow = glowForLane(farLane);
        // Canonical full vault cross-section. The primary aperture shrinks it by its profile scale
        // (0.5 for the player peephole), the secondary grows back to 1.0 for the train doorway.
        double radiusY = (BandRiftGeometry.halfHeightBlocks(OakTrackCorridor.VAULT_FLOOR_DY, OakTrackCorridor.VAULT_APEX_DY) + 1.5)
                * BULGE_BLOCKS;
        double radiusZ = (BandRiftGeometry.halfWidthBlocks() + 1.5) * BULGE_BLOCKS;
        double seconds = (System.nanoTime() - START_NANOS) / 1.0E9;
        // No track snapping (item 7): the shell is fixed to the vault cross-section, but the holes
        // ride what they hide — the player's on the camera, the train's on the selected box. A
        // player flying off the corridor or a train on a curve therefore still gets its hole where
        // it actually is, instead of a peephole glued to the track centre line.
        VolumetricRiftMath.Aperture primaryAperture = new VolumetricRiftMath.Aperture(
                cameraPos.y, cameraPos.z, playerOpen, BandRiftSpring.PLAYER.apertureScale());
        VolumetricRiftMath.Params params = VolumetricRiftMath.volume(
                nearest.slabX(), cloakX, cameraX, cameraPos.y, cameraPos.z,
                primaryAperture, secondaryAperture,
                radiusY, radiusZ, glitch, seconds, VolumetricRiftMath.RIM_WIDTH);
        if (!activate) {
            VolumetricRiftState.setShellUniforms(params, nearest.slabX(), glow[0], glow[1], glow[2]);
            return;
        }
        VolumetricRiftState.setDisplayWindow(window, cameraPos.z);
        VolumetricRiftState.activate(params, glow[0], glow[1], glow[2],
                nearest.slabX(), nearLane, farLane, seamDistance, open, glitch, seconds);
        VolumetricRiftState.setMode(VolumetricRiftMath.MODE_NEAR_REAL);
        VolumetricRiftState.setFarLaneDistance(seamDistance);
    }

    /**
     * Advances the Sable trigger for this frame and caches the box the secondary aperture rides.
     *
     * <p>Distance is the gap between the merged box and the wall column; approach speed is the
     * box's own {@code X} motion projected onto the wall, measured by differencing the centre
     * every frame (the payload is only a list of UUIDs, positions come from the client sub-levels,
     * which Sable interpolates per frame — so this sees the train's motion, not the packet rate).
     * With no force-loaded sub-level the spring is fed an infinite distance and closes.</p>
     *
     * <p><b>Two windows (item 8).</b> While the box is still approaching, {@link BandRiftSpring#SABLE}
     * gives it 88 blocks of warning; once it has passed the plane, {@link BandRiftSpring#SABLE_REVERSE}
     * closes the doorway at the player's 44-block window instead of carrying it into the next band.
     * The side is decided once per box from {@code centerX > slabX + 0.5}, then only flips 2 blocks
     * past the plane either way, so a box straddling the seam cannot strobe. Each window owns its
     * own spring; the flip hands the visible opening across with {@code forceOpen} and rebuilds the
     * velocity sample, so the switch has no pop.</p>
     */
    private static double advanceSableSpring(@Nullable ClientLevel level, int slabX, double dt) {
        // Search with the larger of the two windows (SABLE 88 > SABLE_REVERSE 44) so a box already
        // on the far side is still found; which window it opens is decided below, not by the search.
        sableBox = ClientForceLoadedSables.nearest(level, slabX, BandRiftSpring.SABLE.farDistance());
        if (sableBox == null) {
            lastSableCentreX = Double.NaN;
            lastSableId = 0L;
            sableReverse = false;
            sableReverseBoxId = 0L;
            sableSpring = SABLE_SPRING;
            SABLE_SPRING.resetOpening();
            // A newly tracked box must not inherit an absent aperture.
            SABLE_REVERSE_SPRING.resetOpening();
            return 0.0;
        }
        double plane = slabX + 0.5;
        boolean newBox = sableBox.id() != sableReverseBoxId;
        double centreX = sableBox.centerX();
        double carried = sableSpring.openFactor();
        boolean reverseNow = BandRiftSpring.sableReverseWindow(sableReverse, newBox, centreX, plane);
        if (newBox) {
            // First frame of this box: the side is simply where it is (no hysteresis yet).
            sableReverse = reverseNow;
            sableReverseBoxId = sableBox.id();
        } else if (reverseNow != sableReverse) {
            flipSableWindow(reverseNow, carried);
        }
        sableSpring = sableReverse ? SABLE_REVERSE_SPRING : SABLE_SPRING;
        double gap = sableBox.gapToWall(slabX);
        if (newBox || Double.isNaN(lastSableCentreX) || sableBox.id() != lastSableId) {
            // A different sub-level (or the first frame it is visible): no velocity yet. Carry the
            // opening over so a nearer box appearing does not snap the doorway shut.
            lastSableCentreX = centreX;
            lastSableId = sableBox.id();
            sableSpring.forceOpen(carried);
            return sableSpring.advance(gap, 0.0, dt);
        }
        double instant = dt > 0.0 ? (centreX - lastSableCentreX) / dt : 0.0;
        lastSableCentreX = centreX;
        double speed = Double.isFinite(instant)
                ? Mth.clamp(instant, -MAX_TRACK_SPEED, MAX_TRACK_SPEED) : 0.0;
        double approach = approachSpeed(speed, plane - centreX);
        return sableSpring.advance(gap, approach, dt);
    }

    static VolumetricRiftMath.Aperture sableAperture(@Nullable ClientForceLoadedSables.Box box,
            double springOpen, double scale) {
        return box == null ? VolumetricRiftMath.Aperture.NONE : box.aperture(springOpen, scale);
    }

    /** Moves the Sable doorway from one window to the other without a pop. */
    private static void flipSableWindow(boolean reverse, double carried) {
        sableReverse = reverse;
        sableSpring = reverse ? SABLE_REVERSE_SPRING : SABLE_SPRING;
        sableSpring.forceOpen(carried);
        // Rebuild the approach-speed sample: the box just crossed the plane.
        lastSableCentreX = Double.NaN;
        LOGGER.info("[bandrift] sable window -> {} (carried {})",
                reverse ? BandRiftSpring.SABLE_REVERSE.id() : BandRiftSpring.SABLE.id(),
                String.format(Locale.ROOT, "%.2f", carried));
    }

    private static boolean sodiumShadersInjected() {
        // Before the first Sodium program is compiled nothing is known; keep the membrane as the
        // fallback until both stages report success. A tick later the flag flips and S2 takes over.
        return SodiumRiftBridge.vertexInjected && SodiumRiftBridge.fragmentInjected;
    }

    /**
     * True when the seam must be drawn the Phase-1 way because S2 cannot run at all: the mode is
     * MEMBRANE, or RIFT without Sodium / without the injected mask / without the mirage shaders.
     * A missing mirage payload is <em>not</em> a fallback condition — S2 simply stays inactive and
     * the world renders normally until the first chunks are baked.
     */
    private static boolean membraneFallback() {
        BandRiftMode mode = BandRiftMode.current();
        if (mode == BandRiftMode.MEMBRANE) {
            return true;
        }
        if (mode != BandRiftMode.RIFT) {
            return false;
        }
        return !SodiumRiftBridge.available()
                || !BandRiftShaders.s2Ready()
                || !sodiumShadersInjected();
    }

    // ---- S2 passes ----------------------------------------------------------------------------

    private static void renderSolidStage(RenderLevelStageEvent event) {
        // The red film is no longer part of this stage (item 5/6): forward it would cover the
        // restored starfield doorway, and the membrane fallback has its own film drawn in
        // AFTER_LEVEL. This stage only paints the near-side mirage tableau.
        if (!s2Active || seam == null) {
            return;
        }
        long start = System.nanoTime();
        Vec3 camera = event.getCamera().getPosition();
        Matrix4f modelView = event.getModelViewMatrix();
        Matrix4f projection = event.getProjectionMatrix();
        byte primary = primarySide(frameCameraX);
        try (BandRiftRenderState guard = new BandRiftRenderState()) {
            applyMirageState(false);
            VolumetricRiftState.setMode(VolumetricRiftMath.MODE_NEAR_MIRAGE);
            int nearLight = nearLightmap();
            ClientMirageManager.renderSide(seam.slabX(), primary, VolumetricRiftMath.MODE_NEAR_MIRAGE,
                    MirageSectionMesh.LAYER_SOLID, modelView, projection, camera, nearLight);
            ClientMirageManager.renderSide(seam.slabX(), primary, VolumetricRiftMath.MODE_NEAR_MIRAGE,
                    MirageSectionMesh.LAYER_CUTOUT, modelView, projection, camera, nearLight);
        } finally {
            VolumetricRiftState.setMode(VolumetricRiftMath.MODE_OFF);
            lastStageNanos = (int) (System.nanoTime() - start);
            recordFrameMicros(lastStageNanos / 1000.0F);
        }
    }

    private static void renderTranslucentStage(RenderLevelStageEvent event) {
        if (membraneFallback()) {
            renderMembrane(event);
            return;
        }
        if (BandRiftMode.current() != BandRiftMode.RIFT) {
            return;
        }
        if (!s2Active || seam == null) {
            return;
        }
        long start = System.nanoTime();
        Vec3 camera = event.getCamera().getPosition();
        Matrix4f modelView = event.getModelViewMatrix();
        Matrix4f projection = event.getProjectionMatrix();
        byte primary = primarySide(frameCameraX);
        try (BandRiftRenderState guard = new BandRiftRenderState()) {
            applyMirageState(true);
            VolumetricRiftState.setMode(VolumetricRiftMath.MODE_NEAR_MIRAGE);
            int nearLight = nearLightmap();
            ClientMirageManager.renderSide(seam.slabX(), primary, VolumetricRiftMath.MODE_NEAR_MIRAGE,
                    MirageSectionMesh.LAYER_TRANSLUCENT, modelView, projection, camera, nearLight);
        } finally {
            VolumetricRiftState.setMode(VolumetricRiftMath.MODE_OFF);
            lastStageNanos = (int) (System.nanoTime() - start);
            recordFrameMicros(lastStageNanos / 1000.0F);
        }
    }

    /** Camera side: {@code +1} = west of the seam (west band into east columns). */
    private static byte primarySide(double cameraX) {
        int slabX = seam == null ? 0 : seam.slabX();
        return cameraX < slabX ? MirageChunkKey.WEST_BAND_INTO_EAST : MirageChunkKey.EAST_BAND_INTO_WEST;
    }

    private static int nearLightmap() {
        int main = SodiumRiftBridge.mainLightmap();
        if (main > 0) {
            return main;
        }
        return BandLightTexture.textureId(seam == null ? null : seam.nearLane(
                Minecraft.getInstance().gameRenderer.getMainCamera().getPosition().x));
    }

    /** Opaque mirage state: depth write, cull; translucent: blend, no depth write, no cull. */
    private static void applyMirageState(boolean translucent) {
        RenderSystem.enableDepthTest();
        GlStateManager._depthFunc(GL11.GL_LEQUAL);
        RenderSystem.colorMask(true, true, true, true);
        if (translucent) {
            RenderSystem.depthMask(false);
            RenderSystem.enableBlend();
            RenderSystem.blendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA,
                    GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
            RenderSystem.disableCull();
        } else {
            RenderSystem.depthMask(true);
            RenderSystem.disableBlend();
            RenderSystem.enableCull();
        }
    }

    // ---- Phase-1 membrane ---------------------------------------------------------------------

    private static void renderMembrane(RenderLevelStageEvent event) {
        ShaderInstance shader = BandRiftShaders.rift();
        Minecraft minecraft = Minecraft.getInstance();
        if (shader == null || !active(minecraft.level) || seam == null) {
            return;
        }
        if (seamDistance > MEMBRANE_RADIUS || fade <= 0.002) {
            return;
        }
        bindRiftUniforms(shader);
        updateTint();
        Vec3 camera = event.getCamera().getPosition();
        long frameStart = System.nanoTime();
        try (BandRiftRenderState guard = new BandRiftRenderState()) {
            guard.applyMembrane();
            try {
                GATE_MATRIX.set(event.getModelViewMatrix()).translate(
                        (float) (seam.slabX() + 0.5 - camera.x),
                        (float) (OakTrackCorridor.TRACK_Y
                                + BandRiftGeometry.centerYBlocks(OakTrackCorridor.VAULT_FLOOR_DY, OakTrackCorridor.VAULT_APEX_DY)
                                - camera.y),
                        (float) (OakTrackCorridor.CORRIDOR_Z + 0.5 - camera.z));
                set2(riftExtent,
                        (float) BandRiftGeometry.halfHeightBlocks(OakTrackCorridor.VAULT_FLOOR_DY, OakTrackCorridor.VAULT_APEX_DY),
                        (float) BandRiftGeometry.halfWidthBlocks());
                set4(riftOpen, (float) open, (float) solid, (float) glitch, (float) fade);
                set4(riftFx, membraneChunkReady ? 1.0F : 0.0F, (float) SPRING.burstIntensity(),
                        Math.floorMod(seam.slabX(), 61) * 0.0173F,
                        camera.x <= seam.slabX() + 0.5 ? BULGE_BLOCKS : -BULGE_BLOCKS);
                set4(riftTint, TINT[0], TINT[1], TINT[2], 1.0F);
                VertexBuffer mesh = membraneMesh();
                if (mesh != null) {
                    mesh.bind();
                    try {
                        mesh.drawWithShader(GATE_MATRIX, event.getProjectionMatrix(), shader);
                    } finally {
                        VertexBuffer.unbind();
                    }
                }
            } finally {
                shader.clear();
            }
        }
        lastStageNanos = (int) (System.nanoTime() - frameStart);
        recordFrameMicros(lastStageNanos / 1000.0F);
    }

    /**
     * Reverse-side red film drawn flat on {@code cloakX = slabX + 1.04} (0.04 blocks in front of
     * the {@code warp_gate} east face at {@code slabX + 1.0}, with zero dome bulge) so
     * {@code GL_LEQUAL} passes over the gateway starfield while nearer blocks, rails, carriages,
     * entities and the player hand occlude it cleanly.
     *
     * @param fullDoorway true while no cloaking shell is active (e.g. {@code !s2Active} warm-up,
     *                    when {@code WarpGateMembraneRenderer} draws all 293 vault cells); false
     *                    in membrane fallback mode, where only the torn hole ({@code tear < solid})
     *                    exposes the starfield
     */
    private static void renderDoorwayMask(RenderLevelStageEvent event, boolean fullDoorway) {
        ShaderInstance shader = BandRiftShaders.rift();
        Minecraft minecraft = Minecraft.getInstance();
        if (shader == null || !active(minecraft.level) || seam == null) {
            return;
        }
        Vec3 camera = event.getCamera().getPosition();
        double planeX = reverseMembranePlaneX(seam.slabX(), camera.x);
        if (!(camera.x > planeX)) {
            return;
        }
        bindRiftUniforms(shader);
        updateTint();
        try (BandRiftRenderState guard = new BandRiftRenderState()) {
            guard.applyMembrane();
            boolean applied = false;
            try {
                GATE_MATRIX.set(event.getModelViewMatrix()).translate(
                        (float) (planeX - camera.x),
                        (float) (OakTrackCorridor.TRACK_Y
                                + BandRiftGeometry.centerYBlocks(OakTrackCorridor.VAULT_FLOOR_DY, OakTrackCorridor.VAULT_APEX_DY)
                                - camera.y),
                        (float) (OakTrackCorridor.CORRIDOR_Z + 0.5 - camera.z));
                set2(riftExtent,
                        (float) BandRiftGeometry.halfHeightBlocks(OakTrackCorridor.VAULT_FLOOR_DY, OakTrackCorridor.VAULT_APEX_DY),
                        (float) BandRiftGeometry.halfWidthBlocks());
                // Negative layer alpha = reverse red-film draw; solid < -0.5 tints the full
                // exposed octagonal doorway, non-negative solid tints only the torn hole.
                set4(riftOpen, (float) open, fullDoorway ? -1.0F : (float) solid, (float) glitch, -REVERSE_MASK_ALPHA);
                set4(riftFx, 1.0F, (float) SPRING.burstIntensity(),
                        Math.floorMod(seam.slabX(), 61) * 0.0173F,
                        0.0F);
                set4(riftTint, TINT[0], TINT[1], TINT[2], 1.0F);
                VertexBuffer mesh = membraneMesh();
                if (mesh != null) {
                    shader.setDefaultUniforms(VertexFormat.Mode.TRIANGLES, GATE_MATRIX,
                            event.getProjectionMatrix(), minecraft.getWindow());
                    if (shader.COLOR_MODULATOR != null) {
                        shader.COLOR_MODULATOR.set(1.0F, 1.0F, 1.0F, 1.0F);
                    }
                    shader.apply();
                    applied = true;
                    mesh.bind();
                    try {
                        mesh.draw();
                    } finally {
                        VertexBuffer.unbind();
                    }
                }
            } finally {
                if (applied) {
                    shader.clear();
                }
            }
        }
    }

    /**
     * World X plane for the flat reverse-side doorway/membrane red film: {@code cloakPlaneX}
     * ({@code slabX + 1.04} on the reverse side), strictly in front of the {@code warp_gate} east
     * face at {@code slabX + 1.0} so depth testing never rejects the film behind the gateway itself.
     */
    static double reverseMembranePlaneX(int slabX, double cameraX) {
        return VolumetricRiftMath.cloakPlaneX(slabX, cameraX);
    }

    /**
     * Pure decision rule for the reverse-side red film, shared by {@link #renderReverseMask} and
     * {@link #redFilmStatus} so rendering and {@code /dimblendrift diag} never diverge.
     */
    static ReverseMaskPath resolveReverseMaskPath(
            BandRiftMode mode,
            boolean visualEnabled,
            boolean hasSeam,
            boolean isReverseSide,
            double cameraX,
            double maskPlaneX,
            double distanceToSeam,
            double openFactor,
            boolean isMembraneFallback,
            boolean isS2Active) {
        if (mode == BandRiftMode.LEGACY || !visualEnabled || !hasSeam) {
            return ReverseMaskPath.NONE;
        }
        if (!isReverseSide) {
            return ReverseMaskPath.OFF_FORWARD;
        }
        if (!(cameraX > maskPlaneX)) {
            return ReverseMaskPath.INSIDE_WALL;
        }
        if (isMembraneFallback) {
            if (openFactor > VolumetricRiftMath.CLOSED_OPEN && distanceToSeam <= MEMBRANE_RADIUS) {
                return ReverseMaskPath.MEMBRANE_HOLE;
            }
            return distanceToSeam <= DOORWAY_MASK_RADIUS
                    ? ReverseMaskPath.DOORWAY_UNCLOAKED : ReverseMaskPath.NONE;
        }
        if (isS2Active) {
            return openFactor > VolumetricRiftMath.CLOSED_OPEN
                    ? ReverseMaskPath.S2_APERTURE : ReverseMaskPath.NONE;
        }
        // S2 has not activated yet (mirage rows 0-1 still streaming/baking, or outside S2 radius):
        // VolumetricRiftState has no shell, so WarpGateMembraneRenderer renders all 293 physical
        // doorway cells unconditionally. Tint that exposed reverse doorway instead of skipping.
        return distanceToSeam <= DOORWAY_MASK_RADIUS
                ? ReverseMaskPath.DOORWAY_UNCLOAKED : ReverseMaskPath.NONE;
    }

    /**
     * The reverse-side red film, drawn in {@code AFTER_BLOCK_ENTITIES} right after
     * {@code RenderType.endGateway()} flushes into {@code minecraft:main} so it works identically
     * in Fast, Fancy and Fabulous graphics modes and stays occluded by nearer opaque geometry.
     *
     * <p>Forward ({@code cameraX <= slabX + 0.5}) draws nothing here: the aperture is left to the
     * restored End Gateway starfield doorway. Reverse covers the visible doorway at 60 % alpha.</p>
     */
    private static void renderReverseMask(RenderLevelStageEvent event) {
        if (!active(Minecraft.getInstance().level)) {
            return;
        }
        double cameraX = event.getCamera().getPosition().x;
        ReverseMaskPath path = resolveReverseMaskPath(
                BandRiftMode.current(),
                BandRiftVisualTuning.enabled(),
                seam != null,
                reverseSide,
                cameraX,
                cloakX,
                seamDistance,
                open,
                membraneFallback(),
                s2Active);
        switch (path) {
            case S2_APERTURE -> {
                boolean rendered;
                try (BandRiftRenderState guard = new BandRiftRenderState()) {
                    guard.applyMembrane();
                    rendered = BandFarSkyRenderer.render(event);
                }
                if (!rendered) {
                    renderDoorwayMask(event, true);
                }
            }
            case DOORWAY_UNCLOAKED -> renderDoorwayMask(event, true);
            case MEMBRANE_HOLE -> renderDoorwayMask(event, false);
            case NONE, OFF_FORWARD, INSIDE_WALL -> {
            }
        }
    }

    private static void bindRiftUniforms(ShaderInstance shader) {
        if (shader == cachedRift) {
            return;
        }
        cachedRift = shader;
        riftExtent = shader.getUniform("RiftExtent");
        riftOpen = shader.getUniform("RiftOpen");
        riftFx = shader.getUniform("RiftFx");
        riftTint = shader.getUniform("RiftTint");
        if (riftExtent == null || riftOpen == null || riftFx == null || riftTint == null) {
            if (!loggedMissingUniforms) {
                loggedMissingUniforms = true;
                LOGGER.warn("[bandrift] band_rift uniforms missing (RiftExtent={} RiftOpen={} RiftFx={} RiftTint={}); "
                                + "the membrane will render with the JSON defaults",
                        riftExtent != null, riftOpen != null, riftFx != null, riftTint != null);
            }
        }
    }

    @Nullable
    private static VertexBuffer membraneMesh() {
        if (membraneMesh != null) {
            return membraneMesh;
        }
        BandRiftGeometry.Mesh mesh = BandRiftGeometry.build(
                OakTrackCorridor.VAULT_FLOOR_DY, OakTrackCorridor.VAULT_APEX_DY);
        if (mesh.isEmpty()) {
            return null;
        }
        BufferBuilder builder = Tesselator.getInstance().begin(
                VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX_COLOR);
        for (int i = 0; i < mesh.vertexCount(); i++) {
            BandRiftGeometry.Vertex vertex = mesh.vertex(i);
            builder.addVertex(0.0F, vertex.yBlocks(), vertex.zBlocks())
                    .setUv(vertex.u(), vertex.v())
                    .setColor(255, 255, 255, 255);
        }
        MeshData data = builder.build();
        if (data == null) {
            return null;
        }
        VertexBuffer created = new VertexBuffer(VertexBuffer.Usage.STATIC);
        created.bind();
        try {
            created.upload(data);
        } finally {
            VertexBuffer.unbind();
        }
        membraneMesh = created;
        return created;
    }

    private static boolean realChunksReady(ClientLevel level, int slabX, double cameraX) {
        int direction = cameraX >= slabX ? -1 : 1;
        int chunkZ = OakTrackCorridor.CORRIDOR_Z >> 4;
        return level.getChunkSource().hasChunk((slabX + direction * 16) >> 4, chunkZ)
                && level.getChunkSource().hasChunk((slabX + direction * 32) >> 4, chunkZ);
    }

    // ---- glitch pass -------------------------------------------------------------------------

    private static void renderGlitch() {
        if (BandRiftMode.current() == BandRiftMode.LEGACY || !BandRiftVisualTuning.enabled()) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (!active(minecraft.level) || seam == null) {
            // Item 13: the latch belongs to a live seam. Without one (respawn across a seam,
            // teleport, dimension change) the glitch pass must never paint the last frame — the
            // whole screen kept a white CRT-static overlay until logout. clearSeam also zeroes
            // these; this is the belt-and-braces gate for paths that never reach it.
            lastBurst = 0.0;
            lastFlash = 0.0;
            lastIntensity = 0.0;
            manualPulse = 0.0;
            return;
        }
        double intensity = lastIntensity;
        double flash = lastFlash;
        if (intensity <= 0.001 && flash <= 0.001) {
            return;
        }
        ShaderInstance shader = BandRiftShaders.glitch();
        if (shader == null) {
            return;
        }
        int width = minecraft.getMainRenderTarget().width;
        int height = minecraft.getMainRenderTarget().height;
        VertexBuffer quad = glitchQuad();
        if (width <= 0 || height <= 0 || quad == null || !ensureScreenTarget(width, height)) {
            return;
        }
        bindGlitchUniforms(shader);
        int levelFramebuffer = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int previousRead = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int previousDraw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        try (BandRiftRenderState guard = new BandRiftRenderState()) {
            guard.applyGlitch();
            try {
                GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, levelFramebuffer);
                GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, screenFramebuffer);
                GlStateManager._glBlitFrameBuffer(0, 0, width, height, 0, 0, width, height,
                        GL11.GL_COLOR_BUFFER_BIT, GL11.GL_NEAREST);
                GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, levelFramebuffer);
                RenderSystem.viewport(0, 0, width, height);
                set1(glitchIntensity, (float) intensity);
                set1(glitchFlash, (float) flash);
                shader.setDefaultUniforms(VertexFormat.Mode.QUADS, IDENTITY, IDENTITY, minecraft.getWindow());
                if (shader.COLOR_MODULATOR != null) {
                    shader.COLOR_MODULATOR.set(1.0F, 1.0F, 1.0F, 1.0F);
                }
                if (shader.SCREEN_SIZE != null) {
                    shader.SCREEN_SIZE.set((float) width, (float) height);
                }
                shader.setSampler("Sampler0", screenTexture);
                shader.apply();
                try {
                    quad.bind();
                    try {
                        quad.draw();
                    } finally {
                        VertexBuffer.unbind();
                    }
                } finally {
                    shader.clear();
                }
            } finally {
                GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, previousRead);
                GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, previousDraw);
            }
        }
    }

    private static void bindGlitchUniforms(ShaderInstance shader) {
        if (shader == cachedGlitch) {
            return;
        }
        cachedGlitch = shader;
        glitchIntensity = shader.getUniform("Intensity");
        glitchFlash = shader.getUniform("Flash");
        if (glitchIntensity == null || glitchFlash == null) {
            LOGGER.warn("[bandrift] band_glitch uniforms missing (Intensity={} Flash={})",
                    glitchIntensity != null, glitchFlash != null);
        }
    }

    private static boolean ensureScreenTarget(int width, int height) {
        if (screenTexture != -1 && screenWidth == width && screenHeight == height) {
            return true;
        }
        releaseScreenTarget();
        int previousActive = GlStateManager._getActiveTexture();
        GlStateManager._activeTexture(GL13.GL_TEXTURE0);
        int previousTexture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        screenTexture = GlStateManager._genTexture();
        GlStateManager._bindTexture(screenTexture);
        GlStateManager._texImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, width, height, 0,
                GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, (IntBuffer) null);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        GlStateManager._bindTexture(previousTexture);
        GlStateManager._activeTexture(previousActive);

        screenFramebuffer = GlStateManager.glGenFramebuffers();
        int previousDraw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, screenFramebuffer);
        GlStateManager._glFramebufferTexture2D(GL30.GL_DRAW_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0,
                GL11.GL_TEXTURE_2D, screenTexture, 0);
        int status = GlStateManager.glCheckFramebufferStatus(GL30.GL_DRAW_FRAMEBUFFER);
        GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, previousDraw);
        if (status != GL30.GL_FRAMEBUFFER_COMPLETE) {
            LOGGER.warn("[bandrift] colour copy target incomplete (status 0x{}), crossing effect disabled",
                    Integer.toHexString(status));
            releaseScreenTarget();
            return false;
        }
        screenWidth = width;
        screenHeight = height;
        return true;
    }

    private static void releaseScreenTarget() {
        if (screenTexture != -1) {
            GlStateManager._deleteTexture(screenTexture);
            screenTexture = -1;
        }
        if (screenFramebuffer != -1) {
            GlStateManager._glDeleteFramebuffers(screenFramebuffer);
            screenFramebuffer = -1;
        }
        screenWidth = 0;
        screenHeight = 0;
    }

    private static VertexBuffer glitchQuad() {
        if (glitchQuad != null) {
            return glitchQuad;
        }
        BufferBuilder builder = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        builder.addVertex(-1.0F, -1.0F, 0.0F).setUv(0.0F, 0.0F).setColor(255, 255, 255, 255);
        builder.addVertex(1.0F, -1.0F, 0.0F).setUv(1.0F, 0.0F).setColor(255, 255, 255, 255);
        builder.addVertex(1.0F, 1.0F, 0.0F).setUv(1.0F, 1.0F).setColor(255, 255, 255, 255);
        builder.addVertex(-1.0F, 1.0F, 0.0F).setUv(0.0F, 1.0F).setColor(255, 255, 255, 255);
        MeshData data = builder.build();
        if (data == null) {
            return null;
        }
        glitchQuad = new VertexBuffer(VertexBuffer.Usage.STATIC);
        glitchQuad.bind();
        try {
            glitchQuad.upload(data);
        } finally {
            VertexBuffer.unbind();
        }
        return glitchQuad;
    }

    // ---- audio / tint / helpers --------------------------------------------------------------

    private static void playCrossing(ClientLevel level, int slabX) {
        double x = slabX + 0.5;
        double y = OakTrackCorridor.TRACK_Y + 0.5;
        double z = OakTrackCorridor.CORRIDOR_Z + 0.5;
        level.playLocalSound(x, y, z, SoundEvents.PORTAL_TRIGGER, SoundSource.AMBIENT, 0.55F, 0.72F, false);
        level.playLocalSound(x, y, z, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.AMBIENT, 0.35F, 1.35F, false);
    }

    /** Glow colour of the far band, reused by the shell rim and the far sky. */
    private static float[] glowForLane(@Nullable String lane) {
        switch (lane == null ? "" : lane) {
            case "nether" -> tint(1.00F, 0.45F, 0.22F);
            case "underground" -> tint(0.95F, 0.62F, 0.24F);
            case "end" -> tint(0.72F, 0.45F, 1.00F);
            case "deeperdarker" -> tint(0.45F, 0.35F, 1.00F);
            case "twilight" -> tint(0.55F, 1.00F, 0.72F);
            case "starlight" -> tint(1.00F, 0.88F, 0.55F);
            case "voidscape" -> tint(0.62F, 0.35F, 1.00F);
            case "aether" -> tint(0.85F, 0.95F, 1.00F);
            default -> tint(0.42F, 0.78F, 1.00F);
        }
        return TINT;
    }

    /** Near-band tint for the membrane (the band the player is standing in). */
    private static void updateTint() {
        String lane = ClientBandLane.lane();
        glowForLane(lane);
    }

    private static void tint(float red, float green, float blue) {
        TINT[0] = red;
        TINT[1] = green;
        TINT[2] = blue;
    }

    private static double approachSpeed(double velocity, double offset) {
        if (offset == 0.0) {
            return Math.abs(velocity);
        }
        return Math.max(0.0, velocity * Math.signum(offset));
    }

    private static double measureVelocity(double cameraX, double dt) {
        if (Double.isNaN(lastCameraX)) {
            lastCameraX = cameraX;
            return 0.0;
        }
        double instant = dt > 0.0 ? (cameraX - lastCameraX) / dt : velocityX;
        lastCameraX = cameraX;
        if (!Double.isFinite(instant)) {
            return velocityX;
        }
        instant = Mth.clamp(instant, -MAX_TRACK_SPEED, MAX_TRACK_SPEED);
        velocityX += (instant - velocityX) * Math.min(1.0, dt * VELOCITY_RESPONSE);
        return velocityX;
    }

    private static void updateFrameDelta() {
        long now = System.nanoTime();
        double dt = lastFrameNanos == 0L ? 0.0 : (now - lastFrameNanos) / 1_000_000_000.0;
        lastFrameNanos = now;
        frameDt = BandRiftSpring.sanitizeDt(dt);
    }

    private static boolean active(@Nullable ClientLevel level) {
        return level != null
                && level.dimension().equals(DimBlendRegistries.ROTATING_LEVEL)
                && ClientBandProgress.bandSize() > 0;
    }

    private static void clearSeam() {
        seam = null;
        seamDistance = 0.0;
        playerOpen = 0.0;
        sableOpen = 0.0;
        open = 0.0;
        solid = 0.0;
        glitch = 0.0;
        fade = 0.0;
        s2Active = false;
        sableBox = null;
        reverseSide = false;
        frameCameraX = Double.NaN;
        // Item 13: the latch is part of the seam. A respawn/teleport across a seam leaves
        // burst = flash = 1 with no seam at all; if these are not zeroed here, the glitch pass
        // keeps painting the last frame until logout.
        lastBurst = 0.0;
        lastFlash = 0.0;
        lastIntensity = 0.0;
        manualPulse = 0.0;
        SPRING.resetOpening();
        SABLE_SPRING.resetOpening();
        SABLE_REVERSE_SPRING.resetOpening();
        sableReverse = false;
        sableReverseBoxId = 0L;
        sableSpring = SABLE_SPRING;
        VolumetricRiftState.deactivate();
    }

    private static void resetTransient() {
        clearSeam();
        SPRING.reset();
        SABLE_SPRING.reset();
        SABLE_REVERSE_SPRING.reset();
        lastSableCentreX = Double.NaN;
        lastSableId = 0L;
        sableReverse = false;
        sableReverseBoxId = 0L;
        sableSpring = SABLE_SPRING;
    }

    /**
     * Client-bus hook for {@code ClientPlayerNetworkEvent.Clone}: a same-dimension respawn keeps
     * the same {@code ClientLevel}, so nothing else in this class notices it. The player object is
     * replaced at a possibly very different X, which used to fire a crossing burst through the
     * whole world and then latch a full-screen glitch with no seam to clear it.
     *
     * <p>Registered by the integrator on the core client event bus (Wave 2); kept public so the
     * wiring stays a one-liner and so the reset can be exercised from a command in verification.</p>
     */
    public static void onPlayerClone() {
        resetTransient();
    }

    private static void closeMeshes() {
        if (membraneMesh != null) {
            membraneMesh.close();
            membraneMesh = null;
        }
        if (glitchQuad != null) {
            glitchQuad.close();
            glitchQuad = null;
        }
        BandFarSkyRenderer.close();
        BandLightTexture.close();
        releaseScreenTarget();
        cachedRift = null;
        cachedGlitch = null;
    }

    private static void reset() {
        resetTransient();
        // Both events that reach this run on the client thread, i.e. the render thread: GL
        // deletes are safe here and cannot leak until the next level loads.
        closeMeshes();
        lastCameraX = Double.NaN;
        velocityX = 0.0;
        lastFrameNanos = 0L;
        frameDt = 0.0;
        manualOpen = -1.0;
        manualPulse = 0.0;
        lastBurst = 0.0;
        lastFlash = 0.0;
        lastIntensity = 0.0;
        lastStageNanos = 0;
        sableRiding = false;
        sableBoxMinX = 0.0F;
        sableBoxMaxX = 0.0F;
        // The synced force-loaded sub-level set belongs to the connection that just went away.
        ClientForceLoadedSables.reset();
        java.util.Arrays.fill(FRAME_MICROS, 0.0F);
        frameCursor = 0;
    }

    private static void recordFrameMicros(float micros) {
        FRAME_MICROS[frameCursor] = micros;
        frameCursor = (frameCursor + 1) % FRAME_HISTORY;
    }

    private static double averageMicros() {
        double sum = 0.0;
        int count = 0;
        for (float value : FRAME_MICROS) {
            if (value > 0.0F) {
                sum += value;
                count++;
            }
        }
        return count == 0 ? 0.0 : sum / count;
    }

    private static double maxMicros() {
        double max = 0.0;
        for (float value : FRAME_MICROS) {
            max = Math.max(max, value);
        }
        return max;
    }

    /** Lazily loaded Sable bridge: the companion jar is JiJ'd, but Sable itself is optional. */
    private static boolean sableTrackedBox(@Nullable LocalPlayer player) {
        sableRiding = false;
        if (player == null || !player.isAlive()) {
            return false;
        }
        if (!SableBridge.present()) {
            return false;
        }
        if (!SableBridge.boxX(player, SABLE_BOX_X)) {
            return false;
        }
        sableRiding = true;
        sableBoxMinX = SABLE_BOX_X[0];
        sableBoxMaxX = SABLE_BOX_X[1];
        return true;
    }

    private static String sableStatus() {
        if (!SableBridge.present()) {
            return "absent";
        }
        if (!sableRiding) {
            return "not-riding";
        }
        return String.format(Locale.ROOT, "riding x=%.1f..%.1f", sableBoxMinX, sableBoxMaxX);
    }

    /**
     * One line for the Sable <em>trigger</em> (not the ridden box): how many force-loaded sub-levels
     * the client knows about, which one the secondary aperture is currently riding and which of its
     * two windows is open.
     */
    private static String sableTriggerLine() {
        ClientForceLoadedSables.Box box = sableBox;
        int slabX = seam == null ? 0 : seam.slabX();
        return String.format(Locale.ROOT, "sableTrigger=%s spring=%.3f window=%s(%s) %s",
                ClientForceLoadedSables.size(),
                sableOpen,
                sableSpring.profile().id(),
                sableReverse ? "past" : "approaching",
                box == null ? "no box in window"
                        : String.format(Locale.ROOT, "box=%d x=%.1f..%.1f boxYZ=%.1f,%.1f gap=%.1f",
                                box.id(), box.minX(), box.maxX(), box.centerY(), box.centerZ(),
                                box.gapToWall(slabX)));
    }

    private static String visualStatus() {
        BandRiftVisualTuning.State state = BandRiftVisualTuning.state();
        return (state.enabled() ? "on" : "off") + "/r" + state.revision();
    }

    /** What the red film is doing this frame, so a capture can be checked against the side. */
    private static String redFilmStatus() {
        return resolveReverseMaskPath(
                BandRiftMode.current(),
                BandRiftVisualTuning.enabled(),
                seam != null,
                reverseSide,
                frameCameraX,
                cloakX,
                seamDistance,
                open,
                membraneFallback(),
                s2Active).label();
    }

    private static void set1(@Nullable Uniform uniform, float value) {
        if (uniform != null) {
            uniform.set(value);
        }
    }

    private static void set2(@Nullable Uniform uniform, float first, float second) {
        if (uniform != null) {
            uniform.set(first, second);
        }
    }

    private static void set4(@Nullable Uniform uniform, float first, float second, float third, float fourth) {
        if (uniform != null) {
            uniform.set(first, second, third, fourth);
        }
    }

    /**
     * The only class that touches Sable companion types; loaded on first use, behind the
     * {@code ModList} check, so a pack without Sable never initialises it.
     */
    private static final class SableBridge {
        private static boolean checked;
        private static boolean present;

        private SableBridge() {
        }

        static boolean present() {
            if (!checked) {
                ModList mods = ModList.get();
                if (mods == null) {
                    return false;
                }
                present = mods.isLoaded("sable");
                checked = true;
            }
            return present;
        }

        static boolean boxX(LocalPlayer player, float[] out) {
            dev.ryanhcode.sable.companion.SubLevelAccess subLevel =
                    dev.ryanhcode.sable.companion.SableCompanion.INSTANCE.getTrackingOrVehicleSubLevel(player);
            // The interface returns SubLevelAccess; only a real SubLevel knows its world box. Go
            // through toMojang() (public AABB fields) rather than assuming minX()/maxX() accessors.
            if (!(subLevel instanceof dev.ryanhcode.sable.sublevel.SubLevel level)) {
                return false;
            }
            net.minecraft.world.phys.AABB box = level.boundingBox().toMojang();
            out[0] = (float) box.minX;
            out[1] = (float) box.maxX;
            return true;
        }
    }
}
