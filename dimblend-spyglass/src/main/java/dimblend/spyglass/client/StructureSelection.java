package dimblend.spyglass.client;

import dimblend.api.RegionLanes;
import dimblend.spyglass.structure.OutlineBox;
import dimblend.spyglass.structure.SpyglassDistance;
import dimblend.spyglass.structure.StructureKey;
import dimblend.spyglass.structure.StructureOutline;
import java.util.Objects;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;

/**
 * The one selected structure mark, if any.
 *
 * <p>The selection is keyed by {@link StructureKey} (structure id + start chunk), not by the glyph
 * or by the snapshot entry: a structure that was predicted ({@code ?}) and later shows up as a
 * saved start ({@code !}) keeps its key, so the selection survives that transition. Selecting the
 * same key again clears it; selecting another key replaces it.
 *
 * <p>An entry stores the union bounds' <b>top-centre anchor</b> and its horizontal centre at
 * selection time. That saved world position is what the marker is projected from and what the
 * {@code [0, 1024]} outer edge is measured against, so a momentarily empty snapshot, a pan, a FOV
 * change or a mark hidden by the overlap rule can never be mistaken for "the structure is gone".
 * The server-provided union bounds are stable, so the anchor does not drift.
 *
 * <p>{@link #pruneOutOfRange} is the only place that clears the selection by distance. Only the
 * outer edge ({@link SpyglassDistance#withinOuterEdge}, {@code > 1024} blocks) clears: approaching a
 * structure — even standing on its centre or walking past it — never does. A scoped caller only runs
 * it while the terrain fog is usable; with the spyglass lowered it runs on distance alone.
 * Lowering the spyglass itself keeps the selection.
 *
 * <p>Client main thread only.
 */
final class StructureSelection {
    /**
     * One selected structure: its key, its horizontal union-bounds centre (the distance basis used
     * by {@link SpyglassDistance}) and the anchor's Y ({@code bounds.maxY() + 1}).
     */
    record Entry(StructureKey key, double centerX, double anchorY, double centerZ, boolean predicted) {
        Entry {
            Objects.requireNonNull(key, "key");
            requireFinite(centerX, "centerX");
            requireFinite(anchorY, "anchorY");
            requireFinite(centerZ, "centerZ");
        }

        /** The entry of an outline as sent by the server. */
        static Entry of(StructureOutline outline) {
            OutlineBox bounds = outline.bounds();
            return new Entry(
                    outline.key(),
                    bounds.centerX(),
                    bounds.maxY() + 1.0,
                    bounds.centerZ(),
                    outline.predicted());
        }

        /** Horizontal distance from a live position to the saved union-bounds centre. */
        double distanceTo(double playerX, double playerZ) {
            return Math.hypot(playerX - centerX, playerZ - centerZ);
        }
    }

    private static @Nullable Entry selected;

    /** The current selection, or {@code null}. */
    static @Nullable Entry current() {
        return selected;
    }

    static boolean isSelected(StructureKey key) {
        return selected != null && selected.key().equals(key);
    }

    /** Click behaviour: the same key cancels, a different key replaces. */
    static void toggle(Entry entry) {
        Objects.requireNonNull(entry, "entry");
        selected = isSelected(entry.key()) ? null : entry;
    }

    /**
     * Refreshes the saved entry from a live mark of the same key, e.g. when the outline switches
     * from predicted to saved or the server sends finer bounds. Other keys are ignored.
     */
    static void observe(StructureKey key, boolean predicted, double centerX, double anchorY, double centerZ) {
        if (selected == null || !selected.key().equals(key)) {
            return;
        }
        if (selected.predicted() == predicted
                && selected.centerX() == centerX
                && selected.anchorY() == anchorY
                && selected.centerZ() == centerZ) {
            return;
        }
        selected = new Entry(key, centerX, anchorY, centerZ, predicted);
    }

    /**
     * Drops the selection only when its saved centre really passed the outer edge ({@code > 1024}).
     *
     * <p>There is no inner edge: approaching the structure — down to {@code 0} blocks or walking past
     * its centre — never clears the selection.
     *
     * <p>Scoped callers pass {@code false} when the terrain fog is unusable ({@code revealEnabled}
     * off): a fog disabled by water, lava, powder snow, blindness or darkness says nothing about the
     * structure's distance. With the spyglass lowered the saved mark is pinned to the HUD, so the
     * publisher passes {@code true} and only the {@code > 1024} outer edge can drop it.
     */
    static void pruneOutOfRange(double playerX, double playerZ, boolean pruneByDistance) {
        if (!pruneByDistance || selected == null) {
            return;
        }
        if (!SpyglassDistance.withinOuterEdge(selected.distanceTo(playerX, playerZ))) {
            selected = null;
        }
    }

    /**
     * Drops the selection when the player has left the selected structure's rotating region.
     *
     * <p>A rotating region is one lane of the world: after a border crossing the selected
     * structure belongs to a stretch of track the player cannot reach without the world rotating
     * under them, and the marker would sit pinned at a world position that no longer holds that
     * structure. This runs independently of the fog state — a region change is a fact, not an
     * observation gap — and only in the rotating dimension ({@code bandSize > 0}).
     */
    static void pruneOutOfRegion(int bandSize, int playerBlockX) {
        if (selected == null || bandSize <= 0) {
            return;
        }
        if (!RegionLanes.sameRegion(bandSize, Mth.floor(selected.centerX()), playerBlockX)) {
            selected = null;
        }
    }

    /** Forgets the selection; called on dimension change, logout and the level-cache reset. */
    static void clear() {
        selected = null;
    }

    private static void requireFinite(double value, String name) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("Non-finite " + name + ": " + value);
        }
    }

    private StructureSelection() {
    }
}
