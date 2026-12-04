package dimblend.experience.compat.multimeter;

import dimblend.experience.DimBlend;
import dimblend.experience.network.ClientPayloadReceiver;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * 万用表日历同步包的注册点。
 *
 * <p><b>无条件注册</b>：包体只有 vanilla {@code ResourceKey<Level>} + int，缺
 * Serene Seasons / ColdSweat / Curios 时注册也不需要它们的类；不注册反而会让装了
 * 模组但客户端没对方的连接在握手期被判「未协商通道」。真正的「有无日历」判定在
 * 客户端 {@code MultimeterHud}（按 {@code sereneseasons} 是否在场决定贴不贴日历）。</p>
 *
 * <p>用 {@code @EventBusSubscriber} 而不是在 {@code DimBlend} 构造器里手写一把：
 * 少一处接线就能少一处漏接线，且本类不引用任何第三方类型，模组总线加载它是安全的。</p>
 */
@EventBusSubscriber(modid = DimBlend.MODID, bus = EventBusSubscriber.Bus.MOD)
public final class MultimeterSeasonNetwork {

    /** 客户端接收槽（由 {@code DimBlendClient} 安装实际 sink；未安装时静默丢弃）。 */
    public static final ClientPayloadReceiver<MultimeterSeasonPayload> RECEIVER =
            new ClientPayloadReceiver<>();

    @SubscribeEvent
    public static void onRegisterPayloads(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToClient(MultimeterSeasonPayload.TYPE, MultimeterSeasonPayload.STREAM_CODEC,
                RECEIVER::handle);
    }

    private MultimeterSeasonNetwork() {
    }
}
