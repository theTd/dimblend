package dimblend.spyglass.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.junit.jupiter.api.Test;

/**
 * The "measuring" line belongs under the crosshair, not at the bottom of the screen, and its text is
 * cached per integer percentage instead of being formatted once per frame.
 */
class MeasuringHudTest {
    @Test
    void theLineSitsJustBelowTheVerticalCenter() {
        assertEquals(310, MeasuringHud.baselineY(600));
        assertEquals(250, MeasuringHud.baselineY(480));
        // Odd GUI heights keep the same one-pixel rounding as the centering itself.
        assertEquals(310, MeasuringHud.baselineY(601));
        assertEquals(
                600 / 2 + MeasuringHud.CROSSHAIR_OFFSET_Y, MeasuringHud.baselineY(600));
    }

    @Test
    void theLineClearsTheVanillaCrosshairBox() {
        // The crosshair texture is 15x15 GUI pixels around the center, so it ends 7 pixels out.
        for (int guiHeight = 240; guiHeight <= 2160; guiHeight += 24) {
            int y = MeasuringHud.baselineY(guiHeight);
            assertTrue(y >= guiHeight / 2 + 8, "overlaps the crosshair at height " + guiHeight);
            assertTrue(y < guiHeight - 30, "still near the bottom at height " + guiHeight);
        }
    }

    @Test
    void theTopOfScreenDistanceRowCannotReachTheMeasuringLine() {
        // CrosshairDistanceLayer draws a doubled line at TOP_Y; both texts can share a frame.
        for (int guiHeight = 240; guiHeight <= 2160; guiHeight += 24) {
            assertTrue(
                    MeasuringHud.baselineY(guiHeight) > CrosshairDistanceLayer.TOP_Y + 2 * 9,
                    "the two texts would collide at height " + guiHeight);
        }
    }

    @Test
    void theCacheIsIndexedByClampedPercent() {
        assertEquals(0, MeasuringHud.cacheSlot(-1));
        assertEquals(0, MeasuringHud.cacheSlot(Integer.MIN_VALUE));
        assertEquals(37, MeasuringHud.cacheSlot(37));
        assertEquals(100, MeasuringHud.cacheSlot(100));
        assertEquals(100, MeasuringHud.cacheSlot(101));
        assertEquals(100, MeasuringHud.cacheSlot(Integer.MAX_VALUE));
    }

    @Test
    void oneComponentIsCachedPerIntegerPercentage() {
        Component at37 = MeasuringHud.percentText(37);
        assertSame(at37, MeasuringHud.percentText(37), "the same percentage must reuse its component");
        assertNotSame(at37, MeasuringHud.percentText(38), "a different percentage is a different line");
        // Out-of-range values share the endpoint components, never allocate a 102nd slot.
        assertSame(MeasuringHud.percentText(0), MeasuringHud.percentText(-20));
        assertSame(MeasuringHud.percentText(100), MeasuringHud.percentText(250));
    }

    @Test
    void theComponentCarriesTheIntegerArgumentUnderThePercentKey() {
        assertEquals("dimblend_spyglass.label.measuring_percent", MeasuringHud.PERCENT_KEY);
        Component text = MeasuringHud.percentText(42);
        TranslatableContents contents = (TranslatableContents) text.getContents();
        assertEquals(MeasuringHud.PERCENT_KEY, contents.getKey());
        assertEquals(1, contents.getArgs().length, "the template takes exactly one argument");
        assertEquals(Integer.valueOf(42), contents.getArgs()[0], "the argument must be the integer, not a string");
    }

    @Test
    void theKeyNeverAsksForAFormatMinecraftCannotDecompose() {
        // TranslatableContents understands %s and %% only; %d throws at decompose time and the line
        // would silently fall back to the raw key.
        assertTrue(!MeasuringHud.PERCENT_KEY.contains("%d"));
    }
}
