package dimblend.client;

import dimblend.band.KnownBandSize;
import dimblend.client.bandrift.BandFogTransition;
import dimblend.client.bandrift.BandRiftCommands;
import dimblend.client.bandrift.BandRiftRenderer;
import dimblend.client.bandrift.BandRiftShaders;
import dimblend.client.bandrift.ClientForceLoadedSables;
import dimblend.client.mirage.ClientMirageManager;
import dimblend.client.starlight.StarlightWeatherClient;
import dimblend.network.CoreClientReceivers;
import dimblend.time.TimeLockPayload;
import dimblend.time.TimeLockTarget;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RegisterDimensionSpecialEffectsEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Client-only entry points. Only referenced behind a
 * {@code FMLEnvironment.dist == Dist.CLIENT} check in {@link dimblend.DimBlend}
 * so a dedicated server never loads this class or the client-only HUD classes
 * it touches.
 */
public final class DimBlendClient {
    private DimBlendClient() {
    }

    /** Wires every client-only listener; called behind the Dist.CLIENT check. */
    public static void register(IEventBus modBus) {
        dimblend.compat.BebPlatformWarmup.warmup();
        modBus.addListener(DimBlendClient::onRegisterGuiLayers);
        modBus.addListener(DimBlendClient::onRegisterDimensionSpecialEffects);
        modBus.addListener(BandRiftShaders::onRegisterShaders);
        CoreClientReceivers.BAND_INFO.register((payload, context) -> ClientBandProgress.apply(payload.bandSize()));
        CoreClientReceivers.BAND_LANE.register((payload, context) -> ClientBandLane.apply(payload.lane(), payload.nextLane()));
        CoreClientReceivers.BAND_TRAIN.register((payload, context) ->
                ClientBandTrain.apply(payload.headX(), payload.tailX(), payload.alert()));
        CoreClientReceivers.TIME_LOCK.register(DimBlendClient::applyTimeLock);
        CoreClientReceivers.FORCE_LOADED_SABLES.register((payload, context) -> ClientForceLoadedSables.apply(payload.ids()));
        if (starlightPresent()) {
            StarlightWeatherBinding.register();
        }
        NeoForge.EVENT_BUS.addListener(DimBlendClient::onLoggingOut);
        NeoForge.EVENT_BUS.addListener(DimBlendClient::onLevelUnload);
        // Mirage payload sinks + seam discovery (M1 client half).
        ClientMirageManager.register();
        NeoForge.EVENT_BUS.addListener(TwilightBandFog::onRenderFog);
        NeoForge.EVENT_BUS.addListener(TwilightBandFog::onLevelUnload);
        NeoForge.EVENT_BUS.addListener(RotatingDimensionEffects::onLevelUnload);
        NeoForge.EVENT_BUS.addListener(ClientSkyTimeTrace::onFrame);
        NeoForge.EVENT_BUS.addListener(VoidscapeMachineTooltips::onItemTooltip);
        NeoForge.EVENT_BUS.addListener(TwilightMagicMapTooltips::onItemTooltip);
        // Voidscape 催熟机的绿色 9x9x9 范围框：自己装包接收器与渲染/清理监听。
        GerminatorOutlineRenderer.register();
        // Band-boundary frameless membrane + crossing burst (Phase 1) and fog transition (Phase 2).
        // The fog handlers run at LOW so TwilightBandFog's default-priority curve is the value
        // being blended towards instead of being overwritten by it.
        NeoForge.EVENT_BUS.addListener(BandRiftRenderer::onRenderLevelStage);
        NeoForge.EVENT_BUS.addListener(BandRiftRenderer::onClientTick);
        NeoForge.EVENT_BUS.addListener(ClientMirageManager::onClientTick);
        NeoForge.EVENT_BUS.addListener(ClientMirageManager::onLevelUnload);
        NeoForge.EVENT_BUS.addListener(ClientMirageManager::onLoggingOut);
        NeoForge.EVENT_BUS.addListener(BandRiftRenderer::onLevelUnload);
        NeoForge.EVENT_BUS.addListener(BandRiftRenderer::onLoggingOut);
        // A same-dimension respawn keeps the same ClientLevel, so the rift latch would otherwise
        // survive the new player object and paint a full-screen static frame. Clone is the only
        // client event that reports the swap; the lambda adapts its single argument.
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.Clone event) -> BandRiftRenderer.onPlayerClone());
        NeoForge.EVENT_BUS.addListener(BandFogTransition::onClientTick);
        NeoForge.EVENT_BUS.addListener(BandFogTransition::onLevelUnload);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOW, BandFogTransition::onComputeFogColor);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOW, BandFogTransition::onRenderFog);
        NeoForge.EVENT_BUS.addListener(BandRiftCommands::onRegisterClientCommands);
    }

    private static void applyTimeLock(TimeLockPayload payload, IPayloadContext context) {
        TimeLockTarget.Mode[] modes = TimeLockTarget.Mode.values();
        if (payload.modeId() < 0 || payload.modeId() >= modes.length) {
            return;
        }
        TimeLockTarget.Mode mode = modes[payload.modeId()];
        ClientTimeLock.apply(mode, payload.time());
        mode.restoreDayTime(payload.time()).ifPresent(dayTime ->
                ClientDayTimeWrite.restore(context.player().level(), dayTime));
    }

    private static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        resetSyncState();
        // A disconnect drops ES's process-wide weather state too: nothing will re-send it until the
        // next world's baseline, and a leftover "meteor shower" hides the dead star immediately.
        if (starlightPresent()) {
            StarlightWeatherBinding.clearNativeWeatherState();
        }
    }

    /**
     * Uses the level that is actually unloading. Only the rotating level and the real starlight
     * dimension mirror ES's process-wide {@code ClientWeatherState}; clearing it on any other
     * unload would erase the native {@code UpdateWeatherPacket} that just arrived for the
     * dimension being entered.
     */
    private static void onLevelUnload(LevelEvent.Unload event) {
        if (!event.getLevel().isClientSide()) {
            return;
        }
        resetSyncState();
        if (event.getLevel() instanceof Level level && starlightPresent()
                && StarlightWeatherBinding.mirrorsWeatherState(level)) {
            StarlightWeatherBinding.clearNativeWeatherState();
        }
    }

    private static void resetSyncState() {
        KnownBandSize.reset();
        ClientBandLane.reset();
        ClientTimeLock.reset();
        ClientBandTrain.reset();
        if (starlightPresent()) {
            StarlightWeatherBinding.reset();
        }
    }

    /** ES is optional at runtime; nothing ES-typed may be linked before this check passes. */
    private static boolean starlightPresent() {
        ModList mods = ModList.get();
        return mods != null && mods.isLoaded("eternal_starlight");
    }

    /** Every ES-touching client call goes through here, behind {@link #starlightPresent()}. */
    private static final class StarlightWeatherBinding {
        static void register() {
            CoreClientReceivers.STARLIGHT_WEATHER.register(
                    (payload, context) -> StarlightWeatherClient.apply(payload));
        }

        static void reset() {
            StarlightWeatherClient.reset();
        }

        static boolean mirrorsWeatherState(Level level) {
            return StarlightWeatherClient.mirrorsWeatherState(level.dimension());
        }

        static void clearNativeWeatherState() {
            StarlightWeatherClient.clearNativeWeatherState();
        }
    }

    public static void onRegisterGuiLayers(RegisterGuiLayersEvent event) {
        // Wrap the vanilla hotbar so the band progress bar is drawn in the
        // bottom-anchored hotbar strip, immediately after the hotbar itself.
        event.wrapLayer(VanillaGuiLayers.HOTBAR, layer -> (graphics, partialTick) -> {
            layer.render(graphics, partialTick);
            BandProgressHud.render(graphics);
        });
    }

    private static void onRegisterDimensionSpecialEffects(RegisterDimensionSpecialEffectsEvent event) {
        event.register(
                ResourceLocation.fromNamespaceAndPath("dimblend", "rotating"),
                new RotatingDimensionEffects());
    }
}
