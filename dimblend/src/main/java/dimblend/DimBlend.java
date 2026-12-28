package dimblend;

import dimblend.api.BandTrainMarker;
import dimblend.api.MinimumSpeedState;
import dimblend.api.WarpGateColumns;
import dimblend.band.BandInfoPayload;
import dimblend.band.BandLanePayload;
import dimblend.band.BandTrainPayload;
import dimblend.command.DimBlendCommands;
import dimblend.coop.CoopPlayerSpawning;
import dimblend.coop.TrainRelogRecovery;
import dimblend.coop.WarpGateReturnHandler;
import dimblend.diagnostics.HangWatchdog;
import dimblend.mirage.BandSeamInfoPayload;
import dimblend.mirage.MirageChunkPayload;
import dimblend.mirage.MirageGapRequestPayload;
import dimblend.mirage.MirageRequestPayload;
import dimblend.mirage.MirageServerManager;
import dimblend.network.CorePlayerSync;
import dimblend.purge.RegionPurgeConfig;
import dimblend.purge.RegionPurgeController;
import dimblend.server.DedicatedServerEmptyPause;
import dimblend.compat.CorridorTrackProtector;
import dimblend.compat.CreateTrackGraphCompat;
import dimblend.compat.GerminatorPulsePayload;
import dimblend.compat.TerraBlenderRotatingCompat;
import dimblend.compat.VoidscapeBand;
import dimblend.compat.VoidscapeNetherDezombify;
import dimblend.compat.VoidscapeUndeadInfusion;
import dimblend.compat.starlight.StarlightWeatherPayload;
import dimblend.time.TimeLockPayload;
import dimblend.weather.ServerGlobalWeatherLock;
import dimblend.worldgen.ChunkGenMonitor;
import dimblend.worldgen.CorridorLavaOriginals;
import dimblend.worldgen.OverworldBiomeSourcePairing;
import dimblend.worldgen.PregenConfig;
import dimblend.worldgen.PregenController;
import dimblend.worldgen.RegionBoundaryWall;
import dimblend.worldgen.RegionBoundaryWallProtector;
import dimblend.worldgen.RegionOverrideStore;
import dimblend.worldgen.RotatingChunkGenerator;
import dimblend.worldgen.WarpGateColumnsImpl;
import dimblend.worldgen.WarpGatePassageGuard;
import dimblend.worldgen.WarpGateSableCrossing;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

@Mod("dimblend")
public final class DimBlend {
    private static final PregenController PREGEN = new PregenController();
    private static final ChunkGenMonitor MONITOR = new ChunkGenMonitor();
    private static final HangWatchdog WATCHDOG = new HangWatchdog();
    private static final RegionPurgeController PURGE = new RegionPurgeController();
    private static final DedicatedServerEmptyPause EMPTY_PAUSE = new DedicatedServerEmptyPause();

    public DimBlend(IEventBus modBus, ModContainer container) {
        DimBlendRegistries.register(modBus);
        CorridorLavaOriginals.ATTACHMENTS.register(modBus);
        // Public api implementations owned by this module. The override store's data is loaded
        // from the overworld's LevelEvent.Load below, which fires before any chunk generates
        // (see RegionOverrideStore's javadoc for the startup ordering evidence).
        RegionOverrideStore.install();
        WarpGateColumns.Impl.install(new WarpGateColumnsImpl());
        NeoForge.EVENT_BUS.addListener(RegionOverrideStore::onLevelLoad);
        NeoForge.EVENT_BUS.addListener(RegionOverrideStore::onServerStopped);
        NeoForge.EVENT_BUS.addListener(DimBlend::onServerStopped);
        container.registerConfig(ModConfig.Type.SERVER, PregenConfig.SPEC);
        container.registerConfig(ModConfig.Type.SERVER, RegionPurgeConfig.SPEC, RegionPurgeConfig.FILE_NAME);
        container.registerConfig(ModConfig.Type.CLIENT, dimblend.diagnostics.SkyTimeTraceSettings.SPEC);
        // Client-local band-rift visual switch. Same safety shape as the SkyTimeTrace entry above:
        // the spec class only touches ModConfigSpec + dimblend.api (BandRiftVisualTuning owns the
        // published snapshot), so resolving it on a dedicated server loads no client engine class.
        // CLIENT configs are only loaded on the client; on a server SPEC.isLoaded() stays false and
        // BandRiftVisualSettings.enabled() reads as "on", which is the wanted default.
        container.registerConfig(ModConfig.Type.CLIENT,
                dimblend.client.bandrift.BandRiftVisualSettings.SPEC, "dimblend-bandrift.toml");
        NeoForge.EVENT_BUS.register(PREGEN);
        NeoForge.EVENT_BUS.addListener(DimBlend::onRegisterCommands);
        modBus.addListener(DimBlend::onRegisterPayloads);
        modBus.addListener(DimBlend::onRegisterGameTests);
        modBus.addListener(DimBlend::onBuildCreativeTabContents);
        CorePlayerSync.register(NeoForge.EVENT_BUS);
        CoopPlayerSpawning.register(NeoForge.EVENT_BUS);
        WarpGateReturnHandler.register(NeoForge.EVENT_BUS);
        TrainRelogRecovery.register(NeoForge.EVENT_BUS);
        NeoForge.EVENT_BUS.addListener(ServerGlobalWeatherLock::onLevelTick);
        if (FMLEnvironment.dist == Dist.CLIENT) {
            dimblend.client.DimBlendClient.register(modBus);
        }
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, OverworldBiomeSourcePairing::onServerAboutToStart);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, TerraBlenderRotatingCompat::onServerAboutToStart);
        NeoForge.EVENT_BUS.addListener(CreateTrackGraphCompat::onChunkLoad);
        NeoForge.EVENT_BUS.addListener(CreateTrackGraphCompat::onServerTick);
        NeoForge.EVENT_BUS.addListener(CreateTrackGraphCompat::onServerStopped);
        NeoForge.EVENT_BUS.addListener(CorridorTrackProtector::onBreakBlock);
        NeoForge.EVENT_BUS.addListener(CorridorTrackProtector::onExplosionDetonate);
        NeoForge.EVENT_BUS.addListener(RegionBoundaryWall::onChunkLoad);
        NeoForge.EVENT_BUS.addListener(RegionBoundaryWallProtector::onBreakBlock);
        NeoForge.EVENT_BUS.addListener(RegionBoundaryWallProtector::onExplosionDetonate);
        NeoForge.EVENT_BUS.addListener(RegionBoundaryWallProtector::onPistonPre);
        NeoForge.EVENT_BUS.addListener(WarpGatePassageGuard::onEntityTickPost);
        NeoForge.EVENT_BUS.addListener(WarpGateSableCrossing::onLevelTick);
        NeoForge.EVENT_BUS.addListener(WarpGateSableCrossing::onLevelUnload);
        NeoForge.EVENT_BUS.addListener(WarpGateSableCrossing::onServerStopping);
        NeoForge.EVENT_BUS.register(MirageServerManager.get());
        NeoForge.EVENT_BUS.addListener(DimBlend::onLevelUnload);
        // dimblend:rotating's delegate placement states may only run their concentric-ring biome
        // searches once OVERWORLD/NETHER/END all exist. Before that, a ring search samples
        // TheEndBiomeSource while Biolith's End noise is still null: the NPE poisons the ring future
        // for the rest of the session and crashes the server on the first End-region chunk.
        // LevelEvent.Load at LOWEST fires inside MinecraftServer#createLevels(), right after each
        // vanilla dimension finished ServerLevel.<init> (so Biolith's per-dimension init ran), and
        // before prepareLevels() forces chunks in dimblend:rotating.
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, DimBlend::onLevelLoadInitDelegateStructures);
        // Fallback for custom/minimal presets that omit NETHER or END.
        NeoForge.EVENT_BUS.addListener(DimBlend::onServerStarting);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, VoidscapeNetherDezombify::onSpawnPlacementCheck);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, VoidscapeNetherDezombify::onFinalizeSpawn);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, VoidscapeBand::onPlayerTickEnter);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, VoidscapeBand::onPlayerTickExit);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, VoidscapeBand::onSpawnPlacementEnter);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, VoidscapeBand::onSpawnPlacementExit);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, VoidscapeBand::onSpawnPositionEnter);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, VoidscapeBand::onSpawnPositionExit);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, VoidscapeBand::onFinalizeSpawnEnter);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, VoidscapeBand::onFinalizeSpawnExit);
        NeoForge.EVENT_BUS.addListener(VoidscapeUndeadInfusion::onLivingDrops);
        NeoForge.EVENT_BUS.register(MONITOR);
        NeoForge.EVENT_BUS.register(WATCHDOG);
        NeoForge.EVENT_BUS.addListener(dimblend.diagnostics.SlowTickRecorder::onServerStopping);
        NeoForge.EVENT_BUS.register(PURGE);
        NeoForge.EVENT_BUS.register(EMPTY_PAUSE);
        dimblend.compat.AetherVoidRescue.register(NeoForge.EVENT_BUS);
    }

    public static HangWatchdog watchdog() {
        return WATCHDOG;
    }

    public static PregenController pregen() {
        return PREGEN;
    }

    public static ChunkGenMonitor monitor() {
        return MONITOR;
    }

    public static RegionPurgeController purge() {
        return PURGE;
    }

    public static DedicatedServerEmptyPause emptyPause() {
        return EMPTY_PAUSE;
    }

    private static void onRegisterCommands(RegisterCommandsEvent event) {
        DimBlendCommands.register(event.getDispatcher());
    }

    /** Server-scoped static state must not survive into the next world of the same client session. */
    private static void onServerStopped(ServerStoppedEvent event) {
        BandTrainMarker.clear();
        MinimumSpeedState.clearAll();
    }

    /** Minimum-speed marks are keyed by dimension and stamped with that level's game time. */
    private static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) {
            MinimumSpeedState.clear(level.dimension());
        }
    }

    /**
     * Publishes {@code dimblend:rotating}'s delegate structure state once every vanilla dimension
     * exists. Runs at LOWEST inside {@code createLevels()} so it lands after Biolith's
     * {@code MixinServerWorld} and any NORMAL-priority load listener initialized their per-dimension
     * noise, and before {@code prepareLevels()} touches a rotating chunk.
     */
    private static void onLevelLoadInitDelegateStructures(LevelEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        MinecraftServer server = level.getServer();
        if (RotatingChunkGenerator.readyToInitDelegateStructures(
                server.getLevel(Level.OVERWORLD) != null,
                server.getLevel(Level.NETHER) != null,
                server.getLevel(Level.END) != null)) {
            initRotatingDelegateStructures(server);
        }
    }

    /** Fallback for world presets that omit NETHER or END; idempotent after the LevelEvent.Load hook. */
    private static void onServerStarting(ServerStartingEvent event) {
        initRotatingDelegateStructures(event.getServer());
    }

    private static void initRotatingDelegateStructures(MinecraftServer server) {
        for (ServerLevel lvl : server.getAllLevels()) {
            if (lvl.getChunkSource().getGenerator() instanceof RotatingChunkGenerator rotating) {
                rotating.ensureDelegateStructuresGenerated();
            }
        }
    }

    private static void onRegisterPayloads(RegisterPayloadHandlersEvent event) {
        // "5": adds GerminatorPulsePayload (Voidscape germinator's 32-block green range outline).
        // "4": adds ForceLoadedSablePayload (D2 Sable doorway trigger) and widens BandTrainPayload
        // to headX + tailX (A16). "3" added BandSeamInfoPayload + MirageChunkPayload +
        // MirageRequestPayload; "2" added BandTrainPayload alert; "1" was the first band sync.
        PayloadRegistrar registrar = event.registrar("5");
        TimeLockPayload.register(registrar);
        BandInfoPayload.register(registrar);
        BandLanePayload.register(registrar);
        BandTrainPayload.register(registrar);
        MirageRequestPayload.register(registrar);
        MirageGapRequestPayload.register(registrar.optional());
        MirageChunkPayload.register(registrar);
        BandSeamInfoPayload.register(registrar);
        dimblend.bandrift.ForceLoadedSablePayload.register(registrar);
        // Voidscape germinator pulse: a one-shot S2C ping so the client can draw the 9x9x9
        // interaction volume for 1 s. Mandatory channel; the client never replies.
        GerminatorPulsePayload.register(registrar);
        // Optional companion channel: the copy keeps the core registration above mandatory and at
        // the current version, so a client without the starlight weather payload is skipped
        // (hasChannel in StarlightWeatherController) instead of being disconnected.
        StarlightWeatherPayload.register(registrar.optional());
    }

    private static void onRegisterGameTests(RegisterGameTestsEvent event) {
        event.register(dimblend.gametest.CorridorLavaSourceGameTests.class);
        event.register(dimblend.gametest.WildEndGatewayGameTests.class);
        if (ModList.get().isLoaded("sable")) {
            event.register(dimblend.gametest.TrainRelogGameTests.class);
        }
    }

    /**
     * 磐石进创造物品栏：跟原版基岩一样落在「自然方块」页，插在基岩之后（基岩就是该页最后一项）。
     * 别的模组若把基岩从该页移除，{@code insertAfter} 会抛 IllegalArgumentException，所以先确认
     * 锚点还在，缺了退回页尾追加。
     */
    private static void onBuildCreativeTabContents(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() != CreativeModeTabs.NATURAL_BLOCKS) {
            return;
        }
        ItemStack panshi = new ItemStack(DimBlendRegistries.PANSHI_ITEM.get());
        ItemStack bedrock = new ItemStack(Items.BEDROCK);
        boolean anchored = event.getParentEntries().stream()
                .anyMatch(entry -> ItemStack.isSameItemSameComponents(entry, bedrock));
        if (anchored) {
            event.insertAfter(bedrock, panshi, CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS);
        } else {
            event.accept(panshi, CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS);
        }
    }
}
