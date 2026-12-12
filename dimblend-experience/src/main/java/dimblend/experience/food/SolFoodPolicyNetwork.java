package dimblend.experience.food;

import dimblend.experience.DimBlend;
import dimblend.experience.network.ClientPayloadReceiver;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * 受限食物集合的网络注册与同步时机。
 *
 * <p>注册（MOD 总线）由 {@code @EventBusSubscriber} 自挂，不需要在 {@link DimBlend} 构造器
 * 里再写一行；服务器侧的两条游戏总线监听由 {@link #register()} 显式挂上（入口在主类）。</p>
 *
 * <p>时序按 NeoForge 21.1.249 核对：登录的 {@code OnDatapackSyncEvent} 在
 * {@code ClientboundUpdateRecipesPacket} 之前，{@code /reload} 的在 tags/recipes 广播之前，
 * 所以客户端在第一次使用入口之前就能拿到位图。</p>
 */
@EventBusSubscriber(modid = DimBlend.MODID, bus = EventBusSubscriber.Bus.MOD)
public final class SolFoodPolicyNetwork {

    /** 客户端接收槽（由 {@code DimBlendClient} 安装实际 sink；未安装时静默丢弃）。 */
    public static final ClientPayloadReceiver<SolFoodPolicyPayload> RECEIVER = new ClientPayloadReceiver<>();

    @SubscribeEvent
    public static void onRegisterPayloads(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToClient(SolFoodPolicyPayload.TYPE, SolFoodPolicyPayload.STREAM_CODEC,
                RECEIVER::handle);
    }

    /** 服务器侧同步（游戏总线）：开局算一次 + 登录/reload 时按需重算并下发。 */
    public static void register() {
        NeoForge.EVENT_BUS.addListener(SolFoodPolicyNetwork::onServerStarted);
        NeoForge.EVENT_BUS.addListener(SolFoodPolicyNetwork::onDatapackSync);
    }

    private static void onServerStarted(ServerStartedEvent event) {
        SolFoodPolicy.recompute(event.getServer());
        broadcast(event.getServer());
    }

    private static void onDatapackSync(OnDatapackSyncEvent event) {
        MinecraftServer server = event.getPlayerList().getServer();
        if (event.getPlayer() == null) {
            SolFoodPolicy.recompute(server);
            broadcast(server);
            return;
        }
        if (!SolFoodPolicy.hasSnapshot()) {
            SolFoodPolicy.recompute(server);
        }
        PacketDistributor.sendToPlayer(event.getPlayer(), payload());
    }

    private static void broadcast(MinecraftServer server) {
        SolFoodPolicyPayload payload = payload();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            PacketDistributor.sendToPlayer(player, payload);
        }
    }

    private static SolFoodPolicyPayload payload() {
        return new SolFoodPolicyPayload(SolFoodPolicy.snapshotWords());
    }

    private SolFoodPolicyNetwork() {
    }
}
