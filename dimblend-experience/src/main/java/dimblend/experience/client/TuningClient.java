package dimblend.experience.client;

import com.mojang.blaze3d.platform.InputConstants;
import dimblend.experience.Config;
import dimblend.experience.DimBlend;
import dimblend.experience.tuning.TuningEditPayload;
import dimblend.experience.tuning.TuningOption;
import dimblend.experience.tuning.TuningSettings;
import dimblend.experience.tuning.TuningSnapshotPayload;
import dimblend.experience.tuning.perf.PerfCheckReportPayload;
import java.util.EnumSet;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;

@EventBusSubscriber(modid = DimBlend.MODID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class TuningClient {
    private static final RemoteTuningSession REMOTE = new RemoteTuningSession();
    private static final EnumSet<TuningOption> RUNTIME_OPTIONS = EnumSet.allOf(TuningOption.class);

    static {
        RUNTIME_OPTIONS.removeIf(option -> !TuningSettings.hasClientRuntimeValue(option));
    }

    public static final KeyMapping OPEN = new KeyMapping("key.dimblend_experience.tuning",
            KeyConflictContext.IN_GAME, InputConstants.Type.KEYSYM, InputConstants.UNKNOWN.getValue(),
            "key.categories.dimblend_experience");

    @SubscribeEvent
    public static void registerKeys(RegisterKeyMappingsEvent event) {
        event.register(OPEN);
    }

    @SubscribeEvent
    public static void setup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> NeoForge.EVENT_BUS.addListener(TuningClient::tick));
    }

    static void onLogout() {
        try {
            REMOTE.restore(Config.remoteBacking(), TuningSettings::applyExperience);
        } finally {
            if (SpyglassTuningBridge.isLoaded()) {
                SpyglassTuningBridge.clearCatalogReceiver();
            }
        }
    }

    private static void tick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        while (OPEN.consumeClick()) {
            if (minecraft.player != null && minecraft.screen == null) {
                PacketDistributor.sendToServer(new TuningEditPayload("", 0.0D));
            }
        }
    }

    public static void receive(TuningSnapshotPayload payload) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.getConnection() == null) {
            return;
        }
        var backing = minecraft.getSingleplayerServer() == null ? Config.remoteBacking() : null;
        if (backing != null) {
            REMOTE.begin(backing, RUNTIME_OPTIONS, TuningSettings::get);
            for (TuningOption option : RUNTIME_OPTIONS) {
                double value = payload.value(option);
                if (payload.available(option) && option.isValid(value)) {
                    REMOTE.apply(option, value, TuningSettings::applyExperience);
                }
            }
        }
        if (payload.open()) {
            minecraft.setScreen(new TuningScreen(payload));
        } else if (minecraft.screen instanceof TuningScreen screen) {
            screen.receive(payload);
        } else if (minecraft.screen instanceof PerfChecklistScreen checklist) {
            // Keep the panel underneath current so returning to it shows fresh values.
            checklist.parent().receive(payload);
        }
    }

    public static void receivePerfReport(PerfCheckReportPayload payload) {
        if (Minecraft.getInstance().screen instanceof PerfChecklistScreen checklist) {
            checklist.receive(payload);
        }
    }

    private TuningClient() {
    }
}
