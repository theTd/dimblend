package dimblend.experience.advancement.guide;

import dimblend.experience.DimBlend;
import dimblend.experience.network.ClientPayloadReceiver;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/** Payload registration and sync helpers for the guide unread HUD. */
@EventBusSubscriber(modid = DimBlend.MODID, bus = EventBusSubscriber.Bus.MOD)
public final class GuideUnreadNetwork {
    /** Client sink installed by {@code DimBlendClient} on setup; silent no-op when absent. */
    public static final ClientPayloadReceiver<GuideUnreadSyncPayload> SYNC_RECEIVER = new ClientPayloadReceiver<>();

    @SubscribeEvent
    public static void onRegisterPayloads(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToClient(GuideUnreadSyncPayload.TYPE, GuideUnreadSyncPayload.STREAM_CODEC,
                SYNC_RECEIVER::handle);
        registrar.playToServer(ClearGuideUnreadPayload.TYPE, ClearGuideUnreadPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> {
                    if (context.player() instanceof ServerPlayer player) {
                        player.setData(GuideUnreadAttachments.UNREAD.get(), GuideUnreadData.EMPTY);
                    }
                }));
    }

    public static void send(ServerPlayer player, List<ResourceLocation> unread, boolean animateReplace) {
        PacketDistributor.sendToPlayer(player, new GuideUnreadSyncPayload(unread, animateReplace));
    }

    private GuideUnreadNetwork() {
    }
}
