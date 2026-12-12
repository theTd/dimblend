package dimblend.experience.compat.water;

/**
 * Marks a fire hose endpoint whose goggle tooltip carries its own dirty-water clog line.
 *
 * <p>{@code GoggleWaterOverlayMixin} skips its generic pipe-status block for these providers so the
 * dedicated hose mixin is the only one adding the line.</p>
 */
public interface FireHoseWaterStatus {
}
