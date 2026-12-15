package dimblend.experience.compat.create.stockkeeperrequest;

import dimblend.experience.network.ClientPayloadReceiver;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * 仓库管理员订货草稿的附件 + 三个 payload 的统一挂在点。
 *
 * <p>整块只在 Create 在场时才该被调用（{@code DimBlend} 构造器的
 * {@code if (ModList.get().isLoaded("create"))} 块），所以这里刻意不用
 * {@code @EventBusSubscriber}——注解式订阅者会在类加载时被 FML 扫到，
 * 一旦本机没有 Create，{@code BigItemStack} 之类的引用就会在 Mod Construction 阶段炸掉。
 *
 * <p>协议版本用 {@code "6"}：1..4 已被 {@code MidAirJump} / {@code StockKeeperOrderMatch} /
 * {@code TrainHorn} / {@code MultimeterSeason} 占用，{@code "5"} 是最初的草稿包；
 * {@code "6"} 起草稿包追加配方条目列表（旧 NBT 存档仍由可选字段兼容）。NeoForge 对同一 modid
 * 的 registrar 版本号取并集，重复会直接抛异常。
 */
public final class StockKeeperDraftNetwork {

    /** NeoForge payload 协议版本号（本轮草稿配方条目扩展后递增）。 */
    public static final String PROTOCOL_VERSION = "6";

    /** S2C 草稿副本的客户端落点；由 {@code DimBlendClient} 在 Create 门控里 install。 */
    public static final ClientPayloadReceiver<StockKeeperDraftSyncPayload> DRAFT_SYNC_RECEIVER =
            new ClientPayloadReceiver<>();

    private StockKeeperDraftNetwork() {
    }

    /** 注册玩家附件与三个 payload；必须在 Create 在场时调用。 */
    public static void register(IEventBus modEventBus) {
        StockKeeperOrderDraftAttachments.ATTACHMENTS.register(modEventBus);
        modEventBus.addListener(StockKeeperDraftNetwork::onRegisterPayloads);
        NeoForge.EVENT_BUS.addListener((PlayerContainerEvent.Close event) -> {
            if (event.getEntity() instanceof ServerPlayer player) {
                StockKeeperDraftServerHandler.onContainerClosed(player, event.getContainer());
            }
        });
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent event) ->
                StockKeeperDraftServerHandler.clearSession(event.getEntity().getUUID()));
        NeoForge.EVENT_BUS.addListener((ServerStoppingEvent event) ->
                StockKeeperDraftServerHandler.clearAllSessions());
    }

    private static void onRegisterPayloads(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar(PROTOCOL_VERSION);
        registrar.playToClient(StockKeeperDraftSyncPayload.TYPE, StockKeeperDraftSyncPayload.STREAM_CODEC,
                DRAFT_SYNC_RECEIVER::handle);
        registrar.playToServer(StockKeeperDraftQueryPayload.TYPE, StockKeeperDraftQueryPayload.STREAM_CODEC,
                StockKeeperDraftServerHandler::handleQuery);
        registrar.playToServer(StockKeeperDraftSavePayload.TYPE, StockKeeperDraftSavePayload.STREAM_CODEC,
                StockKeeperDraftServerHandler::handleSave);
    }
}
