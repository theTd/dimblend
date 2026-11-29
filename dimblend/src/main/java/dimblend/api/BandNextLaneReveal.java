package dimblend.api;

import java.util.function.BooleanSupplier;

/**
 * Whether the band-progress HUD may name a <b>randomly drawn</b> End region ahead.
 *
 * <p>The seeded band layout is never synced to the client, so a random outward draw is pushed as
 * "unknown" (「未知」) and only creative players see the real lane (build/debug view wants the
 * spoiler). Fixed scripted lanes — 0–20 and 32–33, and a region forced to barren End by the dragon
 * chase — are public knowledge and are always named, independent of this flag.
 *
 * <p>The dragon chase owns the switch: its {@code reveal_end_region} tuning option (default on) is
 * installed here from the mod bootstrap, so a save without that mod keeps the old "unknown"
 * behaviour (the holder answers {@code false} until something installs a provider). Server thread,
 * like every other question in this package.
 */
public final class BandNextLaneReveal {
    private static final BooleanSupplier NEVER = () -> false;

    private static volatile BooleanSupplier provider = NEVER;

    /** Installs (or with {@code null} removes) the provider. Mod construction time. */
    public static void install(BooleanSupplier next) {
        provider = next == null ? NEVER : next;
    }

    /** Drops the provider, e.g. when the mod that installed it is gone. */
    public static void reset() {
        provider = NEVER;
    }

    /**
     * True when a random End draw may be announced as 「末地」 ahead. Re-read every tick, so
     * flipping the tune refreshes every player's HUD immediately (the push key carries the value).
     */
    public static boolean revealEndRegion() {
        return provider.getAsBoolean();
    }

    private BandNextLaneReveal() {
    }
}
