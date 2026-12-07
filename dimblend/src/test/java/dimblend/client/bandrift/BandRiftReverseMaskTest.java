package dimblend.client.bandrift;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.TestSourceTree;
import java.io.IOException;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;
import org.lwjgl.opengl.GL13;
import org.junit.jupiter.api.Test;

/**
 * Regression tests for the reverse-side red-mask fix (Stage 4 RCA):
 * <ul>
 *   <li>forward ({@code +X}) never draws the red film;</li>
 *   <li>reverse ({@code -X}) draws 60 % red film in S2 active, S2 warm-up ({@code !s2Active}),
 *       and membrane fallback;</li>
 *   <li>the flat doorway/membrane reverse mask plane sits strictly in front of the
 *       {@code warp_gate} east face ({@code slabX + 1.0}) so {@code GL_LEQUAL} never rejects it
 *       behind the gateway itself;</li>
 *   <li>{@code bandRiftVisual = false} (item 10) and {@link BandRiftMode#LEGACY} always turn it
 *       off cleanly;</li>
 *   <li>{@code renderReverseMask} runs in {@code AFTER_BLOCK_ENTITIES} (before Fabulous
 *       {@code transparencyChain.process} wipes the main depth buffer) while {@code renderGlitch}
 *       stays in {@code AFTER_LEVEL}.</li>
 * </ul>
 */
class BandRiftReverseMaskTest {
    private static final int SLAB_X = 4096;
    private static final double REVERSE_CAM_X = 4102.5;
    private static final double FORWARD_CAM_X = 4090.5;
    private static final double REVERSE_CLOAK_X = VolumetricRiftMath.cloakPlaneX(SLAB_X, REVERSE_CAM_X);
    private static final double FORWARD_CLOAK_X = VolumetricRiftMath.cloakPlaneX(SLAB_X, FORWARD_CAM_X);

    @Test
    void removingAReverseSableCannotReopenPassageFromTheParkedForwardSpring() {
        var box = new ClientForceLoadedSables.Box(7, 4094, 4100, 66, 0);
        var forward = new BandRiftSpring(BandRiftSpring.SABLE);
        var reverse = new BandRiftSpring(BandRiftSpring.SABLE_REVERSE);
        forward.forceOpen(1);
        assertEquals(1.0, BandRiftRenderer.sableAperture(box, forward.openFactor(), 1).open());
        reverse.forceOpen(0);
        assertEquals(0.0, BandRiftRenderer.sableAperture(box, reverse.openFactor(), 1).open());
        var removed = BandRiftRenderer.sableAperture(null, forward.openFactor(), 1);
        assertEquals(VolumetricRiftMath.Aperture.NONE, removed);
        assertFalse(Math.max(0.0, removed.open()) > VolumetricRiftMath.CLOSED_OPEN,
                "when row 1 is delayed the removed box gives no passageReady opening");
    }

    @Test
    void restoringThePassRecoversEachTouchedBindingAndItsEntryActiveUnit() {
        class Units implements BandRiftRenderState.TextureUnits {
            final Map<Integer, Integer> bindings = new HashMap<>();
            int selected;
            public int active() { return selected; }
            public int binding() { return bindings.get(selected); }
            public void select(int unit) { selected = unit; }
            public void bind(int texture) { bindings.put(selected, texture); }
        }
        for (int entry : new int[]{GL13.GL_TEXTURE0, GL13.GL_TEXTURE1, GL13.GL_TEXTURE3}) {
            Units gl = new Units();
            var original = Map.of(GL13.GL_TEXTURE0, 10, GL13.GL_TEXTURE1, 21, GL13.GL_TEXTURE3, 33);
            gl.bindings.putAll(original);
            gl.select(entry);
            var saved = BandRiftRenderState.TextureBindings.capture(gl);
            assertEquals(entry, gl.active());
            gl.bind(0);
            gl.select(GL13.GL_TEXTURE1);
            gl.bind(91);
            gl.select(GL13.GL_TEXTURE0);
            gl.bind(90);
            saved.restore(gl);
            assertEquals(entry, gl.active());
            assertEquals(original, gl.bindings);
        }
    }

    @Test
    void farDrawCountersRestartAtTheNextFrame() {
        VolumetricRiftState.beginFarFrame();
        VolumetricRiftState.noteFarDraw();
        VolumetricRiftState.noteFarDraw();
        VolumetricRiftState.endFarFrame();
        assertEquals(2, VolumetricRiftState.farDrawsThisFrame());
        VolumetricRiftState.beginFarFrame();
        VolumetricRiftState.endFarFrame();
        assertEquals(0, VolumetricRiftState.farDrawsThisFrame());
    }

    @Test
    void stage4ReverseWhileS2IsWarmingUpStillDrawsDoorwayRedFilm() {
        // Exact Stage 4 pose (4102.5, 66.0, 0.5) during the mirage warm-up window when s2Active
        // is still false and WarpGateMembraneRenderer renders all 293 physical doorway cells.
        BandRiftRenderer.ReverseMaskPath path = BandRiftRenderer.resolveReverseMaskPath(
                BandRiftMode.RIFT, true, true, true,
                REVERSE_CAM_X, REVERSE_CLOAK_X, 6.5, 1.0,
                false, false);
        assertEquals(BandRiftRenderer.ReverseMaskPath.DOORWAY_UNCLOAKED, path);
        assertTrue(path.drawsRedFilm());
        assertEquals("doorway(0.60)", path.label());

        // Even at 50 blocks out (open == 0) while !s2Active, the uncloaked physical gateway is
        // still visible out to 256 blocks and must carry the reverse warning film.
        assertEquals(BandRiftRenderer.ReverseMaskPath.DOORWAY_UNCLOAKED,
                BandRiftRenderer.resolveReverseMaskPath(
                        BandRiftMode.RIFT, true, true, true,
                        SLAB_X + 50.0, REVERSE_CLOAK_X, 50.0, 0.0,
                        false, false));
        // Past TheEndGatewayRenderer's 256-block view distance there is no gateway to tint.
        assertEquals(BandRiftRenderer.ReverseMaskPath.NONE,
                BandRiftRenderer.resolveReverseMaskPath(
                        BandRiftMode.RIFT, true, true, true,
                        SLAB_X + 260.0, REVERSE_CLOAK_X, 260.0, 0.0,
                        false, false));
    }

    @Test
    void reverseWithActiveS2UsesApertureRedFilmOnlyWhenOpen() {
        BandRiftRenderer.ReverseMaskPath openPath = BandRiftRenderer.resolveReverseMaskPath(
                BandRiftMode.RIFT, true, true, true,
                REVERSE_CAM_X, REVERSE_CLOAK_X, 6.5, 1.0,
                false, true);
        assertEquals(BandRiftRenderer.ReverseMaskPath.S2_APERTURE, openPath);
        assertTrue(openPath.drawsRedFilm());
        assertEquals("s2(0.60)", openPath.label());

        // Once S2 is active and the aperture is closed, mirage hides the whole wall and
        // WarpGateMembraneRenderer draws zero cells, so no red film is drawn.
        BandRiftRenderer.ReverseMaskPath closedPath = BandRiftRenderer.resolveReverseMaskPath(
                BandRiftMode.RIFT, true, true, true,
                SLAB_X + 60.0, REVERSE_CLOAK_X, 60.0, 0.0,
                false, true);
        assertEquals(BandRiftRenderer.ReverseMaskPath.NONE, closedPath);
        assertFalse(closedPath.drawsRedFilm());
    }

    @Test
    void forwardSideNeverDrawsRedFilmInAnyState() {
        for (boolean s2Active : new boolean[]{false, true}) {
            for (boolean fallback : new boolean[]{false, true}) {
                for (double open : new double[]{0.0, 0.5, 1.0}) {
                    BandRiftRenderer.ReverseMaskPath path = BandRiftRenderer.resolveReverseMaskPath(
                            BandRiftMode.RIFT, true, true, false,
                            FORWARD_CAM_X, FORWARD_CLOAK_X, 5.5, open,
                            fallback, s2Active);
                    assertEquals(BandRiftRenderer.ReverseMaskPath.OFF_FORWARD, path,
                            "forward must never tint (s2Active=" + s2Active + ", fallback=" + fallback + ")");
                    assertFalse(path.drawsRedFilm());
                    assertEquals("off(forward)", path.label());
                }
            }
        }
    }

    @Test
    void reverseMembraneFallbackCoversBothTornHoleAndUncloakedFarDoorway() {
        BandRiftRenderer.ReverseMaskPath torn = BandRiftRenderer.resolveReverseMaskPath(
                BandRiftMode.MEMBRANE, true, true, true,
                REVERSE_CAM_X, REVERSE_CLOAK_X, 6.5, 1.0,
                true, false);
        assertEquals(BandRiftRenderer.ReverseMaskPath.MEMBRANE_HOLE, torn);
        assertTrue(torn.drawsRedFilm());
        assertEquals("membrane(0.60)", torn.label());

        // Closed or beyond MEMBRANE_RADIUS: VolumetricRiftState has no shell so the raw gateway is
        // drawn; doorway mask still tints it up to 256 blocks.
        assertEquals(BandRiftRenderer.ReverseMaskPath.DOORWAY_UNCLOAKED,
                BandRiftRenderer.resolveReverseMaskPath(
                        BandRiftMode.MEMBRANE, true, true, true,
                        SLAB_X + 60.0, REVERSE_CLOAK_X, 60.0, 0.0,
                        true, false));
        assertEquals(BandRiftRenderer.ReverseMaskPath.DOORWAY_UNCLOAKED,
                BandRiftRenderer.resolveReverseMaskPath(
                        BandRiftMode.MEMBRANE, true, true, true,
                        SLAB_X + 120.0, REVERSE_CLOAK_X, 120.0, 1.0,
                        true, false));
    }

    @Test
    void visualToggleOffLegacyModeNoSeamAndInsideWallNeverDrawRedFilm() {
        // Item 10: bandRiftVisual = false turns off the red mask in every state.
        for (boolean s2Active : new boolean[]{false, true}) {
            for (boolean fallback : new boolean[]{false, true}) {
                BandRiftRenderer.ReverseMaskPath off = BandRiftRenderer.resolveReverseMaskPath(
                        BandRiftMode.RIFT, false, true, true,
                        REVERSE_CAM_X, REVERSE_CLOAK_X, 6.5, 1.0,
                        fallback, s2Active);
                assertEquals(BandRiftRenderer.ReverseMaskPath.NONE, off);
                assertFalse(off.drawsRedFilm());
            }
        }
        // LEGACY mode never draws.
        assertEquals(BandRiftRenderer.ReverseMaskPath.NONE,
                BandRiftRenderer.resolveReverseMaskPath(
                        BandRiftMode.LEGACY, true, true, true,
                        REVERSE_CAM_X, REVERSE_CLOAK_X, 6.5, 1.0,
                        false, true));
        // No seam never draws.
        assertEquals(BandRiftRenderer.ReverseMaskPath.NONE,
                BandRiftRenderer.resolveReverseMaskPath(
                        BandRiftMode.RIFT, true, false, true,
                        REVERSE_CAM_X, REVERSE_CLOAK_X, 6.5, 1.0,
                        false, true));
        // Inside the wall/cloak sliver (slabX + 0.5 .. slabX + 1.04) never stamps red.
        for (double insideX : new double[]{SLAB_X + 0.6, SLAB_X + 1.0, SLAB_X + 1.04}) {
            BandRiftRenderer.ReverseMaskPath inside = BandRiftRenderer.resolveReverseMaskPath(
                    BandRiftMode.RIFT, true, true, true,
                    insideX, REVERSE_CLOAK_X, insideX - SLAB_X, 1.0,
                    false, true);
            assertEquals(BandRiftRenderer.ReverseMaskPath.INSIDE_WALL, inside);
            assertFalse(inside.drawsRedFilm());
        }
    }

    @Test
    void reverseMembranePlaneSitsStrictlyInFrontOfWarpGateEastFace() {
        double gatewayEastFaceX = SLAB_X + VolumetricRiftMath.WALL_THICKNESS;
        double planeX = BandRiftRenderer.reverseMembranePlaneX(SLAB_X, REVERSE_CAM_X);
        assertEquals(SLAB_X + 1.04, planeX, 1.0E-9);
        assertTrue(planeX > gatewayEastFaceX,
                "reverse red-film plane (" + planeX + ") must sit strictly east of the warp_gate "
                        + "east face (" + gatewayEastFaceX + ") so GL_LEQUAL never rejects it behind the gate");
        assertTrue(planeX < REVERSE_CAM_X,
                "nearer blocks/rails/carriages between camera and planeX must still occlude the film");
        assertEquals(0.60F, BandRiftRenderer.REVERSE_MASK_ALPHA, 1.0E-6F);
    }

    @Test
    void shaderAndStageContractsMatchFabulousAndUncloakedFixes() throws IOException {
        String bandRiftFsh = Files.readString(
                TestSourceTree.mainFile("resources/assets/dimblend/shaders/core/band_rift.fsh"));
        assertTrue(bandRiftFsh.contains("RiftOpen.y < -0.5 || tear < solid"),
                "band_rift.fsh must tint the full doorway when RiftOpen.y < -0.5 and the torn hole otherwise");
        assertTrue(bandRiftFsh.contains("vec4(0.86, 0.055, 0.045, -layerAlpha) * ColorModulator"),
                "band_rift.fsh must preserve 60% alpha reverse film output");

        String renderer = Files.readString(
                TestSourceTree.mainFile("java/dimblend/client/bandrift/BandRiftRenderer.java"));
        int afterBe = renderer.indexOf("RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES");
        int afterLevel = renderer.indexOf("RenderLevelStageEvent.Stage.AFTER_LEVEL");
        int maskCall = renderer.indexOf("renderReverseMask(event);", afterBe);
        int glitchCall = renderer.indexOf("renderGlitch();", afterLevel);
        assertTrue(afterBe > 0 && afterLevel > afterBe, "stages must be ordered in onRenderLevelStage");
        assertTrue(maskCall > afterBe && maskCall < afterLevel,
                "renderReverseMask must run in AFTER_BLOCK_ENTITIES before Fabulous transparencyChain wipes depth");
        assertTrue(glitchCall > afterLevel,
                "renderGlitch must remain in AFTER_LEVEL");
    }
}
