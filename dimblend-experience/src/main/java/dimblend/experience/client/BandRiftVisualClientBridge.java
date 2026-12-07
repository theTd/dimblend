package dimblend.experience.client;

import dimblend.api.BandRiftVisualTuning;

/**
 * Loaded only after the core mod presence check; the band-rift visual toggle is a local (CLIENT)
 * setting and never enters the server tuning protocol.
 *
 * <p>Contract with Worker C: {@code dimblend.api.BandRiftVisualTuning} exposes
 * {@code isLoaded()}, {@code state()} (enabled + revision), {@code enabled()} and
 * {@code setEnabled(boolean)}. The API deliberately has no "default" getter: the visual defaults
 * to on, so {@link #defaultEnabled()} is the constant the reset button restores.</p>
 */
final class BandRiftVisualClientBridge {
    static boolean isLoaded() { return BandRiftVisualTuning.isLoaded(); }
    static boolean enabled() { return BandRiftVisualTuning.enabled(); }
    static boolean defaultEnabled() { return true; }
    static void setEnabled(boolean enabled) { BandRiftVisualTuning.setEnabled(enabled); }

    private BandRiftVisualClientBridge() { }
}
