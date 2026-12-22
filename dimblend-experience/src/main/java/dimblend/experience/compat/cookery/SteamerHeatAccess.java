package dimblend.experience.compat.cookery;

import net.minecraft.world.level.Level;

/**
 * Duck interface implemented by the {@code SteamerBlockEntity} heat mixin so stack-walking code
 * can inspect neighbouring steamer block entities without referencing cookery classes directly
 * (safe when the mod is absent).
 */
public interface SteamerHeatAccess {

    int dimblend$getLitLevel();

    /** Whether this steamer's own position has a real heat source below it. */
    boolean dimblend$hasOwnHeat(Level level);
}