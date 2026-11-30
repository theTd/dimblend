package dimblend.experience.nickname;

import dimblend.experience.DimBlend;
import dimblend.experience.network.ClientPayloadReceiver;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * A8 昵称网络注册（MOD 总线）。
 */
@EventBusSubscriber(modid = DimBlend.MODID, bus = EventBusSubscriber.Bus.MOD)
public final class NicknameNetwork {

    public static final ClientPayloadReceiver<NicknameSyncPayload> SYNC_RECEIVER = new ClientPayloadReceiver<>();

    @SubscribeEvent
    public static void onRegisterPayloads(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToClient(NicknameSyncPayload.TYPE, NicknameSyncPayload.STREAM_CODEC,
                SYNC_RECEIVER::handle);
        registrar.playToServer(NicknameEditPayload.TYPE, NicknameEditPayload.STREAM_CODEC, NicknameEditPayload::handle);
    }

    private NicknameNetwork() {
    }
}
