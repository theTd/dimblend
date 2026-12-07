package dimblend.spyglass.server;

import dimblend.spyglass.api.SourceCatalog;
import dimblend.spyglass.net.SpyglassSourcesPayload;
import dimblend.spyglass.structure.SpyglassStructureTags;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Server side of the source switch panel: builds the catalog, stages and publishes source edits,
 * and forces scoping players to rebuild.
 *
 * <p>Server thread only (the payload handlers run on the main thread). Reading the catalog and
 * editing sources are open to every player: the panel is a shared server control surface, so a
 * forged packet needs no permission check. Edits themselves only arrive through the tuning batch
 * (all-or-nothing with the rest of the panel); the legacy single-source payload can still read the
 * catalog but refuses to write.
 */
public final class SpyglassSourceService {
    private static final AtomicLong configRevision = new AtomicLong();
    private static final Set<UUID> viewers = new LinkedHashSet<>();

    public static void open(ServerPlayer player) {
        addViewer(player.getUUID());
        sendCatalog(player, "");
    }

    public static void edit(ServerPlayer player, String namespace, boolean enabled) {
        // A single-source write would bypass the panel's confirm-and-rollback transaction. Keep the
        // read path of the legacy payload, but never let it mutate the config on its own.
        sendCatalog(player, namespace.isEmpty() ? "" : "confirm_required");
    }

    /** Publishes a committed source batch: revision, snapshot invalidation and open catalogs. */
    public static void applyCommittedSources(MinecraftServer server, UUID editor) {
        catalogChanged(server, editor);
    }

    static void catalogChanged(MinecraftServer server, UUID editor) {
        recordEdit();
        SpyglassServerService.invalidateAll();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (!player.getUUID().equals(editor) && isViewer(player.getUUID())) {
                sendCatalog(player, "");
            }
        }
    }

    static long recordEdit() {
        return configRevision.incrementAndGet();
    }

    static long revision() {
        return configRevision.get();
    }

    static void addViewer(UUID player) {
        viewers.add(player);
    }

    static boolean isViewer(UUID player) {
        return viewers.contains(player);
    }

    static void removeViewer(UUID player) {
        viewers.remove(player);
    }

    static void reset() {
        configRevision.set(0L);
        viewers.clear();
    }

    /** The panel rows for this level, in the order the panel shows them. */
    public static List<SourceCatalog.Source> catalog(ServerLevel level) {
        Registry<Structure> registry = level.registryAccess().registryOrThrow(Registries.STRUCTURE);
        List<ResourceLocation> ids = new ArrayList<>();
        for (Holder<Structure> holder : registry.getTagOrEmpty(SpyglassStructureTags.VISIBLE)) {
            ResourceLocation id = registry.getKey(holder.value());
            if (id != null) {
                ids.add(id);
            }
        }
        Set<String> disabled = SpyglassServerSettings.disabledSources();
        return SourceCatalogBuilder.build(ids, disabled::contains, SpyglassSourceService::displayName);
    }

    /** Mod display name for a namespace, or {@code null} when no mod claims that namespace. */
    private static String displayName(String namespace) {
        return ModList.get()
                .getModContainerById(namespace)
                .map(container -> container.getModInfo().getDisplayName())
                .orElse(null);
    }

    private static void sendCatalog(ServerPlayer player, String message) {
        List<SourceCatalog.Source> sources = catalog(player.serverLevel());
        PacketDistributor.sendToPlayer(
                player, new SpyglassSourcesPayload(sources, SpyglassServerSettings.SPEC.isLoaded(), message));
    }

    private SpyglassSourceService() {
    }
}
