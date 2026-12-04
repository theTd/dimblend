package dimblend.experience.compat.simurail;

import dimblend.experience.DimBlend;
import dimblend.experience.network.ClientPayloadReceiver;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * E7' 无人值守刹车网络注册（MOD 总线）。客户端应用 lambda 只在物理客户端执行。
 *
 * <p>批次 1204 起本 registrar 同时承载普通刹车持续声的 PLAY S2C
 * （{@link TrainBrakeSoundPayload}）：START/STOP 令牌按 epoch 成对下发。协议版本
 * {@code "2"} → {@code "3"}（旧端与 {@code DeadmanLatchPayload} / {@code MinimumSpeedSync}
 * 的字节布局本身不变，只靠握手版本拒绝）。</p>
 */
@EventBusSubscriber(modid = DimBlend.MODID, bus = EventBusSubscriber.Bus.MOD)
public final class TrainDeadmanNetwork {

    public static final ClientPayloadReceiver<DeadmanLatchPayload> LATCH_RECEIVER = new ClientPayloadReceiver<>();
    public static final ClientPayloadReceiver<TrainBrakeSoundPayload> BRAKE_SOUND_RECEIVER = new ClientPayloadReceiver<>();

    @SubscribeEvent
    public static void onRegisterPayloads(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("3");
        registrar.playToClient(DeadmanLatchPayload.TYPE, DeadmanLatchPayload.STREAM_CODEC,
                LATCH_RECEIVER::handle);
        registrar.playToClient(TrainBrakeSoundPayload.TYPE, TrainBrakeSoundPayload.STREAM_CODEC,
                BRAKE_SOUND_RECEIVER::handle);
        MinimumSpeedSync.registerPayloads(registrar);
    }

    private TrainDeadmanNetwork() {
    }
}
