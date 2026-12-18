package dimblend.experience.compat.starlight.alloyfurnace.network;

import dimblend.experience.compat.starlight.alloyfurnace.AlloyFurnaceAutoService;
import dimblend.experience.network.ClientPayloadReceiver;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * 合金炉自动模式的载荷、能力注册与开容器同步挂点。
 *
 * <p>整块只在 {@code DimBlend} 构造器的 {@code ModList.get().isLoaded("eternal_starlight")} 分支里调用，
 * 所以这里刻意不用 {@code @EventBusSubscriber}（避免缺席时被 FML 扫到）。协议版本 {@code "7"}：
 * {@code "1".."6"} 已被此前各批次占用。</p>
 */
public final class AlloyFurnaceAutoPayloads {

    /** NeoForge payload 协议版本号（本批次新增，取下一个未占用版本）。 */
    public static final String PROTOCOL_VERSION = "7";

    /** S2C 自动模式同步的客户端落点；由 {@code DimBlendClient} 在 ES 门控内 install。 */
    public static final ClientPayloadReceiver<AlloyFurnaceAutoSyncPayload> SYNC_RECEIVER =
            new ClientPayloadReceiver<>();

    private AlloyFurnaceAutoPayloads() {
    }

    public static void register(IEventBus modEventBus) {
        modEventBus.addListener(AlloyFurnaceAutoPayloads::onRegisterPayloads);
        modEventBus.addListener(AlloyFurnaceAutoService::onRegisterCapabilities);
        NeoForge.EVENT_BUS.addListener(AlloyFurnaceAutoService::onContainerOpen);
    }

    private static void onRegisterPayloads(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar(PROTOCOL_VERSION);
        registrar.playToClient(AlloyFurnaceAutoSyncPayload.TYPE, AlloyFurnaceAutoSyncPayload.STREAM_CODEC,
                AlloyFurnaceAutoSyncPayload::handle);
        registrar.playToServer(AlloyFurnaceFilterPayload.TYPE, AlloyFurnaceFilterPayload.STREAM_CODEC,
                AlloyFurnaceFilterPayload::handle);
    }
}