package dimblend.experience.compat.coldsweat;

import dev.ryanhcode.sable.companion.SableCompanion;
import dev.ryanhcode.sable.companion.SubLevelAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.UUID;

public final class SableHearthOccupancy {
    private SableHearthOccupancy() {
    }

    public enum LocationState {
        NOT_ON_SABLE,
        ON_SABLE_OCCUPIED,
        ON_SABLE_EMPTY
    }

    public static LocationState inspect(ServerLevel level, BlockPos pos) {
        SubLevelAccess hearthSubLevel = SableCompanion.INSTANCE.getContaining(level, pos);
        if (hearthSubLevel == null) {
            return LocationState.NOT_ON_SABLE;
        }

        UUID hearthId = hearthSubLevel.getUniqueId();
        for (ServerPlayer player : level.players()) {
            if (!player.isAlive() || player.isSpectator()) {
                continue;
            }
            SubLevelAccess attached = SableCompanion.INSTANCE.getTrackingOrVehicleSubLevel(player);
            if (attached != null && hearthId != null && hearthId.equals(attached.getUniqueId())) {
                return LocationState.ON_SABLE_OCCUPIED;
            }
        }
        return LocationState.ON_SABLE_EMPTY;
    }

    public static boolean allowsRedstoneSignal(ServerLevel level, BlockPos pos) {
        LocationState state = inspect(level, pos);
        return SableHearthRules.allowsRedstoneSignal(
                true, state != LocationState.NOT_ON_SABLE, state == LocationState.ON_SABLE_OCCUPIED);
    }
}
