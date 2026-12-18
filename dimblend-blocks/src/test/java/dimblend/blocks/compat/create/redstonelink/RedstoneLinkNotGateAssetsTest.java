package dimblend.blocks.compat.create.redstonelink;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

import javax.imageio.ImageIO;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

/**
 * Asset and language self-check for the mini-torch NOT gate: exact tooltip translations in all three
 * locales, the three 16x16 state textures, and the UV region layout shared with the renderer.
 */
class RedstoneLinkNotGateAssetsTest {

    private static final String ASSETS = "/assets/dimblend_blocks/";
    private static final String TOOLTIP_KEY = "item.dimblend_blocks.tooltip.redstone_link_not_gate";

    @Test
    void tooltipTranslationsMatchTheLockedCopy() throws IOException {
        assertEquals("手持红石火把右键 改为非门接收模式", translation("zh_cn"));
        assertEquals("手持紅石火把右鍵 改為非門接收模式", translation("zh_tw"));
        assertEquals("Right-click with Redstone Torch for NOT-gate receiver mode", translation("en_us"));
    }

    @Test
    void everyLampStateHasA16x16TextureUsingTheDeclaredUvRegions() throws IOException {
        for (RedstoneLinkNotGateRules.LampState state : RedstoneLinkNotGateRules.LampState.values()) {
            BufferedImage image;
            try (InputStream input = resource(ASSETS + state.texturePath())) {
                image = ImageIO.read(input);
            }
            assertNotNull(image, "texture unreadable: " + state);
            assertEquals(16, image.getWidth(), state.name());
            assertEquals(16, image.getHeight(), state.name());

            boolean[][] painted = new boolean[16][16];
            for (RedstoneLinkNotGateRules.UvRect uv : new RedstoneLinkNotGateRules.UvRect[] {
                    RedstoneLinkNotGateRules.LENS_UV, RedstoneLinkNotGateRules.SIDE_UV,
                    RedstoneLinkNotGateRules.BASE_UV}) {
                for (int v = uv.v0(); v < uv.v1(); v++) {
                    for (int u = uv.u0(); u < uv.u1(); u++) {
                        int argb = image.getRGB(u, v);
                        assertEquals(255, alpha(argb), state + " painted pixel transparent at " + u + "," + v);
                        painted[v][u] = true;
                    }
                }
            }
            for (int v = 0; v < 16; v++) {
                for (int u = 0; u < 16; u++) {
                    if (!painted[v][u]) {
                        assertEquals(0, alpha(image.getRGB(u, v)),
                                state + " stray pixel outside UV regions at " + u + "," + v);
                    }
                }
            }
        }
    }

    @Test
    void lampColorsReadAsGrayBrightRedAndDarkRed() throws IOException {
        BufferedImage gray = read(RedstoneLinkNotGateRules.LampState.GRAY);
        BufferedImage bright = read(RedstoneLinkNotGateRules.LampState.BRIGHT_RED);
        BufferedImage dark = read(RedstoneLinkNotGateRules.LampState.DARK_RED);

        // Gray: every painted pixel is a neutral gray, with a lighter lens centre than corner.
        assertTrue(luminance(gray.getRGB(1, 1)) > luminance(gray.getRGB(0, 0)));
        for (int v = 0; v < 3; v++) {
            for (int u = 0; u < 3; u++) {
                int rgb = gray.getRGB(u, v);
                assertEquals(r(rgb), g(rgb), "gray lens must be neutral");
                assertEquals(g(rgb), b(rgb), "gray lens must be neutral");
            }
        }
        for (int v = 0; v < 2; v++) {
            for (int u = 4; u < 7; u++) {
                int rgb = gray.getRGB(u, v);
                assertEquals(r(rgb), g(rgb), "gray side must be neutral");
                assertEquals(g(rgb), b(rgb), "gray side must be neutral");
            }
        }

        // Bright red: saturated bright red lens with a Create-style orange highlight in the centre.
        int brightEdge = bright.getRGB(1, 0);
        int brightCenter = bright.getRGB(1, 1);
        assertTrue(r(brightEdge) >= 240 && g(brightEdge) <= 10 && b(brightEdge) <= 10,
                "bright red lens edge must be saturated bright red");
        assertTrue(r(brightCenter) >= 240 && g(brightCenter) >= 140,
                "bright red lens centre must glow orange");
        assertTrue(rowLuminance(bright, 0, 4) > rowLuminance(bright, 1, 4),
                "bright side top row must be brighter than bottom row");

        // Dark red: dim red lens, clearly darker than the bright state.
        int darkEdge = dark.getRGB(1, 0);
        int darkCenter = dark.getRGB(1, 1);
        assertTrue(r(darkEdge) >= 60 && r(darkEdge) <= 100, "dark red lens edge red channel");
        assertTrue(g(darkEdge) <= 40 && b(darkEdge) <= 40, "dark red lens edge must stay dark");
        assertTrue(r(darkCenter) <= 130 && g(darkCenter) <= 70, "dark red lens centre must stay dark");
        assertTrue(luminance(brightCenter) > luminance(darkCenter) * 2.0,
                "bright and dark states must contrast strongly");
        assertTrue(r(brightEdge) >= r(darkEdge) * 2, "bright and dark lens edges must contrast strongly");

        // Three states must never collapse onto the same colours.
        assertTrue(brightCenter != darkCenter && darkCenter != gray.getRGB(1, 1));
    }

    private static String translation(String locale) throws IOException {
        JsonObject lang;
        try (InputStreamReader reader = new InputStreamReader(
                resource(ASSETS + "lang/" + locale + ".json"), StandardCharsets.UTF_8)) {
            lang = JsonParser.parseReader(reader).getAsJsonObject();
        }
        assertTrue(lang.has(TOOLTIP_KEY), locale + " missing " + TOOLTIP_KEY);
        return lang.get(TOOLTIP_KEY).getAsString();
    }

    private static BufferedImage read(RedstoneLinkNotGateRules.LampState state) throws IOException {
        try (InputStream input = resource(ASSETS + state.texturePath())) {
            BufferedImage image = ImageIO.read(input);
            assertNotNull(image, state.name());
            return image;
        }
    }

    private static InputStream resource(String path) {
        InputStream input = RedstoneLinkNotGateAssetsTest.class.getResourceAsStream(path);
        assertNotNull(input, "missing resource " + path);
        return input;
    }

    private static int alpha(int argb) {
        return (argb >>> 24) & 0xFF;
    }

    private static int r(int argb) {
        return (argb >>> 16) & 0xFF;
    }

    private static int g(int argb) {
        return (argb >>> 8) & 0xFF;
    }

    private static int b(int argb) {
        return argb & 0xFF;
    }

    private static double luminance(int argb) {
        return 0.2126 * r(argb) + 0.7152 * g(argb) + 0.0722 * b(argb);
    }

    private static double rowLuminance(BufferedImage image, int row, int startCol) {
        double sum = 0.0;
        for (int u = startCol; u < startCol + 3; u++) {
            sum += luminance(image.getRGB(u, row));
        }
        return sum / 3.0;
    }
}
