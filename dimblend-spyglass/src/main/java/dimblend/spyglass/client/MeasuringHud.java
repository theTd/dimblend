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
 * Shows the {@code 测算中 42% / Measuring 42%} line directly below the crosshair while the player is
 * scoping and the server has not finished the structure scan yet.
 *
 * <p>Without it the first scan of a scoping session leaves the lens empty for as long as the server
 * takes to sweep the loaded chunks, read the region files and replay world generation, which reads
 * like "nothing here". The line is registered above {@link VanillaGuiLayers#CAMERA_OVERLAYS}, so it
 * stays visible on the scope overlay's black frame.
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
     * Translation key of the progress line. The template carries exactly one {@code %s} for the
     * integer percentage and {@code %%} for the literal percent sign; Minecraft's
     * {@code TranslatableContents} understands only {@code %s} and {@code %%} and throws on
     * {@code %d} at decompose time, which would silently leave the raw key on screen.
     */
    static final String PERCENT_KEY = "dimblend_spyglass.label.measuring_percent";

    /**
     * One component per integer percentage. The HUD redraws every frame while scoping, but the value
     * changes a handful of times per scan, so the translation is formatted at most 101 times per
     * client lifetime instead of once per frame. Font loading still belongs to {@code Minecraft}.
     */
    private static final Component[] PERCENT_TEXT = new Component[SpyglassBusyPayload.MAX_PERCENT + 1];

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
        Component text = percentText(SpyglassBusyHandlers.percent());
        int x = (graphics.guiWidth() - minecraft.font.width(text)) / 2;
        int y = baselineY(graphics.guiHeight());
        graphics.drawString(minecraft.font, text, x, y, COLOR, true);
    }

    /** The line for one integer percentage, served from the per-value cache. */
    static Component percentText(int percent) {
        int slot = cacheSlot(percent);
        Component cached = PERCENT_TEXT[slot];
        if (cached == null) {
            cached = Component.translatable(PERCENT_KEY, slot);
            PERCENT_TEXT[slot] = cached;
        }
        return cached;
    }

    /** Clamps a percentage into the cache's index range; the wire value is already clamped. */
    static int cacheSlot(int percent) {
        if (percent < SpyglassBusyPayload.MIN_PERCENT) {
            return SpyglassBusyPayload.MIN_PERCENT;
        }
        return Math.min(percent, SpyglassBusyPayload.MAX_PERCENT);
    }

    /** Baseline of the line: one short gap under the centered crosshair. */
    static int baselineY(int guiHeight) {
        return guiHeight / 2 + CROSSHAIR_OFFSET_Y;
    }

    private MeasuringHud() {
    }
}
