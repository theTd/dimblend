package dimblend.experience.tuning.perf;

import dimblend.experience.DimBlend;
import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** Server handler for checklist requests; same permission gate as the tuning panel (level 2). */
@EventBusSubscriber(modid = DimBlend.MODID)
public final class PerfCheckService {
    private static final long COOLDOWN_NANOS = TimeUnit.SECONDS.toNanos(2);
    private static final Map<UUID, Long> LAST_REQUEST = new HashMap<>();

    static boolean tryAcquire(UUID playerId, long now) {
        Long previous = LAST_REQUEST.get(playerId);
        if (previous != null && now - previous < COOLDOWN_NANOS) {
            return false;
        }
        LAST_REQUEST.put(playerId, now);
        return true;
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        forget(event.getEntity().getUUID());
    }

    static void forget(UUID playerId) {
        LAST_REQUEST.remove(playerId);
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        clear();
    }

    static void clear() {
        LAST_REQUEST.clear();
    }

    public static void handle(ServerPlayer player, PerfCheckRequestPayload request) {
        if (!player.hasPermissions(2)) {
            PacketDistributor.sendToPlayer(player, new PerfCheckReportPayload(List.of(), "no_permission"));
            return;
        }
        if (!tryAcquire(player.getUUID(), System.nanoTime())) {
            PacketDistributor.sendToPlayer(player, new PerfCheckReportPayload(List.of(), "rate_limited"));
            return;
        }
        String message = "";
        if (!request.fix().isEmpty()) {
            PerfCheck check = PerfCheck.byId(request.fix());
            try {
                message = check != null && ServerPerfChecks.fix(player.server, check) ? "fixed" : "fix_unavailable";
            } catch (IOException | RuntimeException failure) {
                DimBlend.LOGGER.error("Performance checklist fix {} failed", request.fix(), failure);
                message = "fix_failed";
            }
        }
        PacketDistributor.sendToPlayer(player,
                new PerfCheckReportPayload(ServerPerfChecks.collect(player.server), message));
    }

    private PerfCheckService() {
    }
}
