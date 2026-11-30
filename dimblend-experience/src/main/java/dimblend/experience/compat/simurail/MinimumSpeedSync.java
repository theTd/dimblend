package dimblend.experience.compat.simurail;

import dimblend.experience.network.ClientPayloadReceiver;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * "低于最低速牵引"集合的服务端采集与同步（2026-11-25 LOCKED #2）。
 *
 * <p>数据源是核心模组的 {@code MinimumSpeedState.activePushingSubLevels}（经
 * {@link MinimumSpeedBridge} 桥接，核心缺席时恒为空集）。每 tick 对比快照，
 * <b>只在变化时</b>向维度广播。玩家登录、换维度和重生时单独收到完整快照。</p>
 */
public final class MinimumSpeedSync {

    public static final ClientPayloadReceiver<MinimumSpeedActivePayload> ACTIVE_RECEIVER = new ClientPayloadReceiver<>();

    private static final Map<ResourceKey<Level>, Set<UUID>> LAST_SENT = new HashMap<>();

    public static void register() {
        if (ModList.get().isLoaded("simurail")) {
            NeoForge.EVENT_BUS.addListener(MinimumSpeedSync::onLevelTick);
        }
        NeoForge.EVENT_BUS.addListener(MinimumSpeedSync::onLoggedIn);
        NeoForge.EVENT_BUS.addListener(MinimumSpeedSync::onDimensionChanged);
        NeoForge.EVENT_BUS.addListener(MinimumSpeedSync::onRespawn);
        NeoForge.EVENT_BUS.addListener(MinimumSpeedSync::onLevelUnload);
        NeoForge.EVENT_BUS.addListener(MinimumSpeedSync::onServerStopping);
    }

    /** Reuse the deadman network's protocol and registrar. */
    public static void registerPayloads(PayloadRegistrar registrar) {
        registrar.playToClient(
                MinimumSpeedActivePayload.TYPE,
                MinimumSpeedActivePayload.STREAM_CODEC,
                ACTIVE_RECEIVER::handle);
    }

    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        Set<UUID> current = MinimumSpeedBridge.activePushingSubLevels(level);
        ResourceKey<Level> dimension = level.dimension();
        Set<UUID> previous = LAST_SENT.get(dimension);
        if (previous != null && previous.equals(current)) {
            return;
        }
        LAST_SENT.put(dimension, Set.copyOf(current));
        MinimumSpeedActivePayload payload = snapshot(level, current);
        for (ServerPlayer player : level.players()) {
            PacketDistributor.sendToPlayer(player, payload);
        }
    }

    private static void onLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        sendCurrent(event.getEntity());
    }

    private static void onDimensionChanged(PlayerEvent.PlayerChangedDimensionEvent event) {
        sendCurrent(event.getEntity());
    }

    private static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        sendCurrent(event.getEntity());
    }

    private static void sendCurrent(Player entity) {
        if (entity instanceof ServerPlayer player) {
            ServerLevel level = player.serverLevel();
            Set<UUID> current = ModList.get().isLoaded("simurail")
                    ? MinimumSpeedBridge.activePushingSubLevels(level) : Set.of();
            PacketDistributor.sendToPlayer(player, snapshot(level, current));
        }
    }

    private static MinimumSpeedActivePayload snapshot(ServerLevel level, Set<UUID> current) {
        return new MinimumSpeedActivePayload(level.dimension().location(), List.copyOf(current));
    }

    private static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) {
            LAST_SENT.remove(level.dimension());
        }
    }

    private static void onServerStopping(ServerStoppingEvent event) {
        LAST_SENT.clear();
    }

    private MinimumSpeedSync() {
    }
}
