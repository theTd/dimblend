package dimblend.coop;

import dev.ryanhcode.sable.companion.SableCompanion;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import javax.annotation.Nullable;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

public final class WarpGateReturnHandler {
    private static final int COOLDOWN_TICKS = 20;
    private static final Map<ServerPlayer, ServerLevel> PENDING = new HashMap<>();
    private static final Map<UUID, Integer> LAST_RETURN = new HashMap<>();

    private WarpGateReturnHandler() {}

    public static void register(IEventBus bus) {
        bus.addListener(WarpGateReturnHandler::onServerTick);
        bus.addListener(WarpGateReturnHandler::onLogout);
        bus.addListener(WarpGateReturnHandler::onServerStopping);
    }

    public static void onPlayerTouchGate(ServerPlayer player) {
        ServerLevel origin = player.serverLevel();
        int now = origin.getServer().getTickCount();
        if (cooldownElapsed(LAST_RETURN.get(player.getUUID()), now) && canReturn(player)) {
            PENDING.putIfAbsent(player, origin);
        }
    }

    private static boolean canReturn(ServerPlayer player) {
        return isPedestrian(player.isAlive(), player.isCreative(), player.isSpectator(),
                () -> SableCompanion.INSTANCE.getTrackingOrVehicleSubLevel(player) != null);
    }

    static boolean isPedestrian(boolean alive, boolean creative, boolean spectator, BooleanSupplier onSable) {
        return alive && !creative && !spectator && !onSable.getAsBoolean();
    }

    static boolean cooldownElapsed(@Nullable Integer last, int now) {
        return last == null || now - last >= COOLDOWN_TICKS;
    }

    private static void onServerTick(ServerTickEvent.Post event) {
        if (PENDING.isEmpty()) {
            return;
        }
        // entityInside may run mid-move, including for packet-driven moves. Teleport once both
        // entity and level ticks have finished so the source tick cannot overwrite the move.
        var requests = Map.copyOf(PENDING);
        PENDING.clear();
        requests.forEach((player, origin) -> {
            if (player.serverLevel() != origin || origin.getServer() != event.getServer() || !canReturn(player)) {
                return;
            }
            LAST_RETURN.put(player.getUUID(), event.getServer().getTickCount());
            returnToSpawn(player);
        });
    }

    private static void returnToSpawn(ServerPlayer player) {
        DimensionTransition personal = CoopPlayerSpawning.hasPersonalSpawn(player) ? personalSpawn(player) : null;
        player.stopRiding();
        if (usablePersonalSpawn(personal != null, personal != null && personal.missingRespawnBlock())
                && player.changeDimension(personal) != null) {
            CoopPlayerSpawning.resetMotion(player);
            return;
        }

        // A server travel rule may decline a cross-dimension personal spawn. A rotating ground
        // landing still lets the pedestrian leave the gate safely in that case.
        ServerLevel rotating = CoopPlayerSpawning.rotatingLevel(player);
        Optional<Vec3> ground = CoopTrainSpawnLocator.findLanding(rotating)
                .or(() -> CoopTrainSpawnLocator.findDepotLanding(rotating));
        DimensionTransition fallback = rotating != null && ground.isPresent()
                ? new DimensionTransition(rotating, ground.get(), Vec3.ZERO, player.getYRot(), 0.0F,
                        DimensionTransition.DO_NOTHING)
                : new DimensionTransition(player.serverLevel().getServer().overworld(), player,
                        DimensionTransition.DO_NOTHING);
        if (player.changeDimension(fallback) == null) {
            player.changeDimension(new DimensionTransition(player.serverLevel(), player, DimensionTransition.DO_NOTHING));
        }
        CoopPlayerSpawning.resetMotion(player);
    }

    static boolean usablePersonalSpawn(boolean hasRespawnPoint, boolean missingRespawnBlock) {
        return hasRespawnPoint && !missingRespawnBlock;
    }

    @Nullable
    private static DimensionTransition personalSpawn(ServerPlayer player) {
        if (ModList.get().isLoaded("sable") && MovingSpawn.hasTrackingPoint(player)) {
            return MovingSpawn.resolve(player);
        }
        // NeoForge only spends an anchor charge when keepInventory is false.
        return player.findRespawnPositionAndUseSpawnBlock(true, DimensionTransition.DO_NOTHING);
    }

    private static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        PENDING.remove(event.getEntity());
        LAST_RETURN.remove(event.getEntity().getUUID());
    }

    private static void onServerStopping(ServerStoppingEvent event) {
        PENDING.clear();
        LAST_RETURN.clear();
    }
}
