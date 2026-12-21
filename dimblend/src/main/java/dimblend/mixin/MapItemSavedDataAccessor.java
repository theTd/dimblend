package dimblend.mixin;

import java.util.Map;
import net.minecraft.world.level.saveddata.maps.MapDecoration;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * Decoration access for the magic-map charting code. A TF landmark decoration's conquered flag
 * lives only in {@code TFMagicMapData#conqueredStructures}; TF's {@code addTFDecoration} edits
 * that list after vanilla {@code addDecoration}'s dirty check without calling
 * {@code setDirty}/{@code setDecorationsDirty}, so the map tick needs read access to the
 * decoration map and the private {@code setDecorationsDirty} (which marks the saved data dirty
 * and flags every holding player's decorations dirty so the next update packet — TF's
 * {@code MagicMapPacket} carrying {@code conqueredStructures} — reaches clients).
 */
@Mixin(MapItemSavedData.class)
public interface MapItemSavedDataAccessor {
    @Accessor("decorations")
    Map<String, MapDecoration> dimblend$decorations();

    @Invoker("setDecorationsDirty")
    void dimblend$setDecorationsDirty();
}