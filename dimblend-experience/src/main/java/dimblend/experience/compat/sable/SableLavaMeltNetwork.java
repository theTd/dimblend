package dimblend.experience.compat.sable;

import dimblend.experience.DimBlend;
import dimblend.experience.network.ClientPayloadReceiver;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/**
 * 熔毁外框 payload 注册（MOD 总线）。
 *
 * <p>写法与 {@code TrainHornNetwork} 同型：{@code @EventBusSubscriber} 自注册，不需要
 * {@code DimBlend} 构造器再加一行；{@link ClientPayloadReceiver} 的默认 sink 是空操作，
 * 客户端未安装接收器（例如 Sable/Veil 门控未开）时包照收不误。本类不引用任何客户端
 * 类型（{@code CommonNetworkSideIsolationTest} 约束）。</p>
 */
@EventBusSubscriber(modid = DimBlend.MODID, bus = EventBusSubscriber.Bus.MOD)
public final class SableLavaMeltNetwork {

    public static final ClientPayloadReceiver<SableLavaMeltPayload> RECEIVER = new ClientPayloadReceiver<>();

    private SableLavaMeltNetwork() {
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(SableLavaMeltPayload.TYPE, SableLavaMeltPayload.STREAM_CODEC,
                RECEIVER::handle);
    }
}
