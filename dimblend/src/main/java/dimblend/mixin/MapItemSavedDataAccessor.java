package dimblend.mixin;

import java.util.Map;
import net.minecraft.world.level.saveddata.maps.MapDecoration;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Read access to the decoration id map so the magic-map spyglass sync can drop its own stale
 * banner decorations without touching other decorations (TF access-transforms the field to
 * public at runtime for its own code, but that transform is not on our compile classpath).
 */
@Mixin(MapItemSavedData.class)
public interface MapItemSavedDataAccessor {
    @Accessor("decorations")
    Map<String, MapDecoration> dimblend$decorations();
}