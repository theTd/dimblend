package dimblend.mixin.sable;

import dev.ryanhcode.sable.sublevel.system.SubLevelTrackingSystem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Resets Sable's wall-clock snapshot interval timer when resuming from a long empty pause. */
@Mixin(SubLevelTrackingSystem.class)
public interface SubLevelTrackingSystemAccessor {
    @Accessor("lastSendMs")
    void dimblend$setLastSendMs(long value);
}
