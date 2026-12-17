package dimblend.api;

import java.util.List;
import java.util.Objects;
import net.minecraft.server.level.ServerLevel;

/**
 * Public boundary between the spyglass module (which measures and persists structure positions)
 * and the magic map (which draws them as white banner decorations).
 *
 * <p>Server-only data, but common-side: no physical-client types may appear here. The provider
 * is installed by {@code dimblend-spyglass} at mod construction; without it the query answers
 * an empty list, so the map simply draws no spyglass markers. The API class carries no state of
 * its own beyond the volatile provider reference.
 */
public final class SpyglassMapMarks {

    /**
     * One measured structure marker in a single dimension.
     *
     * @param id        stable marker identity (same structure key always yields the same string)
     * @param blockX    block X containing the outline centre (already floored)
     * @param blockZ    block Z containing the outline centre (already floored)
     * @param predicted {@code true} when the outline came from world-generation replay ({@code ?})
     */
    public record Marker(String id, int blockX, int blockZ, boolean predicted) {
        public Marker {
            Objects.requireNonNull(id, "id");
        }
    }

    @FunctionalInterface
    public interface Provider {
        List<Marker> query(ServerLevel level, int minX, int maxX, int minZ, int maxZ);
    }

    private static final Provider EMPTY = (level, minX, maxX, minZ, maxZ) -> List.of();
    private static volatile Provider provider = EMPTY;

    private SpyglassMapMarks() {
    }

    /** Installs the provider; {@code null} removes it. */
    public static void install(Provider next) {
        provider = next == null ? EMPTY : next;
    }

    /** Drops the installed provider (tests and server shutdown). */
    public static void reset() {
        provider = EMPTY;
    }

    /**
     * Marks inside the inclusive block box {@code [minX, maxX] x [minZ, maxZ]} in {@code level}.
     * Never returns {@code null}; an inverted box or a provider answering {@code null} is empty.
     */
    public static List<Marker> query(ServerLevel level, int minX, int maxX, int minZ, int maxZ) {
        if (minX > maxX || minZ > maxZ) {
            return List.of();
        }
        List<Marker> markers = provider.query(level, minX, maxX, minZ, maxZ);
        return markers == null ? List.of() : markers;
    }
}