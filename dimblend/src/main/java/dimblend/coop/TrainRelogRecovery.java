package dimblend.coop;

import com.mojang.logging.LogUtils;
import dimblend.coop.TrainRelogPolicy.SavedLogin;
import dimblend.coop.TrainRelogPolicy.Step;
import dimblend.coop.TrainRelogState.Settled;
import dimblend.coop.TrainRelogState.Watch;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;

/**
 * Puts players who logged out on a train back onto it, wherever it has gone since, and sends them
 * through the warp gate return when the train no longer exists.
 *
 * <p>The entry points are called from the Sable-gated mixins, in login order: {@link #loadPlayer}
 * around {@code Entity#load}, then {@link #onLevelAssigned} once the player holds their real level
 * but before anything about them is sent or spawned. From then on every server tick decides
 * whether they are aboard, still waiting or have to be warped.</p>
 *
 * <p>The stored login point outlives the login: it is deleted only when the player is settled, and
 * {@link #onPlayerSaved} writes it again until then. Quitting while still waiting for the train
 * therefore changes nothing for the next login.</p>
 *
 * <p>The warp itself waits for {@link ServerTickEvent.Post}, like every other warp gate return.
 * At {@code onLevelAssigned} the player has no connection yet, and inside
 * {@code PlayerLoggedInEvent} a dimension change would run in the middle of the other login
 * listeners and before Sable's own tail hook in {@code placeNewPlayer}.</p>
 *
 * <p>Names no Sable type: this class is also loaded without Sable. See {@link TrainRelogSable}.</p>
 */
public final class TrainRelogRecovery {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final TrainRelogState<ServerPlayer> STATE = new TrainRelogState<>();

    private TrainRelogRecovery() {}

    public static void register(IEventBus bus) {
        if (!ModList.get().isLoaded("sable")) {
            return;
        }
        bus.addListener(TrainRelogRecovery::onServerTick);
        bus.addListener(TrainRelogRecovery::onLogout);
        bus.addListener(TrainRelogRecovery::onServerStopping);
        bus.addListener(TrainRelogRecovery::onServerStopped);
    }

    /** Wraps {@code Entity#load} of a player. */
    public static void loadPlayer(ServerPlayer player, CompoundTag tag, Runnable load) {
        // Only a login loads a player without a connection; any other load is already in the
        // right level and stays Sable's business.
        SavedLogin login = player.connection == null ? TrainRelogPolicy.savedLogin(tag) : null;
        if (login == null) {
            load.run();
            return;
        }
        STATE.remember(player, login);
        TrainRelogPolicy.loadWithoutLoginPoint(tag, login, load);
    }

    public static void onLevelAssigned(ServerPlayer player, Optional<CompoundTag> tag) {
        SavedLogin login = STATE.consume(player);
        if (login == null) {
            return;
        }
        // Sable drops the saved vehicle when it restores a player. Do the same when the train is
        // gone, or vanilla rebuilds the train's seat at the old spot and sits the player on it.
        tag.ifPresent(saved -> saved.remove("RootVehicle"));
        ResourceKey<Level> origin = player.level().dimension();
        Watch watch = login.restoresIn(origin)
                ? TrainRelogSable.restore(player, login.point())
                : new Watch(origin, null, null, null);
        STATE.watch(player, watch);
        if (watch.train != null) {
            LOGGER.info("Returning {} to train {} at {}", player.getScoreboardName(), watch.train, player.position());
        }
    }

    /** Adds the login point where Sable writes none: still waiting for the train, or mid-jump. */
    public static void onPlayerSaved(ServerPlayer player, CompoundTag tag) {
        if (tag.contains(TrainRelogPolicy.LOGIN_POINT)) {
            return;
        }
        Watch watch = STATE.watchOf(player);
        UUID point = null;
        if (watch != null) {
            point = watch.origin.equals(player.level().dimension()) ? watch.point : null;
        } else if (TrainRelogPolicy.mayBeMidJump(player.isAlive(), player.isSpectator(), player.onGround(),
                player.getAbilities().flying, player.isFallFlying(), player.isPassenger())) {
            point = TrainRelogSable.midJumpLoginPoint(player);
        }
        if (point != null) {
            tag.putUUID(TrainRelogPolicy.LOGIN_POINT, point);
        }
    }

    private static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (!STATE.isIdle()) {
            STATE.advance((player, watch) -> step(server, player, watch))
                    .forEach(settled -> settle(server, settled));
        }
        TrainRelogTickets.tickHandoffs(TrainRelogSable::isOnForceLoadedTrain);
    }

    private static Step step(MinecraftServer server, ServerPlayer player, Watch watch) {
        if (server.getPlayerList().getPlayer(player.getUUID()) != player) {
            return Step.DROP;
        }
        ServerLevel level = player.serverLevel();
        boolean inOrigin = level.dimension().equals(watch.origin);
        boolean trainLoaded = inOrigin && TrainRelogSable.isLoaded(level, watch.train);
        Step step = TrainRelogPolicy.next(player.isAlive(), inOrigin, TrainRelogSable.isFrozen(player),
                trainLoaded, watch.trainWasLoaded, TrainRelogSable.isOnTrain(player));
        watch.trainWasLoaded = trainLoaded;
        if (step == Step.WAIT && !trainLoaded) {
            // Every tick: the train moves from disk to memory meanwhile, and an autosave can move
            // it back or to another chunk.
            TrainRelogTickets.hold(player, TrainRelogSable.planTickets(player, watch));
        }
        return step;
    }

    private static void settle(MinecraftServer server, Settled<ServerPlayer> settled) {
        ServerPlayer player = settled.player();
        Watch watch = settled.watch();
        if (settled.step() == Step.DROP) {
            TrainRelogTickets.release(player);
            return;
        }
        ServerLevel origin = server.getLevel(watch.origin);
        if (origin != null && watch.point != null) {
            TrainRelogSable.forgetPoint(origin, watch.point);
        }
        switch (settled.step()) {
            case BOARD -> {
                TrainRelogSable.board(player, watch);
                TrainRelogTickets.handOff(player);
            }
            case ABOARD -> TrainRelogTickets.handOff(player);
            case CANCEL -> {
                TrainRelogTickets.release(player);
                TrainRelogSable.unfreeze(player);
            }
            case WARP -> {
                TrainRelogTickets.release(player);
                LOGGER.info("The train {} logged out on is gone or did not load in time, returning them to spawn",
                        player.getScoreboardName());
                WarpGateReturnHandler.returnToSpawn(player);
            }
            default -> throw new IllegalStateException("Not a settled step: " + settled.step());
        }
    }

    private static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        // Only the tickets: the player is saved after this event, see TrainRelogState#watchOf.
        if (event.getEntity() instanceof ServerPlayer player) {
            TrainRelogTickets.release(player);
        }
    }

    private static void onServerStopping(ServerStoppingEvent event) {
        // Players are saved after this event too.
        TrainRelogTickets.releaseAll();
    }

    private static void onServerStopped(ServerStoppedEvent event) {
        STATE.clear();
    }
}
