package dimblend.coop;

import dimblend.DimBlendRegistries;
import dimblend.command.DimBlendCommands;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerRespawnPositionEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;

public final class CoopPlayerSpawning {
    // A failed login cannot leave a returning flag for a different player instance on retry.
    private static final Set<ServerPlayer> LOADED_PLAYERS = Collections.newSetFromMap(new WeakHashMap<>());

    private CoopPlayerSpawning() {}

    public static void register(IEventBus bus) {
        bus.addListener(CoopPlayerSpawning::onLoadFromFile);
        bus.addListener(EventPriority.HIGH, CoopPlayerSpawning::onLogin);
        bus.addListener(CoopPlayerSpawning::onLogout);
        bus.addListener(CoopPlayerSpawning::onRespawn);
        bus.addListener(CoopPlayerSpawning::onServerStopping);
    }

    private static void onLoadFromFile(PlayerEvent.LoadFromFile event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            LOADED_PLAYERS.add(player);
        }
    }

    private static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        boolean returning = LOADED_PLAYERS.remove(player);
        boolean firstEntrant = CoopSpawnData.get(player.serverLevel().getServer()).recordFirstEntrant(player.getUUID());
        if (returning) {
            return;
        }
        if (firstEntrant) {
            // 新建存档后首个进入的玩家直接触发 /dimblend 原点传送（无需 OP 权限）
            if (!player.serverLevel().dimension().equals(DimBlendRegistries.ROTATING_LEVEL)
                    && DimBlendCommands.teleportPlayerToOrigin(player)) {
                resetMotion(player);
            }
            return;
        }
        ServerLevel rotating = rotatingLevel(player);
        if (rotating != null) {
            CoopTrainSpawnLocator.findLanding(rotating).ifPresent(pos -> {
                player.teleportTo(rotating, pos.x, pos.y, pos.z, player.getYRot(), 0.0F);
                resetMotion(player);
            });
        }
    }

    private static void onRespawn(PlayerRespawnPositionEvent event) {
        if (event.isFromEndFight() || !(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        if (hasPersonalSpawn(player) && !event.getDimensionTransition().missingRespawnBlock()) {
            return;
        }
        ServerLevel rotating = rotatingLevel(player);
        if (rotating != null) {
            CoopTrainSpawnLocator.findLanding(rotating).ifPresent(pos ->
                    event.setDimensionTransition(new DimensionTransition(rotating, pos, Vec3.ZERO,
                            player.getYRot(), 0.0F, DimensionTransition.DO_NOTHING)));
        }
    }

    private static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        LOADED_PLAYERS.remove(event.getEntity());
    }

    private static void onServerStopping(ServerStoppingEvent event) {
        LOADED_PLAYERS.clear();
    }

    static boolean hasPersonalSpawn(ServerPlayer player) {
        return player.getRespawnPosition() != null
                && player.serverLevel().getServer().getLevel(player.getRespawnDimension()) != null;
    }

    static ServerLevel rotatingLevel(ServerPlayer player) {
        return player.serverLevel().getServer().getLevel(DimBlendRegistries.ROTATING_LEVEL);
    }

    public static void resetMotion(ServerPlayer player) {
        player.setDeltaMovement(Vec3.ZERO);
        player.resetFallDistance();
        player.hurtMarked = true;
    }
}
