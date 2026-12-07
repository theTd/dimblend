package dimblend.client.bandrift;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.TestSourceTree;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * The Sodium injection is string surgery against a shader we cannot compile here, so its anchors
 * are pinned on synthetic sources that carry exactly the text Sodium emits. The section-centre
 * varying is the piece that fixed the coplanar seam wall, so both vertex paths and the fragment
 * side test are covered in their own case.
 */
class SodiumRiftShaderSourceTest {

    /** {@code sodium:blocks/block_layer_opaque.vsh} after import expansion, primary anchor. */
    private static final String VERTEX_PRIMARY = """
            #version 330 core
            #import <sodium:blocks/base.vsh>
            out vec4 v_Color;
            void main() {
                _vert_init();
                vec3 position = _vert_position + translation;
                gl_Position = u_ProjMat * u_ModelViewMat * vec4(position, 1.0);
                v_Color = _vert_color;
            }
            """;

    /** Same shader after Veil's AST rewriter moved the position expression. */
    private static final String VERTEX_REWRITTEN = """
            #version 330 core
            out vec4 v_Color;
            void main() {
                _vert_init();
                vec4 pos = vec4(_vert_position, 1.0);
                gl_Position = u_ProjMat * u_ModelViewMat * pos;
                v_Color = _vert_color;
            }
            """;

    private static final String FRAGMENT = """
            #version 330 core
            #import <sodium:blocks/base.fsh>
            in vec3 v_WorldRel;
            out vec4 fragColor;
            void main() {
                vec4 color = _vert_color;
                fragColor = _linearFog(color, v_FragDistance, u_FogColor, u_FogStart, u_FogEnd);
            }
            """;

    @Test
    void primaryVertexAnchorDeclaresAndAssignsTheFlatSectionCenter() {
        String injected = SodiumRiftShaderSource.inject(true, VERTEX_PRIMARY);
        assertNotNull(injected, "the primary anchor must always be found");
        assertTrue(injected.contains("flat out vec3 v_SectionCenter;"),
                "vertex declaration must carry the flat varying");
        assertTrue(injected.contains("v_SectionCenter = translation + vec3(8.0);"),
                "primary path anchors the section centre on the draw translation");
        assertTrue(SodiumRiftShaderSource.injected(injected), "marker present for idempotency");
        assertTrue(injected.indexOf("v_SectionCenter = translation") < injected.indexOf("gl_Position"),
                "the assignment must land before the vertex is projected");
    }

    @Test
    void veilRewrittenVertexFallsBackWithItsOwnSectionCenter() {
        String injected = SodiumRiftShaderSource.inject(true, VERTEX_REWRITTEN);
        assertNotNull(injected, "gl_Position inside main() is the fallback anchor");
        assertTrue(injected.contains("flat out vec3 v_SectionCenter;"));
        assertTrue(injected.contains("vec3 dimblendTrans = u_RegionOffset + _get_draw_translation(_draw_id);"));
        assertTrue(injected.contains("v_SectionCenter = dimblendTrans + vec3(8.0); // dimblend:rift-mask v2"),
                "fallback must keep the same section-centre semantics");
        assertTrue(injected.indexOf("v_SectionCenter = dimblendTrans") < injected.indexOf("gl_Position"),
                "the fallback assignment must precede gl_Position, not sit at the top of main()");
    }

    @Test
    void fragmentUsesTheSectionCentreSideTest() {
        String injected = SodiumRiftShaderSource.inject(false, FRAGMENT);
        assertNotNull(injected);
        assertTrue(injected.contains("flat in vec3 v_SectionCenter;"));
        assertTrue(injected.contains(
                        "float dimblendSecDiff = v_SectionCenter.x * u_RiftPlane.x - u_RiftPlane.w;"),
                "u_RiftPlane.yz carries the second aperture centre, so only .x may be used as a normal");
        assertTrue(injected.contains(
                        ": (v_WorldRel.x * u_RiftPlane.x < u_RiftPlane.w);"),
                "the per-fragment fallback multiplies the nominal normal too, never dots it");
        assertTrue(injected.contains("abs(dimblendSecDiff) >= 7.5"),
                "the same 7.5-block margin as VolumetricRiftMath.SECTION_CENTER_MARGIN");
        assertTrue(injected.contains("dimblendRiftKeeps(u_RiftMode, dimblendNear, dimblendRift.x > 0.5)"));
        assertEquals(7.5F, VolumetricRiftMath.SECTION_CENTER_MARGIN, 1.0E-6F);
    }

    @Test
    void bothTerrainPassesUseTheSameHalfOpenCameraRelativeZStrip() throws IOException {
        var window = new dimblend.client.mirage.MirageDisplayWindow(-4, 4);
        VolumetricRiftState.setDisplayWindow(window, 0.5);
        try {
            for (int mode : new int[]{VolumetricRiftMath.MODE_NEAR_REAL, VolumetricRiftMath.MODE_NEAR_MIRAGE}) {
                VolumetricRiftState.setMode(mode);
                assertEquals(-64.5f, VolumetricRiftState.style()[0]);
                assertEquals(79.5f, VolumetricRiftState.style()[1]);
            }
            String real = SodiumRiftShaderSource.inject(false, FRAGMENT);
            assertNotNull(real);
            assertTrue(real.contains("v_WorldRel.z >= u_RiftStyle.x && v_WorldRel.z < u_RiftStyle.y"));
            assertTrue(real.contains("(u_RiftMode != 1 || dimblendCovered)"));
            String mirage = Files.readString(TestSourceTree.mainFile("resources/assets/dimblend/shaders/core/mirage_terrain.fsh"));
            assertTrue(mirage.contains("u_RiftMode == 3 && (v_WorldRel.z < u_RiftStyle.x || v_WorldRel.z >= u_RiftStyle.y)"));
        } finally {
            VolumetricRiftState.deactivate();
        }
    }

    @Test
    void fragmentWithoutTheFogAnchorStillShipsTheMask() {
        String noFog = FRAGMENT.replace(
                "fragColor = _linearFog(color, v_FragDistance, u_FogColor, u_FogStart, u_FogEnd);",
                "fragColor = color;");
        assertFalse(SodiumRiftShaderSource.hasFragmentFogAnchor(noFog));
        String injected = SodiumRiftShaderSource.inject(false, noFog);
        assertNotNull(injected, "a cosmetic miss must not disable the mask");
        assertTrue(injected.contains("float dimblendSecDiff"));
    }

    @Test
    void bothVertexPathsAreAccepted() {
        assertTrue(SodiumRiftShaderSource.hasVertexPositionAnchor(VERTEX_PRIMARY));
        assertTrue(SodiumRiftShaderSource.hasVertexPositionAnchor(VERTEX_REWRITTEN));
        assertFalse(SodiumRiftShaderSource.hasVertexPositionAnchor("#version 330 core\nvoid main() { }\n"));
    }

    /**
     * The rift block exists in four copies (two GLSL files, the Sodium string surgery and the Java
     * mirror). The two GLSL functions are the functional half, so they must stay token-identical —
     * a divergence here shows up as the mirage terrain and the real chunks disagreeing on holes,
     * or the gateway doorway disagreeing with the mask that reveals it.
     */
    @Test
    void threeGlslCopiesShareOneEvalRift() throws IOException {
        List<Path> copies = riftCopies();
        String expectedEval = evalRift(Files.readString(copies.get(0)));
        String expectedHole = holeRift(Files.readString(copies.get(0)));
        for (Path copy : copies.subList(1, copies.size())) {
            String text = Files.readString(copy);
            assertEquals(expectedEval, evalRift(copy.toString(), text),
                    copy.getFileName() + " diverged from mirage_terrain.fsh");
            assertEquals(expectedHole, holeRift(copy.toString(), text),
                    copy.getFileName() + " diverged from mirage_terrain.fsh in dimblendRiftHole");
        }

        // Every copy must carry the tightened crack fringe, now inside the shared hole function.
        assertTrue(expectedHole.contains("float fringe = min(1.0, solidEdge + 0.14 * max(solidScale, 0.25));"),
                "every copy must carry the tightened crack fringe");
        assertTrue(expectedHole.contains("vec2 dimblendRiftHole(vec2 hitYZ, vec3 hitW, float wobble,"),
                "the hole is one function reused by both apertures");

        // The 07 fix: the aperture is resolved on the stationary mask plane, never on a 3D
        // ellipsoid whose front face slides forward with the camera.
        assertTrue(expectedEval.contains("float tPlane = u_RiftPlane.w / denom;"),
                "the aperture must be found by a ray/plane crossing on the mask plane");
        // D1: the plane normal is only ever ±X, and u_RiftPlane.yz now holds the second centre.
        assertTrue(expectedEval.contains("float denom = dir.x * u_RiftPlane.x;"),
                "the plane term must multiply the nominal normal, never dot with .xyz");
        assertFalse(expectedEval.contains("u_RiftPlane.xyz"),
                "dotting u_RiftPlane.xyz would read the second aperture centre as a normal");
        // D2: both apertures are evaluated and unioned, and either one being open is enough.
        assertTrue(expectedEval.contains(
                        "if (u_RiftCenter.w <= 0.002 && u_RiftCenter.x <= 0.002) {"),
                "the early-out must clear both holes, not just the primary one");
        assertTrue(expectedEval.contains("vec2 primary = dimblendRiftHole("));
        assertTrue(expectedEval.contains("vec2 secondary = dimblendRiftHole("));
        assertTrue(expectedEval.contains("if (max(primary.x, secondary.x) < 0.5) {"));
        // D1: silhouette only. A "just behind the plane" surface term tinted the whole wall.
        assertFalse(expectedEval.contains("surfRim"), "the red-wash surface term must stay deleted");
        assertTrue(expectedEval.contains("float silWidth = clamp(u_RiftCam.w * 0.20, 0.02, 0.30);"),
                "the silhouette width rides the existing rim-width uniform");
        assertFalse(expectedEval.contains("u_RiftRadii.xyz"),
                "the aperture must never be a depth-carrying ellipsoid again");
        assertFalse(expectedEval.contains("vec3 radii"),
                "no 3D radii anywhere in the eval: the mask is a flat hole on the plane");
    }

    @Test
    void javaMirrorMatchesTheShaderVocabulary() {
        // The Java copy is what the tests and the block-entity reveal run; a rename on either side
        // silently desynchronises the doorway from the hole it is supposed to sit in.
        assertEquals(1.15F, VolumetricRiftMath.APERTURE_LIMIT, 1.0E-6F);
        assertEquals(0.002F, VolumetricRiftMath.CLOSED_OPEN, 1.0E-6F);
        assertEquals(0.20F, VolumetricRiftMath.SOLID_EDGE_LOW, 1.0E-6F);
        assertEquals(0.95F, VolumetricRiftMath.SOLID_EDGE_HIGH, 1.0E-6F);
        assertEquals(0.45F, VolumetricRiftMath.RIM_WIDTH, 1.0E-6F);
        assertEquals(0.09F, VolumetricRiftMath.silhouetteWidth(VolumetricRiftMath.RIM_WIDTH), 1.0E-6F,
                "0.45 * 0.20 = 0.09 normalised radii, the same band the GLSL derives");
    }

    @Test
    void opaqueApertureUsesSharedMaskAndProjectedHitDepth() throws IOException {
        String shader = Files.readString(projectDir().resolve(
                "src/main/resources/assets/dimblend/shaders/core/band_far_sky.fsh"));
        String main = shader.substring(shader.indexOf("void main()"));
        assertTrue(main.contains("dimblendEvalRift(farPoint.xyz / farPoint.w)"));
        assertTrue(main.contains("clip.w <= 0.0 || abs(clip.z) > clip.w"));
        assertTrue(main.contains("gl_FragDepth = 0.5 * (clip.z / clip.w) + 0.5"));
        assertTrue(main.contains("fragColor = vec4(color, 1.0)"));
        // Item 6: the reverse warning film must stay translucent so the starfield doorway behind
        // it is still visible; the alpha is baked into the shader (no uniform, by design).
        assertTrue(main.contains("fragColor.a = 0.60;"),
                "the reverse film must resolve to 0.60 alpha after the opaque base assignment");
    }

    /**
     * P0 regression: a {@code @Inject(at = RETURN, cancellable = true)} + {@code setReturnValue}
     * pair on Sodium's {@code parseShader} does not just replace the value — Sponge Mixin treats
     * the cancellation as the end of the method, so every {@code RETURN} handler of lower priority
     * (e.g. {@code dimblend_antimoire}'s, or any other mod wrapping the parsed shader) is skipped.
     * The hook must therefore stay a MixinExtras {@code @ModifyReturnValue} that hands the original
     * value straight back whenever it has nothing to rewrite.
     */
    @Test
    void parserHookWrapsTheReturnValueInsteadOfCancellingIt() throws IOException {
        Path mixin = TestSourceTree.mainFile(
                "java/dimblend/mixin/sodium/ShaderParserInjectionMixin.java");
        Assumptions.assumeTrue(Files.isRegularFile(mixin), "source tree not available: " + mixin);
        String code = stripComments(Files.readString(mixin));

        assertTrue(code.contains("import com.llamalad7.mixinextras.injector.ModifyReturnValue;"),
                "the hook must be a MixinExtras @ModifyReturnValue");
        assertTrue(code.contains("@ModifyReturnValue("), "the injection annotation itself is required");
        // The descriptor is written as two concatenated literals in the source, so pin both halves.
        assertTrue(code.contains(
                        "parseShader(Ljava/lang/String;Lnet/caffeinemc/mods/sodium/client/gl/shader/ShaderConstants;)"),
                "the hook must target parseShader(String, ShaderConstants)");
        assertTrue(code.contains("Lnet/caffeinemc/mods/sodium/client/gl/shader/ShaderParser$ParsedShader;"),
                "the descriptor must resolve to the ParsedShader return type, not the void overload");
        assertTrue(code.contains("private static ShaderParser.ParsedShader dimblend$injectRiftMask("),
                "the handler must return the parsed shader directly");

        assertFalse(code.contains("cancellable"),
                "cancellable RETURN injections short-circuit every lower-priority RETURN handler");
        assertFalse(code.contains("setReturnValue"),
                "setReturnValue is the short-circuiting write; the handler must return the value");
        assertFalse(code.contains("CallbackInfoReturnable"),
                "the @Inject callback API must not come back to this hook");
        assertFalse(code.contains("@Inject"),
                "@Inject at RETURN is exactly the short-circuit this regression pins");

        // Semantics that must survive the rewrite: the bridge still hears about every outcome and
        // the rewritten shader keeps Sodium's include ids.
        for (String call : List.of("notePresent(", "noteAnchor(", "noteFailure(", "noteInjection(")) {
            assertTrue(code.contains("SodiumRiftBridge." + call), "bridge must still report " + call);
        }
        assertTrue(code.contains("new ShaderParser.ParsedShader(injected, original.includeIds())"),
                "the rewritten shader must retain the original include ids");
    }

    /** Drops block and line comments so a doc mention of a banned API cannot fake a pass. */
    private static String stripComments(String text) {
        return Pattern.compile("/\\*.*?\\*/", Pattern.DOTALL).matcher(text).replaceAll("")
                .replaceAll("(?m)//.*$", "");
    }

    private static List<Path> riftCopies() {
        Path base = projectDir();
        Path shaders = base.resolve("src/main/resources/assets/dimblend/shaders/core");
        List<Path> copies = new ArrayList<>(List.of(
                shaders.resolve("mirage_terrain.fsh"),
                shaders.resolve("band_far_sky.fsh"),
                base.resolve("src/main/java/dimblend/client/bandrift/SodiumRiftShaderSource.java")));
        for (Path copy : copies) {
            Assumptions.assumeTrue(Files.isRegularFile(copy), "source tree not available: " + copy);
        }
        return copies;
    }

    private static Path projectDir() {
        if (Files.isDirectory(Path.of("src/main/resources"))) {
            return Path.of("");
        }
        if (Files.isDirectory(Path.of("../src/main/resources"))) {
            return Path.of("..");
        }
        return Path.of("dimblend");
    }

    private static String evalRift(String text) {
        return evalRift("text", text);
    }

    /** Brace-matches {@code dimblendEvalRift} and strips per-line indentation. */
    private static String evalRift(String name, String text) {
        return function(name, text, "dimblendEvalRift(");
    }

    private static String holeRift(String text) {
        return holeRift("text", text);
    }

    /** Brace-matches {@code dimblendRiftHole} and strips per-line indentation. */
    private static String holeRift(String name, String text) {
        return function(name, text, "dimblendRiftHole(");
    }

    /**
     * Brace-matches one GLSL function starting at its definition site, so the four copies can be
     * compared line by line after removing the Sodium injection's extra indentation.
     */
    private static String function(String name, String text, String anchor) {
        int start = text.indexOf(anchor);
        assertTrue(start >= 0, name + " has no " + anchor);
        // Back up to the return type on the same line so the comparison starts at "vec2".
        int lineStart = text.lastIndexOf('\n', start) + 1;
        start = lineStart;
        int depth = 0;
        int end = -1;
        for (int i = text.indexOf('{', start); i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}' && --depth == 0) {
                end = i;
                break;
            }
        }
        assertTrue(end > start, name + " has an unterminated " + anchor);
        return text.substring(start, end + 1).lines().map(String::strip).collect(Collectors.joining("\n"));
    }
}
