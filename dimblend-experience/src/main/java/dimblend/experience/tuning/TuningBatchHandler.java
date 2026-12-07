package dimblend.experience.tuning;

import dimblend.experience.DimBlend;
import dimblend.spyglass.api.SpyglassTuning;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameRules;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Server side of the confirmed batch: validates every entry, stages every owner, saves each dirty
 * config exactly once, then projects the runtime side. Any failure unwinds the whole batch in
 * reverse (in-memory values first, then the files, then the game rule and source list), and a
 * rollback that itself fails blocks all later commits and dumps the restore material in the log.
 *
 * <p>Anyone may commit: the panel is a shared server control surface, not an operator toy. That is
 * why the safeguards here are correctness (all-or-nothing, one batch per player, short throttle,
 * idempotent re-ack), not a permission check.
 */
public final class TuningBatchHandler {
    /** One batch per player may run at a time; a second packet sees {@code busy}. */
    private static final Map<UUID, InFlight> IN_FLIGHT = new HashMap<>();
    /** Last finished batch per player, kept for same-id ACK retransmission after a lost reply. */
    private static final Map<UUID, Completed> COMPLETED = new HashMap<>();
    private static final int MIN_INTERVAL_TICKS = 5;
    /** Daily-driver guard: an unresolved rollback must not be papered over by the next batch. */
    private static boolean blocked;
    private static String blockedReason = "";

    /** Entry point registered by {@code TuningNetwork} for {@link TuningBatchEditPayload}. */
    public static void handle(ServerPlayer player, TuningBatchEditPayload payload) {
        if (player.isRemoved() || player.connection == null || player.serverLevel() == null) {
            return;
        }
        if (blocked) {
            send(player, false, "", "restore_failed", payload.requestId());
            return;
        }
        MinecraftServer server = player.serverLevel().getServer();
        UUID uuid = player.getUUID();
        long now = server.getTickCount();

        InFlight running = IN_FLIGHT.get(uuid);
        if (running != null && running.requestId() != payload.requestId()) {
            send(player, false, "", "busy", payload.requestId());
            return;
        }
        Completed completed = COMPLETED.get(uuid);
        if (completed != null) {
            if (completed.requestId() == payload.requestId()) {
                // The reply was lost: retransmit the stored ACK instead of applying the batch twice.
                send(player, false, completed.acknowledged(), completed.message(), payload.requestId());
                return;
            }
            if (now - completed.tick() < MIN_INTERVAL_TICKS) {
                send(player, false, "", "throttled", payload.requestId());
                return;
            }
        }

        BatchPlan plan;
        try {
            plan = validate(player, payload);
        } catch (Rejection rejection) {
            send(player, false, rejection.acknowledged, rejection.getMessage(), payload.requestId());
            return;
        } catch (RuntimeException failure) {
            // A registry/catalog read failed before anything was staged: answer instead of letting
            // the client sit out its 200-tick timeout with no explanation.
            DimBlend.LOGGER.error("Could not validate tuning batch {}", payload.requestId(), failure);
            send(player, false, "", "save_failed", payload.requestId());
            return;
        }

        IN_FLIGHT.put(uuid, new InFlight(payload.requestId()));
        try {
            commit(player, server, plan, payload.requestId());
            COMPLETED.put(uuid, new Completed(payload.requestId(), now, "", "saved"));
        } catch (Rejection rejection) {
            IN_FLIGHT.remove(uuid);
            COMPLETED.put(uuid, new Completed(payload.requestId(), now,
                    rejection.acknowledged, rejection.getMessage()));
            send(player, false, rejection.acknowledged, rejection.getMessage(), payload.requestId());
            // Everyone else's drafts stay untouched on a rejection.
            return;
        } finally {
            IN_FLIGHT.remove(uuid);
        }

        for (ServerPlayer recipient : server.getPlayerList().getPlayers()) {
            boolean sender = recipient == player;
            send(recipient, false, "", sender ? "saved" : "", sender ? payload.requestId() : 0);
        }
    }

    // ---------------------------------------------------------------- validation

    /** Validated, normalized batch: later option entries win, source entries keep their order. */
    record BatchPlan(LinkedHashMap<TuningOption, Double> edits, LinkedHashMap<String, Boolean> sources) {
    }

    private static BatchPlan validate(ServerPlayer player, TuningBatchEditPayload payload) {
        LinkedHashMap<TuningOption, Double> edits = new LinkedHashMap<>();
        for (TuningBatchEditPayload.Edit edit : payload.edits()) {
            TuningOption option = TuningOption.byId(edit.option());
            if (option == null) {
                throw new Rejection("invalid", edit.option());
            }
            if (option.isCheckbox() != edit.checkbox()) {
                throw new Rejection("invalid", option.id());
            }
            // Validate the raw value first: clamping must never turn an out-of-range value into a
            // valid one ("-1 means minimum"), and NaN/Infinity are rejected here.
            if (!option.isValid(edit.value())) {
                throw new Rejection("invalid", option.id());
            }
            if (!TuningSettings.available(option)) {
                throw new Rejection("unavailable", option.id());
            }
            edits.put(option, normalize(option, edit.value()));
        }

        LinkedHashMap<String, Boolean> sources = new LinkedHashMap<>();
        if (!payload.sourceEdits().isEmpty()) {
            if (!spyglassPresent()) {
                throw new Rejection("unavailable", "");
            }
            Set<String> known = SpyglassAccess.catalogNamespaces(player.serverLevel());
            for (TuningBatchEditPayload.SourceEdit edit : payload.sourceEdits()) {
                if ("minecraft".equals(edit.namespace()) || !known.contains(edit.namespace())) {
                    throw new Rejection("invalid", "");
                }
                sources.put(edit.namespace(), edit.enabled());
            }
        }
        return new BatchPlan(edits, sources);
    }

    /** Values that already passed {@link TuningOption#isValid} only get their edge cases trimmed. */
    private static double normalize(TuningOption option, double value) {
        double bounded = Math.max(option.minimum(), Math.min(option.maximum(), value));
        return bounded == 0.0D ? 0.0D : bounded; // -0.0 -> 0.0 for stable wire/file output
    }

    // ---------------------------------------------------------------- transaction

    private static void commit(ServerPlayer player, MinecraftServer server, BatchPlan plan, int requestId) {
        Map<TuningOption, Double> previous = new LinkedHashMap<>();
        for (TuningOption option : plan.edits().keySet()) {
            previous.put(option, TuningSettings.get(option));
        }
        Set<TuningOption.Owner> owners = new LinkedHashSet<>();
        for (TuningOption option : plan.edits().keySet()) {
            owners.add(option.owner());
        }
        boolean keepInventory = plan.edits().containsKey(TuningOption.KEEP_INVENTORY);
        boolean keepBefore = server.getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY);

        Set<String> disabledBefore = Set.of();
        List<String> storedBefore = List.of();
        Set<String> disabledTarget = Set.of();
        boolean sourceChanged = false;
        if (!plan.sources().isEmpty()) {
            disabledBefore = SpyglassAccess.disabledSources();
            LinkedHashSet<String> target = new LinkedHashSet<>(disabledBefore);
            for (Map.Entry<String, Boolean> entry : plan.sources().entrySet()) {
                if (entry.getValue()) {
                    target.remove(entry.getKey());
                } else {
                    target.add(entry.getKey());
                }
            }
            disabledTarget = Set.copyOf(target);
            sourceChanged = !disabledTarget.equals(disabledBefore);
            if (sourceChanged) {
                storedBefore = SpyglassAccess.storedDisabledEntries();
            }
        }

        RollbackPlan rollback = new RollbackPlan();
        // Registered in forward order; run() walks them backwards. That restores the in-memory
        // originals first, then rewrites every owner's file with those originals, then re-applies the
        // Sable runtime, the game rule, and finally the spyglass source list.
        if (sourceChanged) {
            Set<String> restoreDisabled = Set.copyOf(disabledBefore);
            rollback.register(() -> {
                SpyglassAccess.stage(restoreDisabled);
                SpyglassAccess.save();
            });
        }
        if (keepInventory) {
            rollback.register(() -> {
                GameRules.BooleanValue rule = server.getGameRules().getRule(GameRules.RULE_KEEPINVENTORY);
                if (rule.get() != keepBefore) {
                    rule.set(keepBefore, server);
                }
            });
        }
        if (owners.contains(TuningOption.Owner.SABLE)) {
            rollback.register(() -> TuningSettings.project(TuningOption.Owner.SABLE, server));
        }
        for (TuningOption.Owner owner : commitOrder(owners)) {
            if (owner == TuningOption.Owner.EXPERIENCE) {
                rollback.register(() -> {
                    // The rollback's own experience save must not publish a second snapshot.
                    TuningConfigEvents.noteSelfSave();
                    TuningSettings.persist(owner);
                });
            } else {
                rollback.register(() -> TuningSettings.persist(owner));
            }
        }
        for (Map.Entry<TuningOption, Double> entry : previous.entrySet()) {
            rollback.register(() -> TuningSettings.stage(entry.getKey(), entry.getValue()));
        }

        try {
            for (Map.Entry<TuningOption, Double> entry : plan.edits().entrySet()) {
                TuningSettings.stage(entry.getKey(), entry.getValue());
            }
            for (TuningOption.Owner owner : commitOrder(owners)) {
                // Only experience's own config reload is delivered to this mod's event bus; other
                // owners' ModConfigEvent.Reloading never reaches TuningConfigEvents, so counting
                // their saves would leave stale tokens that swallow a later external reload.
                if (owner == TuningOption.Owner.EXPERIENCE) {
                    TuningConfigEvents.noteSelfSave();
                }
                TuningSettings.persist(owner);
            }
            for (TuningOption.Owner owner : commitOrder(owners)) {
                TuningSettings.project(owner, server);
            }
            if (keepInventory) {
                KeepInventoryConfigSync.push(server);
            }
            if (sourceChanged) {
                // Spyglass owns its own ModConfig event bus: counting a token here would never be
                // consumed and would later swallow an experience config reload.
                SpyglassAccess.stage(disabledTarget);
                SpyglassAccess.save();
            }
        } catch (RuntimeException | Error failure) {
            DimBlend.LOGGER.error("Tuning batch {} failed; rolling back {} edits",
                    requestId, plan.edits().size(), failure);
            boolean restoreFailed = rollback.run((step, restoreFailure) ->
                    DimBlend.LOGGER.error("Tuning batch rollback step failed", restoreFailure));
            // Tokens belong to saves; anything left here has no pending echo and must not swallow a
            // later external reload.
            TuningConfigEvents.resetSelfSaveTokens();
            if (restoreFailed) {
                blocked = true;
                blockedReason = "request " + requestId;
                // Restore material: a human must be able to recover every owner by hand.
                DimBlend.LOGGER.error("[tuning-batch] restore material ({}): previous={}, keepInventory={}, "
                                + "disabledSources={}, storedDisabled={}",
                        blockedReason, previous, keepBefore, disabledBefore, storedBefore);
            }
            throw new Rejection(restoreFailed ? "restore_failed" : "save_failed", "");
        }

        if (sourceChanged) {
            try {
                SpyglassAccess.notifyCommitted(server, player.getUUID());
            } catch (RuntimeException notifyFailure) {
                // The files are consistent; only the notification failed, so do not roll back.
                DimBlend.LOGGER.error("Could not notify Spyglass viewers after a committed batch", notifyFailure);
            }
        }
    }

    /** Deterministic owner order: experience first, optional owners after, Spyglass outside this list. */
    static List<TuningOption.Owner> commitOrder(Set<TuningOption.Owner> owners) {
        List<TuningOption.Owner> order = new ArrayList<>(owners.size());
        for (TuningOption.Owner owner : List.of(TuningOption.Owner.EXPERIENCE,
                TuningOption.Owner.SABLE, TuningOption.Owner.SIMURAIL,
                TuningOption.Owner.CARWASH, TuningOption.Owner.DRAGON_CHASE)) {
            if (owners.contains(owner)) {
                order.add(owner);
            }
        }
        return order;
    }

    // ---------------------------------------------------------------- plumbing

    /** Empties per-player state on logout / shutdown. */
    public static void forget(ServerPlayer player) {
        if (player != null) {
            IN_FLIGHT.remove(player.getUUID());
            COMPLETED.remove(player.getUUID());
        }
    }

    public static void reset() {
        IN_FLIGHT.clear();
        COMPLETED.clear();
        blocked = false;
        blockedReason = "";
        TuningConfigEvents.resetSelfSaveTokens();
    }

    static boolean isBlocked() {
        return blocked;
    }

    private static boolean spyglassPresent() {
        var mod = ModList.get().getModFileById("dimblend_spyglass");
        return mod != null && Files.isRegularFile(
                mod.getFile().findResource("dimblend", "spyglass", "api", "SpyglassTuning.class"));
    }

    private static void send(ServerPlayer player, boolean open, String acknowledged, String message, int requestId) {
        long mask = 0L;
        for (TuningOption option : TuningOption.values()) {
            if (TuningSettings.available(option)) {
                mask |= 1L << option.ordinal();
            }
        }
        List<Double> values = new ArrayList<>(TuningOption.values().length);
        for (TuningOption option : TuningOption.values()) {
            values.add(TuningSettings.get(option));
        }
        PacketDistributor.sendToPlayer(player, new TuningSnapshotPayload(
                open, true, mask, List.copyOf(values), acknowledged, message, requestId));
    }

    /** Ordered rollback: later registrations run first, every step runs even if an earlier one failed. */
    static final class RollbackPlan {
        private final List<Runnable> steps = new ArrayList<>();

        void register(Runnable step) {
            steps.add(step);
        }

        int size() {
            return steps.size();
        }

        boolean run(java.util.function.BiConsumer<Runnable, RuntimeException> onFailure) {
            boolean failed = false;
            for (int index = steps.size() - 1; index >= 0; index--) {
                Runnable step = steps.get(index);
                try {
                    step.run();
                } catch (Throwable failure) {
                    failed = true;
                    RuntimeException reported = failure instanceof RuntimeException runtime
                            ? runtime : new RuntimeException(failure);
                    onFailure.accept(step, reported);
                }
            }
            return failed;
        }
    }

    private record InFlight(int requestId) {
    }

    private record Completed(int requestId, long tick, String acknowledged, String message) {
    }

    /** A batch-level rejection: which row to mark red, and which lang key to show. */
    static final class Rejection extends RuntimeException {
        final String acknowledged;
        final String message;

        Rejection(String message, String acknowledged) {
            super(message + (acknowledged.isEmpty() ? "" : ": " + acknowledged), null, false, false);
            this.acknowledged = acknowledged;
            this.message = message;
        }
    }

    /**
     * Optional Spyglass hooks behind one lazy class: the outer handler loads on both sides even
     * when the spyglass jar is absent, and only this holder resolves its api.
     */
    private static final class SpyglassAccess {
        static Set<String> catalogNamespaces(ServerLevel level) {
            return new LinkedHashSet<>(SpyglassTuning.catalogNamespaces(level));
        }

        static Set<String> disabledSources() {
            return SpyglassTuning.disabledSources();
        }

        static List<String> storedDisabledEntries() {
            return SpyglassTuning.storedDisabledSourceEntries();
        }

        static void stage(Set<String> disabled) {
            SpyglassTuning.stageDisabledSources(disabled);
        }

        static void save() {
            SpyglassTuning.saveDisabledSources();
        }

        static void notifyCommitted(MinecraftServer server, UUID editor) {
            SpyglassTuning.applyCommittedSources(server, editor);
        }
    }

    private TuningBatchHandler() {
    }
}
