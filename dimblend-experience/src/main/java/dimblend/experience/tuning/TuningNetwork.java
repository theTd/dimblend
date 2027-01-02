package dimblend.experience.tuning;

import dimblend.experience.DimBlend;
import dimblend.experience.network.ClientPayloadReceiver;
import dimblend.experience.tuning.perf.PerfCheckReportPayload;
import dimblend.experience.tuning.perf.PerfCheckRequestPayload;
import dimblend.experience.tuning.perf.PerfCheckService;
import java.util.Arrays;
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
     * one-shot speed gate with the consist-level 4/2 m/s one-shot state machine, so the knob no longer exists),
     * v36 adds the draft/confirm transaction: the snapshot carries a trailing {@code requestId} (ack correlation)
     * and a new {@code TuningBatchEditPayload} commits every staged value plus the spyglass sources in one
     * server-side transaction. The single-value edit path survives only to reject old clients with
     * {@code batch_required}. v37 removes the dead {@code deadman_radius} (the unattended check is a pure Sable
     * mount, never a radius) and appends two options at the very end: {@code deadman_grace_seconds} (the silent
     * 8 s unattended-brake grace, 0 = immediate) and {@code shear_pin_recipes} (the shear-pin / overstress-clutch /
     * kinetic-bridge recipe switch, {@code /reload} territory). v38 appends {@code fishing_abundance}
     * (the fishing water-abundance action-bar/blocking switch, owned by experience's server config).
     * v39 appends {@code kill_feed_global} (the global kill-feed broadcast switch, owned by
     * experience's server config; available whenever {@code tacz} is installed, while the optional
     * {@code tacz_kill_feed} mod only supplies the client-side formatting/filters).
     * v40 appends {@code fuel_cell_extra_loss} (the Fuel Cell extra efficiency factor, owned by
     * experience's server config, default 0.8, range 0.2..1.0).
     * v41 appends {@code alternator_idle_drain_fe_per_sec} (the Alternator self-discharge rate in FE/s,
     * integer 0..10000, default 100, owned by experience's server config, gated by {@code createaddition}).
     * v42 appends {@code gunshot_loudness_percent} (TaCZ gunshot raw loudness global multiplier in %,
     * integer 0..200, default 50, owned by experience's server config, gated by {@code tacz}).
     */
    public static final String PROTOCOL_VERSION = "42";

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar(PROTOCOL_VERSION);
        registrar.playToServer(TuningEditPayload.TYPE, TuningEditPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> {
                    if (context.player() instanceof ServerPlayer player) {
                        handle(player, payload);
                    }
                }));
        registrar.playToServer(TuningBatchEditPayload.TYPE, TuningBatchEditPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> {
                    if (context.player() instanceof ServerPlayer player) {
                        TuningBatchHandler.handle(player, payload);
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
        send(player, true, "", "");
    }

    private static void handle(ServerPlayer player, TuningEditPayload payload) {
        if (payload.option().isEmpty()) {
            open(player);
            return;
        }
        // Every value write now goes through TuningBatchEditPayload so the whole draft is committed
        // atomically (one save per config owner, reverse rollback on failure). Keeping this path open
        // for non-empty ids would let an old client (or a forged packet) bypass the transaction.
        send(player, false, payload.option(), "batch_required");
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
        PacketDistributor.sendToPlayer(player, new TuningSnapshotPayload(open, true, mask,
                Arrays.stream(TuningOption.values()).map(TuningSettings::get).toList(), acknowledged, message, 0));
    }

    private TuningNetwork() {
    }
}
