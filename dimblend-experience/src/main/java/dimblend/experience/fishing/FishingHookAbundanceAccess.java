package dimblend.experience.fishing;

import javax.annotation.Nullable;
import net.minecraft.world.level.ChunkPos;

/** Duck interface implemented by {@code FishingHookAbundanceMixin}. */
public interface FishingHookAbundanceAccess {
    @Nullable
    ChunkPos dimblend$getLandedChunk();
}
