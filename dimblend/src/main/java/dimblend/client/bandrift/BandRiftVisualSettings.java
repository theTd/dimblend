package dimblend.client.bandrift;

import dimblend.api.BandRiftVisualTuning;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.config.ModConfigEvent;
import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * Per-client toggle for the band-rift visual (item 10), and a coherent snapshot for every observer
 * of it: the renderer, the fog transition and {@code ClientMirageManager}.
 *
 * <p><b>Client-local by design.</b> The cost this saves is GPU time, VRAM and the mirage requests
 * this client sends, so the decision lives in the client's own config file
 * ({@code dimblend-bandrift.toml}) rather than in a server-owned setting. Nothing here touches
 * {@code BandRiftMode}: turning the visual off keeps the developer A/B switch untouched, and every
 * physical object — the {@code null_block} wall, the {@code warp_gate} column, crossing, teleport —
 * keeps working exactly as before.</p>
 *
 * <p><b>Default true, and "not loaded" also means true.</b> {@link #SPEC} is registered by the
 * integrator; before that registration exists (core alone, Wave 1 checkout) the visual must keep
 * rendering, so an unloaded spec is read as "on" instead of silently blacking the whole feature
 * out. That is the one place this deliberately differs from
 * {@code dimblend.diagnostics.SkyTimeTraceSettings}, where "not loaded" has to mean "off".</p>
 *
 * <p><b>No client engine types.</b> This class only touches {@link ModConfigSpec}, so the common
 * {@code dimblend.api.BandRiftVisualTuning} can hold the published value on any dist without this
 * class being loaded. The API owns the snapshot; this class pushes it in ({@link #refresh()}) and
 * installs itself as the writer, which keeps {@code dimblend.api} free of {@code dimblend.client}
 * imports.</p>
 */
@EventBusSubscriber(modid = "dimblend", bus = EventBusSubscriber.Bus.MOD)
public final class BandRiftVisualSettings {
    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();
    private static final ModConfigSpec.BooleanValue ENABLED = BUILDER
            .comment("Draw the band-boundary rift visual (shell, far tableau, red reverse film, fog blend).",
                    "Client-local: every player decides for their own GPU. Turning it off stops the mirage",
                    "requests this client sends as well. The physical wall and the warp gate stay untouched.",
                    "Changed live from the dbx tune panel.")
            .define("bandRiftVisual", true);
    public static final ModConfigSpec SPEC = BUILDER.build();

    /** The live value: on when the spec has not been registered/loaded at all. */
    public static boolean enabled() {
        return !SPEC.isLoaded() || ENABLED.get();
    }

    /** Persistence hook for the API; only installed while the spec is loaded. */
    private static void write(boolean enabled) {
        synchronized (BandRiftVisualSettings.class) {
            if (!SPEC.isLoaded()) {
                throw new IllegalStateException("band rift visual client config is not loaded");
            }
            ENABLED.set(enabled);
        }
        // Never hold our monitor across save: the file watcher re-enters these callbacks while
        // already holding FML's config lock (same rule as SkyTimeTraceSettings).
        try {
            SPEC.save();
        } finally {
            refresh();
        }
    }

    @SubscribeEvent
    public static void loaded(ModConfigEvent.Loading event) {
        if (event.getConfig().getSpec() == SPEC) {
            refresh();
        }
    }

    @SubscribeEvent
    public static void reloaded(ModConfigEvent.Reloading event) {
        if (event.getConfig().getSpec() == SPEC) {
            refresh();
        }
    }

    @SubscribeEvent
    public static void unloaded(ModConfigEvent.Unloading event) {
        if (event.getConfig().getSpec() == SPEC) {
            // Unloaded means "not loaded" to the renderer: back to the on default, and the panel
            // row becomes unavailable because the writer is gone.
            BandRiftVisualTuning.publish(true, null);
        }
    }

    /**
     * Reads and publishes inside one critical section, so a delayed callback cannot publish a
     * stale read over a newer one.
     */
    private static synchronized void refresh() {
        if (SPEC.isLoaded()) {
            BandRiftVisualTuning.publish(enabled(), BandRiftVisualSettings::write);
        } else {
            BandRiftVisualTuning.publish(true, null);
        }
    }

    private BandRiftVisualSettings() {
    }
}
