package dimblend.spyglass.client;

import dimblend.spyglass.structure.StructureKey;
import javax.annotation.Nullable;

/**
 * Chooses the mark the edge arrow points at.
 *
 * <p>The arrow belongs to a structure the player marked and to nothing else: it is drawn only while
 * that mark is outside the lens. The mark may have been skipped by the overlap rule (it was not
 * drawn), which must not affect where the arrow points — the frame still carries its projected
 * direction.
 *
 * <p>Without a mark there is no target at all. Predicted {@code ?} marks are never chased
 * automatically, no matter how near or how far outside the lens they are; they stay glyphs. Only an
 * explicit mark turns one of them into an arrow target.
 *
 * <p>When a selection exists but its mark is missing from the frame (no snapshot yet, or a frame
 * built while the terrain fog was unusable), no arrow is drawn rather than pointing at an unrelated
 * structure.
 */
final class EdgeArrowTarget {
    static @Nullable MarkScreenFrame.Mark choose(
            MarkScreenFrame frame, @Nullable StructureKey selectedKey) {
        if (selectedKey == null) {
            return null;
        }
        MarkScreenFrame.Mark selected = frame.markWithKey(selectedKey);
        if (selected == null || selected.inLens()) {
            return null;
        }
        return selected;
    }

    /**
     * Chooses the external marker the edge arrow should point at: the nearest one that asked for
     * guidance and is outside the lens. A marker already inside the lens needs no arrow, and a
     * marker that did not ask for guidance never moves the arrow.
     */
    static @Nullable MarkScreenFrame.HudMarker chooseGuideMarker(MarkScreenFrame frame) {
        MarkScreenFrame.HudMarker best = null;
        for (MarkScreenFrame.HudMarker marker : frame.markers()) {
            if (!marker.guideWithArrowAndDistance() || marker.inLens()) {
                continue;
            }
            if (best == null || marker.distance() < best.distance()) {
                best = marker;
            }
        }
        return best;
    }

    private EdgeArrowTarget() {
    }
}
