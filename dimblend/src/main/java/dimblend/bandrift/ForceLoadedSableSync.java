package dimblend.bandrift;

import com.mojang.logging.LogUtils;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dimblend.DimBlendRegistries;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import org.slf4j.Logger;

/**
 * Server side of the Sable trigger: collects the force-loaded sub-level ids and broadcasts them
 * with {@link ForceLoadedSablePayload}, with at least {@link ForceLoadSyncPlan#INTERVAL_TICKS}
 * ticks between broadcasts. Player baselines bypass that cadence.
 *
 * <h2>Where this is ticked from</h2>
 * <p>{@code WarpGateSableCrossing#onLevelTick} — the module's existing Sable tick host, which
 * {@code DimBlend}'s constructor already registered and which is gated on
 * {@code ModList.isLoaded("sable")} and on the rotating dimension. Ticking from there means no new
 * event listener has to be added to the entry class; the call is idempotent per game tick
 * ({@link #onLevelTick} returns immediately if it has already run on that tick), so a second,
 * duplicate call site would not double-send.</p>
 *
 * <h2>Why the server is the authority</h2>
 * <p>{@code ServerSubLevelContainer#collectForceLoadedSubLevels()} is the exact set the server keeps
 * ticking while no player is nearby — the same set that makes a train exist at all 80 blocks from
 * the nearest player. The client cannot derive it: it only knows sub-levels it has received, and
 * "received" is not "force-loaded" (a sub-level can be within tracking range of the camera but
 * barely moving, and vice versa).</p>
 *
 * <p>{@link ForceLoadedSablePayload#register} enables sending for the lifetime of the mod.
 * The cadence and last snapshots are reset at server shutdown.</p>
 */
public final class ForceLoadedSableSync {
    private static final Logger LOGGER = LogUtils.getLogger();

    private static boolean payloadRegistered;
    private static boolean warnedUnregistered;
    private static long lastSendTick = ForceLoadSyncPlan.NEVER;
    private static List<UUID> lastSent = List.of();
    private static final CollectionCadence cadence = new CollectionCadence();
    private static boolean baselineDiffers;

    private ForceLoadedSableSync() {
    }

    /** Called by {@link ForceLoadedSablePayload#register}: the payload exists, sending is safe. */
    public static void markPayloadRegistered() {
        payloadRegistered = true;
    }

    /** For a fresh world / connection: forget the cadence so the next tick re-broadcasts. */
    public static void reset() {
        warnedUnregistered = false;
        baselineDiffers = false;
        lastSendTick = ForceLoadSyncPlan.NEVER;
        lastSent = List.of();
        cadence.reset();
    }

    /** Sends the destination's current set immediately without changing the broadcast cadence. */
    public static void pushBaseline(ServerPlayer player) {
        if (!payloadRegistered || !NetworkRegistry.hasChannel(player.connection, ForceLoadedSablePayload.TYPE.id())) {
            return;
        }
        ServerLevel level = player.serverLevel();
        boolean rotating = level.dimension().equals(DimBlendRegistries.ROTATING_LEVEL);
        List<UUID> current = rotating && sablePresent() ? SableSource.forceLoaded(level) : List.of();
        PacketDistributor.sendToPlayer(player, new ForceLoadedSablePayload(current));
        // A targeted snapshot can observe a transient set between broadcasts. Reconcile it at
        // the next allowed broadcast even if the set reverts to lastSent in the meantime.
        baselineDiffers |= rotating && !current.equals(lastSent);
    }

    private static boolean sablePresent() {
        ModList mods = ModList.get();
        return mods != null && mods.isLoaded("sable");
    }

    /**
     * One server tick of the sync. Safe to call more than once per tick (it de-duplicates on the
     * level's game time) and safe to call when Sable is absent.
     */
    public static void onLevelTick(ServerLevel level) {
        if (level == null || !level.dimension().equals(DimBlendRegistries.ROTATING_LEVEL)) {
            return;
        }
        if (!payloadRegistered) {
            if (!warnedUnregistered) {
                warnedUnregistered = true;
                LOGGER.warn("[bandrift] ForceLoadedSablePayload is not registered; the Sable seam "
                        + "trigger stays client-side. Add dimblend.bandrift.ForceLoadedSablePayload.register(registrar) "
                        + "to DimBlend#onRegisterPayloads and bump the registrar version.");
            }
            return;
        }
        if (!sablePresent()) {
            return;
        }
        long now = level.getGameTime();
        if (!cadence.tryCollect(now)) {
            return;
        }
        List<UUID> current = SableSource.forceLoaded(level);
        if (!ForceLoadSyncPlan.shouldSend(now, lastSendTick, current, lastSent,
                ForceLoadSyncPlan.INTERVAL_TICKS, baselineDiffers)) {
            return;
        }
        baselineDiffers = false;
        lastSendTick = now;
        lastSent = current;
        PacketDistributor.sendToPlayersInDimension(level, new ForceLoadedSablePayload(current));
    }

    /** Rate-limits graph walks even when the last sample did not cause a broadcast. */
    static final class CollectionCadence {
        private long lastCollection = ForceLoadSyncPlan.NEVER;

        boolean tryCollect(long now) {
            if (lastCollection != ForceLoadSyncPlan.NEVER && now >= lastCollection
                    && now - lastCollection < ForceLoadSyncPlan.INTERVAL_TICKS) {
                return false;
            }
            lastCollection = now;
            return true;
        }

        void reset() {
            lastCollection = ForceLoadSyncPlan.NEVER;
        }
    }

    /** Collects the ids; the only place this class names Sable types. */
    private static final class SableSource {

        private SableSource() {
        }

        static List<UUID> forceLoaded(ServerLevel level) {
            ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
            if (container == null) {
                return List.of();
            }
            List<UUID> ids = new ArrayList<>();
            for (ServerSubLevel subLevel : container.collectForceLoadedSubLevels()) {
                if (subLevel == null || subLevel.isRemoved()) {
                    continue;
                }
                // SubLevel#uniqueId is null until setUniqueId runs; FriendlyByteBuf#writeUUID would
                // throw on null, so an id-less sub-level is simply left out of this frame.
                UUID id = subLevel.getUniqueId();
                if (id == null) {
                    continue;
                }
                ids.add(id);
                if (ids.size() >= ForceLoadedSablePayload.MAX_IDS) {
                    break;
                }
            }
            return List.copyOf(ids);
        }
    }
}
