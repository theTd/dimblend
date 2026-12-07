package dimblend.spyglass.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.junit.jupiter.api.Test;

/**
 * The "measuring" line belongs under the crosshair, not at the bottom of the screen, its text is a
 * {@code percent%-batchIndex/totalBatches} triple cached instead of formatted once per frame, and
 * every shipped language carries that exact shape.
 */
class MeasuringHudTest {
    private static final String[] LANGS = {
        "/assets/dimblend_spyglass/lang/en_us.json",
        "/assets/dimblend_spyglass/lang/zh_cn.json",
        "/assets/dimblend_spyglass/lang/zh_tw.json"
    };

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
    void theBatchNumbersStayInThePayloadDomain() {
        assertEquals(1, MeasuringHud.cacheBatchIndex(0));
        assertEquals(1, MeasuringHud.cacheBatchIndex(-3));
        assertEquals(2, MeasuringHud.cacheBatchIndex(2));
        assertEquals(2, MeasuringHud.cacheTotalBatches(2, 1));
        assertEquals(2, MeasuringHud.cacheTotalBatches(2, -5));
        assertEquals(14, MeasuringHud.cacheTotalBatches(2, 14));
    }

    @Test
    void oneComponentIsCachedPerTriple() {
        Component at50x2of14 = MeasuringHud.measuringText(50, 2, 14);
        assertSame(at50x2of14, MeasuringHud.measuringText(50, 2, 14),
                "the same triple must reuse its component");
        assertNotSame(at50x2of14, MeasuringHud.measuringText(51, 2, 14),
                "a different percentage is a different line");
        assertNotSame(at50x2of14, MeasuringHud.measuringText(50, 3, 14),
                "a different batch is a different line");
        assertNotSame(at50x2of14, MeasuringHud.measuringText(50, 2, 15),
                "a different total is a different line");
        // The cache is a table, not a single slot: returning to an earlier triple still hits it.
        assertSame(at50x2of14, MeasuringHud.measuringText(50, 2, 14));
    }

    @Test
    void repeatedLookupsAllocateNothingNewAcrossAFrameRun() {
        Component first = MeasuringHud.measuringText(92, 1, 14);
        for (int frame = 0; frame < 100; frame++) {
            assertSame(first, MeasuringHud.measuringText(92, 1, 14), "frame " + frame);
        }
    }

    @Test
    void outOfRangeValuesShareTheEndpointComponent() {
        assertSame(MeasuringHud.measuringText(0, 1, 1), MeasuringHud.measuringText(-20, 0, 0));
        assertSame(MeasuringHud.measuringText(100, 1, 1), MeasuringHud.measuringText(250, -1, -1));
    }

    @Test
    void theComponentCarriesTheTripleUnderTheMeasuringKey() {
        assertEquals("dimblend_spyglass.label.measuring_batch", MeasuringHud.MEASURING_KEY);
        Component text = MeasuringHud.measuringText(50, 2, 14);
        TranslatableContents contents = (TranslatableContents) text.getContents();
        assertEquals(MeasuringHud.MEASURING_KEY, contents.getKey());
        assertEquals(3, contents.getArgs().length, "the template takes exactly three arguments");
        assertEquals(Integer.valueOf(50), contents.getArgs()[0], "the percentage is the first integer");
        assertEquals(Integer.valueOf(2), contents.getArgs()[1], "the batch index is the second integer");
        assertEquals(Integer.valueOf(14), contents.getArgs()[2], "the total is the third integer");
    }

    @Test
    void everyLanguageFormatsPercentDashBatchSlashTotal() throws IOException {
        for (String lang : LANGS) {
            String template = measuringTemplate(lang);
            // "50%-2/14": the percentage first, a literal percent sign, then "--batch/total".
            assertTrue(template.contains("%s%%-%s/%s"),
                    lang + " must carry <percent>%-<batch>/<total>: " + template);
            assertEquals(3, countPlaceholders(template), lang + " must take exactly three arguments");
            assertEquals(0, countDoublePercentBeyond(template), lang + " must have one literal percent");
        }
        assertEquals("测算中 %s%%-%s/%s", measuringTemplate(LANGS[1]));
        assertEquals("測算中 %s%%-%s/%s", measuringTemplate(LANGS[2]));
        assertEquals("Measuring %s%%-%s/%s", measuringTemplate(LANGS[0]));
    }

    @Test
    void theKeyNeverAsksForAFormatMinecraftCannotDecompose() {
        // TranslatableContents understands %s and %% only; %d throws at decompose time and the line
        // would silently fall back to the raw key.
        assertTrue(!MeasuringHud.MEASURING_KEY.contains("%d"));
    }

    private static String measuringTemplate(String path) throws IOException {
        JsonObject json;
        try (InputStream stream = MeasuringHudTest.class.getResourceAsStream(path)) {
            assertTrue(stream != null, path);
            json = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8))
                    .getAsJsonObject();
        }
        return json.get(MeasuringHud.MEASURING_KEY).getAsString();
    }

    private static int countPlaceholders(String template) {
        int count = 0;
        int index = 0;
        while ((index = template.indexOf("%s", index)) >= 0) {
            count++;
            index += 2;
        }
        return count;
    }

    /** {@code %%} pairs that are not the single literal percent the template may carry. */
    private static int countDoublePercentBeyond(String template) {
        int count = 0;
        int index = 0;
        while ((index = template.indexOf("%%", index)) >= 0) {
            count++;
            index += 2;
        }
        return Math.max(0, count - 1);
    }
}
