package dimblend.spyglass.client;

import dimblend.spyglass.DimBlendSpyglass;
import dimblend.spyglass.net.SpyglassBusyHandlers;
import dimblend.spyglass.net.SpyglassBusyPayload;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;

/**
 * Shows the {@code 测算中 50%-2/14 / Measuring 50%-2/14} line directly below the crosshair while the
 * player is scoping and the server has not finished the structure scan yet.
 *
 * <p>Without it the first scan of a scoping session leaves the lens empty for as long as the server
 * takes to sweep the loaded chunks, read the region files and replay world generation, which reads
 * like "nothing here". The line is registered above {@link VanillaGuiLayers#CAMERA_OVERLAYS}, so it
 * stays visible on the scope overlay's black frame.
 *
 * <p>The line is {@code <prefix> <percent>%-<batchIndex>/<totalBatches>}: a long scan is a chain of
 * batches, so the bar alone would restart at zero every batch and read as "the scan reset". The batch
 * numbers come from {@link SpyglassBusyHandlers} in the payload's own domain.
 *
 * <p>{@link CrosshairDistanceLayer} prints its readout at the <b>top</b> of the screen
 * ({@code TOP_Y = 4}), not under the crosshair, so this line cannot collide with it and needs no
 * second offset.
 */
// RegisterGuiLayersEvent is an IModBusEvent: FML registers this listener on the mod bus by itself.
@EventBusSubscriber(modid = DimBlendSpyglass.MODID, value = Dist.CLIENT)
public final class MeasuringHud {
    static final ResourceLocation LAYER_ID =
            ResourceLocation.fromNamespaceAndPath(DimBlendSpyglass.MODID, "measuring");

    /**
     * Translation key of the progress line. The template carries exactly three {@code %s} placeholders
     * (percentage, batch index, total batches) and {@code %%} for the literal percent sign; Minecraft's
     * {@code TranslatableContents} understands only {@code %s} and {@code %%} and throws on
     * {@code %d} at decompose time, which would silently leave the raw key on screen.
     */
    static final String MEASURING_KEY = "dimblend_spyglass.label.measuring_batch";

    /**
     * A handful of recently formatted lines, keyed by {@code (percent, batchIndex, totalBatches)}.
     *
     * <p>The HUD redraws every frame while scoping, but the triple changes a handful of times per
     * batch; a small fixed table lets a lookup be a linear scan of int compares with no allocation,
     * while a repeated triple (the common case) returns the same {@link Component} instance. Eight
     * slots cover the latest values even when the percentage and the total are refined in the same
     * second; a miss simply overwrites the oldest slot, so a lifetime of scans cannot grow the table.
     */
    private static final int CACHE_SLOTS = 8;
    private static final int[] CACHED_PERCENT = new int[CACHE_SLOTS];
    private static final int[] CACHED_BATCH = new int[CACHE_SLOTS];
    private static final int[] CACHED_TOTAL = new int[CACHE_SLOTS];
    private static final Component[] CACHED_TEXT = new Component[CACHE_SLOTS];
    private static int cacheCursor;

    /** Baseline offset below the screen's vertical center; the vanilla crosshair ends 7 GUI px out. */
    static final int CROSSHAIR_OFFSET_Y = 10;
    private static final int COLOR = 0xFFFFFFFF;

    @SubscribeEvent
    public static void onRegisterGuiLayers(RegisterGuiLayersEvent event) {
        event.registerAbove(VanillaGuiLayers.CAMERA_OVERLAYS, LAYER_ID, MeasuringHud::render);
    }

    private static void render(GuiGraphics graphics, DeltaTracker deltaTracker) {
        Minecraft minecraft = Minecraft.getInstance();
        if (!SpyglassScopeGate.isScoping(minecraft) || !SpyglassBusyHandlers.isBusy()) {
            return;
        }
        Component text = measuringText(
                SpyglassBusyHandlers.percent(),
                SpyglassBusyHandlers.batchIndex(),
                SpyglassBusyHandlers.totalBatches());
        int x = (graphics.guiWidth() - minecraft.font.width(text)) / 2;
        int y = baselineY(graphics.guiHeight());
        graphics.drawString(minecraft.font, text, x, y, COLOR, true);
    }

    /** The line for one {@code (percent, batchIndex, totalBatches)} triple, served from the cache. */
    static Component measuringText(int percent, int batchIndex, int totalBatches) {
        int slotPercent = cacheSlot(percent);
        int slotBatch = cacheBatchIndex(batchIndex);
        int slotTotal = cacheTotalBatches(slotBatch, totalBatches);
        for (int slot = 0; slot < CACHE_SLOTS; slot++) {
            Component cached = CACHED_TEXT[slot];
            if (cached != null
                    && CACHED_PERCENT[slot] == slotPercent
                    && CACHED_BATCH[slot] == slotBatch
                    && CACHED_TOTAL[slot] == slotTotal) {
                return cached;
            }
        }
        Component text = Component.translatable(MEASURING_KEY, slotPercent, slotBatch, slotTotal);
        int slot = cacheCursor;
        cacheCursor = (cacheCursor + 1) % CACHE_SLOTS;
        CACHED_PERCENT[slot] = slotPercent;
        CACHED_BATCH[slot] = slotBatch;
        CACHED_TOTAL[slot] = slotTotal;
        CACHED_TEXT[slot] = text;
        return text;
    }

    /** Clamps a percentage into the cache's index range; the wire value is already clamped. */
    static int cacheSlot(int percent) {
        if (percent < SpyglassBusyPayload.MIN_PERCENT) {
            return SpyglassBusyPayload.MIN_PERCENT;
        }
        return Math.min(percent, SpyglassBusyPayload.MAX_PERCENT);
    }

    /** Clamps a batch index to the payload's 1-based domain; the wire value is already clamped. */
    static int cacheBatchIndex(int batchIndex) {
        return Math.max(SpyglassBusyPayload.MIN_BATCH_INDEX, batchIndex);
    }

    /** Clamps a total to at least its batch index: a total below the current batch is never drawn. */
    static int cacheTotalBatches(int batchIndex, int totalBatches) {
        return Math.max(batchIndex, totalBatches);
    }

    /** Baseline of the line: one short gap under the centered crosshair. */
    static int baselineY(int guiHeight) {
        return guiHeight / 2 + CROSSHAIR_OFFSET_Y;
    }

    private MeasuringHud() {
    }
}
