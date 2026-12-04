package dimblend.experience.tuning;

import dimblend.experience.DimBlend;
import dimblend.experience.network.ClientPayloadReceiver;
import dimblend.experience.tuning.perf.PerfCheckReportPayload;
import dimblend.experience.tuning.perf.PerfCheckRequestPayload;
import dimblend.experience.tuning.perf.PerfCheckService;
import java.util.Arrays;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

@EventBusSubscriber(modid = DimBlend.MODID, bus = EventBusSubscriber.Bus.MOD)
public final class TuningNetwork {

    public static final ClientPayloadReceiver<TuningSnapshotPayload> SNAPSHOT_RECEIVER = new ClientPayloadReceiver<>();
    public static final ClientPayloadReceiver<PerfCheckReportPayload> PERF_REPORT_RECEIVER = new ClientPayloadReceiver<>();
    /**
     * Snapshot protocol version. The snapshot carries one value per option, so adding or removing an option
     * changes the wire length: v27 dropped the nine train horn pitch presets, v28 added the observer blaze
     * detection radius, v29 adds the station carriage limit, v30 removes the four radio knobs (they moved to
     * the jukebox tuning screen in {@code dimblend-radio}, which now owns their server round-trip), v31 adds
     * the eight Dragon Chase options (present but unavailable without {@code dimblend_dragonchase}), v32 widens
     * the option/acknowledged UTF-8 wire limit from 32 to 64 characters for the Dragon Chase option IDs, v33 adds
     * the ninth Dragon Chase option (the nest's minimum keep-away distance), v34 adds the tenth (the HUD's
     * random End-region reveal switch), v35 removes the brake sound speed threshold (batch 1204 replaced the
     * one-shot speed gate with the consist-level 4/2 m/s one-shot state machine, so the knob no longer exists).
     */
    public static final String PROTOCOL_VERSION = "35";

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar(PROTOCOL_VERSION);
        registrar.playToServer(TuningEditPayload.TYPE, TuningEditPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> {
                    if (context.player() instanceof ServerPlayer player) {
                        handle(player, payload);
                    }
                }));
        registrar.playToClient(TuningSnapshotPayload.TYPE, TuningSnapshotPayload.STREAM_CODEC,
                SNAPSHOT_RECEIVER::handle);
        registrar.playToServer(PerfCheckRequestPayload.TYPE, PerfCheckRequestPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> {
                    if (context.player() instanceof ServerPlayer player) {
                        PerfCheckService.handle(player, payload);
                    }
                }));
        registrar.playToClient(PerfCheckReportPayload.TYPE, PerfCheckReportPayload.STREAM_CODEC,
                PERF_REPORT_RECEIVER::handle);
    }

    public static void open(ServerPlayer player) {
        if (!player.hasPermissions(2)) {
            player.sendSystemMessage(Component.translatable(TuningOption.PREFIX + "no_permission"));
            return;
        }
        send(player, true, "", "");
    }

    private static void handle(ServerPlayer player, TuningEditPayload payload) {
        if (payload.option().isEmpty()) {
            open(player);
            return;
        }
        if (!player.hasPermissions(2)) {
            send(player, false, payload.option(), "no_permission");
            return;
        }
        TuningOption option = TuningOption.byId(payload.option());
        if (option == null || !option.isValid(payload.value())) {
            send(player, false, payload.option(), "invalid");
            return;
        }
        if (!TuningSettings.available(option)) {
            send(player, false, payload.option(), "unavailable");
            return;
        }
        double previous = TuningSettings.get(option);
        try {
            TuningSettings.set(option, payload.value());
        } catch (RuntimeException failure) {
            try {
                TuningSettings.set(option, previous);
            } catch (RuntimeException rollbackFailure) {
                failure.addSuppressed(rollbackFailure);
            }
            DimBlend.LOGGER.error("Could not save tuning option {}", option.id(), failure);
            send(player, false, option.id(), "save_failed");
            return;
        }
        for (ServerPlayer recipient : player.server.getPlayerList().getPlayers()) {
            send(recipient, false, recipient == player ? option.id() : "", recipient == player ? "saved" : "");
        }
    }

    public static void broadcast(MinecraftServer server) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            send(player, false, "", "");
        }
    }

    public static void send(ServerPlayer player, boolean open, String acknowledged, String message) {
        long mask = 0;
        for (TuningOption option : TuningOption.values()) {
            if (TuningSettings.available(option)) {
                mask |= 1L << option.ordinal();
            }
        }
        PacketDistributor.sendToPlayer(player, new TuningSnapshotPayload(open, player.hasPermissions(2), mask,
                Arrays.stream(TuningOption.values()).map(TuningSettings::get).toList(), acknowledged, message));
    }

    private TuningNetwork() {
    }
}
