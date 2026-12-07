package dimblend.api;

/**
 * Per-client band-rift visual toggle exposed to optional configuration panels (item 10).
 *
 * <p><b>No client imports at all.</b> This class lives outside {@code dimblend.client}, so the
 * common-side isolation test forbids it from touching {@code dimblend.client.*}; the client config
 * owner ({@code dimblend.client.bandrift.BandRiftVisualSettings}) therefore pushes its value in
 * through {@link #publish(boolean, Writer)} and installs itself as the {@link Writer}. A dedicated
 * server — or a core-only Wave 1 checkout that never registers the client config — sees the
 * default {@code true} and renders exactly as before.</p>
 *
 * <p>The panel binds to {@link #state()}, stages {@link #setEnabled(boolean)} on Confirm and
 * re-reads {@link State#revision()} to notice a change made anywhere else.</p>
 */
public final class BandRiftVisualTuning {
    /** Immutable snapshot; {@code revision} changes whenever {@code enabled} changes. */
    public record State(boolean enabled, long revision) {
    }

    /** Persistence hook installed by the client config owner. */
    public interface Writer {
        void write(boolean enabled);
    }

    private static final Object LOCK = new Object();
    private static volatile State state = new State(true, 0L);
    private static volatile Writer writer;

    /** True once the client config has published itself, i.e. the panel may write the row. */
    public static boolean isLoaded() {
        return writer != null;
    }

    public static State state() {
        return state;
    }

    public static boolean enabled() {
        return state.enabled();
    }

    /**
     * Writes the client-local value and persists it through the config owner.
     *
     * @throws IllegalStateException when the client config is not loaded, i.e. the panel must
     *         present the row as unavailable instead of calling this
     */
    public static void setEnabled(boolean enabled) {
        Writer write = writer;
        if (write == null) {
            throw new IllegalStateException("band rift visual toggle is client-local and not loaded");
        }
        // Never call the writer while holding LOCK: the config path may re-enter publish().
        write.write(enabled);
    }

    /**
     * Client glue: publishes the live value and installs (or, with {@code null}, removes) the
     * persistence hook. Unbinding also forces the value back to the default {@code true}, so an
     * unloaded client config can never leave the visual switched off.
     */
    public static void publish(boolean enabled, Writer write) {
        synchronized (LOCK) {
            State current = state;
            if (current.enabled() != enabled) {
                state = new State(enabled, current.revision() + 1L);
            }
            writer = write;
        }
    }

    private BandRiftVisualTuning() {
    }
}
