package dimblend.spyglass.api;

import dimblend.spyglass.DimBlendSpyglass;
import dimblend.spyglass.net.SpyglassSourceEditPayload;
import dimblend.spyglass.server.SpyglassServerService;
import dimblend.spyglass.server.SpyglassServerSettings;
import dimblend.spyglass.server.SpyglassSourceService;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * The only entry point another mod may call: source toggle catalog and edits.
 *
 * <p>Contract: {@code docs/design/api/experience-spyglass.md} §3.2. Every method is static, never
 * throws, and is safe to link on both sides. The catalog is computed on the server; the client can
 * only ask for it asynchronously, so a receiver is installed once and fed on every server reply.
 */
public final class SpyglassTuning {
    /** Installed by the panel; fed on every server catalog reply. Client thread. */
    private static volatile Consumer<SourceCatalog> catalogReceiver;

    // ---------- presence check (any thread, no side effects) ----------

    /**
     * Whether spyglass's SERVER config is initialised. The experience panel does <b>not</b> use this
     * to decide if the button appears; that is its own API-file check (see the boundary contract
     * §7.2). This method is for spyglass's own code.
     */
    public static boolean isLoaded() {
        return SpyglassServerSettings.SPEC.isLoaded();
    }

    // ---------- client ----------

    /**
     * Installs the receiver and immediately asks the server for the catalog. Client thread; sends one
     * C2S packet. Calling it again replaces the receiver.
     */
    public static void requestCatalog(Consumer<SourceCatalog> receiver) {
        catalogReceiver = receiver;
        sendEdit(new SpyglassSourceEditPayload("", false, true));
    }

    /**
     * Turns one source off or on. Kept only for source-compatibility of older callers: production
     * panels now stage their toggles and commit them with the tuning batch, so this method no longer
     * writes anything. It still sends a catalog request so old UIs show the current state.
     */
    public static void setSourceEnabled(String namespace, boolean enabled) {
        sendEdit(new SpyglassSourceEditPayload("", false, true));
    }

    /** Drops the receiver (disconnect / screen closed) so it cannot hold a dead {@code Screen}. */
    public static void clearCatalogReceiver() {
        catalogReceiver = null;
    }

    // ---------- shared ----------

    /**
     * Delivers a server catalog reply to the installed receiver. Called by
     * {@code net.SpyglassSourceHandlers} on the client main thread; not part of the experience
     * contract, but public to that handler.
     */
    public static void acceptCatalog(SourceCatalog catalog) {
        Consumer<SourceCatalog> receiver = catalogReceiver;
        if (receiver != null) {
            receiver.accept(catalog);
        }
    }

    // ---------- server ----------

    /** The namespaces currently disabled: immutable, empty while the config is unloaded, never {@code minecraft}. */
    public static Set<String> disabledSources() {
        Set<String> normalized = new LinkedHashSet<>();
        for (String namespace : SpyglassServerSettings.disabledSources()) {
            if ("minecraft".equals(namespace)) {
                continue;
            }
            normalized.add(namespace);
        }
        return Set.copyOf(normalized);
    }

    /** Namespaces that currently have at least one visible structure in this level. Server thread. */
    public static List<String> catalogNamespaces(ServerLevel level) {
        List<String> namespaces = new ArrayList<>();
        for (SourceCatalog.Source source : SpyglassSourceService.catalog(level)) {
            namespaces.add(source.namespace());
        }
        return List.copyOf(namespaces);
    }

    /**
     * Raw stored entries (sorted, never {@code minecraft}) for a transaction rollback. Server thread.
     * Wave 2 provides the implementation in {@code SpyglassServerSettings.storedDisabledEntries()}.
     */
    public static List<String> storedDisabledSourceEntries() {
        return SpyglassServerSettings.storedDisabledEntries();
    }

    /** Writes the disabled set in memory only; the batch transaction saves once afterwards. */
    public static void stageDisabledSources(Set<String> disabled) {
        SpyglassServerSettings.stageDisabledSources(disabled);
    }

    /** Persists the staged disabled set once. Server thread; throws on failure. */
    public static void saveDisabledSources() {
        SpyglassServerSettings.saveDisabledSources();
    }

    /**
     * Publishes a committed batch: bumps the revision, rebuilds scoping players' snapshots and
     * refreshes every open catalog panel. Call only after the file write succeeded. Server thread.
     */
    public static void applyCommittedSources(MinecraftServer server, UUID editor) {
        SpyglassSourceService.applyCommittedSources(server, editor);
    }

    /**
     * Forces every currently scoping player's next poll to rebuild its snapshot. Server thread.
     * <b>This class checks no permission</b>: source edits are open to every player, and the panel
     * handler no longer gates on operator level (boundary contract §4).
     */
    public static void invalidateSnapshots() {
        SpyglassServerService.invalidateAll();
    }

    private static void sendEdit(SpyglassSourceEditPayload payload) {
        if (FMLEnvironment.dist != Dist.CLIENT) {
            // Dedicated server: nobody to send to, and sending from the server thread would throw.
            return;
        }
        try {
            PacketDistributor.sendToServer(payload);
        } catch (RuntimeException exception) {
            // No connection yet (e.g. the panel was opened while logging out); never fail the UI.
            DimBlendSpyglass.LOGGER.debug("Could not send spyglass source packet: {}", exception.toString());
        }
    }

    @Nullable
    static Consumer<SourceCatalog> receiver() {
        return catalogReceiver;
    }

    private SpyglassTuning() {
    }
}