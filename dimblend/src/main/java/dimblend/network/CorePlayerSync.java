package dimblend.network;

import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.SableCompanion;
import dimblend.api.RegionLanes;
import dimblend.band.BandInfoSync;
import dimblend.band.BandLaneSync;
import dimblend.band.BandTrainSync;
import dimblend.bandrift.ForceLoadedSableSync;
import dimblend.compat.starlight.StarlightWeatherController;
import dimblend.time.TimeLockSync;
import java.util.List;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;

/** Coordinates snapshots and dedup state at server-side player and world boundaries. */
public final class CorePlayerSync {
    private static final TimeLockSync TIME_LOCK = new TimeLockSync();
    private static final BandInfoSync BAND_INFO = new BandInfoSync();
    private static final BandLaneSync BAND_LANE = new BandLaneSync();

    private CorePlayerSync() {
    }

    public static void register(IEventBus bus) {
        bus.register(TIME_LOCK);
        bus.register(BAND_INFO);
        bus.register(BAND_LANE);
        bus.addListener(EventPriority.LOWEST, CorePlayerSync::onPlayerLoggedIn);
        bus.addListener(CorePlayerSync::onPlayerChangedDimension);
        bus.addListener(CorePlayerSync::onPlayerRespawn);
        bus.addListener(CorePlayerSync::onPlayerLoggedOut);
        bus.addListener(CorePlayerSync::onServerStopping);
    }

    private static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        pushPlayerBaseline(event);
        if (event.getEntity() instanceof ServerPlayer player) {
            sendLoginTrainHint(player);
        }
    }

    /** Checks the player's final position after any login spawn handling. */
    public static void sendLoginTrainHint(ServerPlayer player) {
        int bandSize = RegionLanes.bandSize(player.serverLevel());
        if (bandSize <= 0) {
            return;
        }
        ModList mods = ModList.get();
        if (mods == null || !mods.isLoaded("sable") || !LoginSableSource.hasTrain(player, bandSize)) {
            player.displayClientMessage(Component.translatable("message.dimblend.train_departed"), true);
        }
    }

    /** Keep optional Sable implementation classes behind the mod-loaded check. */
    private static final class LoginSableSource {
        static boolean hasTrain(ServerPlayer player, int bandSize) {
            ServerLevel level = player.serverLevel();
            var container = SubLevelContainer.getContainer(level);
            if (container == null) {
                return false;
            }
            var position = SableCompanion.INSTANCE.projectOutOfSubLevel(level, player.position());
            List<LoginTrainHint.XRange> ranges = container.collectForceLoadedSubLevels().stream()
                    .filter(subLevel -> subLevel != null && !subLevel.isRemoved())
                    .map(subLevel -> {
                        var bounds = subLevel.boundingBox();
                        return new LoginTrainHint.XRange(bounds.minX(), bounds.maxX());
                    })
                    .toList();
            return LoginTrainHint.hasForceLoadedSableInRegion(position.x, bandSize, ranges);
        }
    }

    private static void onPlayerChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        pushPlayerBaseline(event);
    }

    private static void onPlayerRespawn(PlayerEvent.PlayerRespawnEvent event) {
        pushPlayerBaseline(event);
    }

    private static void pushPlayerBaseline(PlayerEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            forgetPlayerSync(player.getUUID());
            BAND_INFO.pushBaseline(player);
            BAND_LANE.pushBaseline(player);
            TIME_LOCK.pushBaseline(player);
            BandTrainSync.pushBaseline(player);
            ForceLoadedSableSync.pushBaseline(player);
            pushStarlightWeatherBaseline(player);
        }
    }

    /**
     * The starlight weather flag is only meaningful where ES drives it. The controller's own class
     * literal names ES types, so it must not even be linked when the mod is absent — same rule the
     * Sable baseline above follows with {@link LoginSableSource}.
     */
    private static void pushStarlightWeatherBaseline(ServerPlayer player) {
        ModList mods = ModList.get();
        if (mods == null || !mods.isLoaded("eternal_starlight")) {
            return;
        }
        StarlightWeatherSource.pushBaseline(player);
    }

    /** Keeps ES classes out of this class's own constant pool until the mod-loaded check passes. */
    private static final class StarlightWeatherSource {
        static void pushBaseline(ServerPlayer player) {
            StarlightWeatherController.pushBaseline(player);
        }
    }

    private static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        forgetPlayerSync(event.getEntity().getUUID());
    }

    private static void forgetPlayerSync(UUID playerId) {
        BAND_INFO.forget(playerId);
        BAND_LANE.forget(playerId);
        TIME_LOCK.forget(playerId);
        BandTrainSync.forget(playerId);
    }

    private static void onServerStopping(ServerStoppingEvent event) {
        ForceLoadedSableSync.reset();
        BAND_INFO.reset();
        BAND_LANE.reset();
        TIME_LOCK.reset();
        BandTrainSync.reset();
    }
}
