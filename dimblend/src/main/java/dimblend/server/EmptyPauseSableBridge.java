package dimblend.server;

import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.system.SubLevelTrackingSystem;
import dimblend.mixin.sable.SubLevelTrackingSystemAccessor;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;

/**
 * Optional Sable bridge invoked only when Sable is installed.
 *
 * <p>Sable's {@link SubLevelTrackingSystem} computes {@code msSinceLastSend} from
 * {@code System.currentTimeMillis() - lastSendMs}. After an hours-long empty pause, leaving
 * {@code lastSendMs} stale would send a multi-hour (or 32-bit overflowed) delta in the first
 * {@code ClientboundSableSnapshotInfoDualPacket} on resume. Resetting {@code lastSendMs} to
 * {@code -1L} restores Sable's nominal single-tick fallback.
 */
final class EmptyPauseSableBridge {
    private EmptyPauseSableBridge() {
    }

    static void resetInterpolationClocks(MinecraftServer server) {
        for (ServerLevel level : server.getAllLevels()) {
            if (level == null) {
                continue;
            }
            ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
            if (container == null) {
                continue;
            }
            SubLevelTrackingSystem tracking = container.trackingSystem();
            if (tracking instanceof SubLevelTrackingSystemAccessor accessor) {
                accessor.dimblend$setLastSendMs(-1L);
            }
        }
    }
}
