package dimblend.experience.advancement.guide;

import dimblend.experience.DimBlend;
import dimblend.experience.advancement.GuideAdvancements;
import dimblend.experience.network.ClientPayloadReceiver;
import java.util.List;
import javax.annotation.Nullable;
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
    /**
     * 协议版本："1" 为旧版（含已移除的全清包 {@code guide_unread_clear}）；"2" 用单卡确认
     * {@code guide_unread_ack} 替换全清包（不兼容旧握手，避免新旧版混包）。
     */
    public static final String PROTOCOL_VERSION = "2";

    /** Client sink installed by {@code DimBlendClient} on setup; silent no-op when absent. */
    public static final ClientPayloadReceiver<GuideUnreadSyncPayload> SYNC_RECEIVER = new ClientPayloadReceiver<>();

    @SubscribeEvent
    public static void onRegisterPayloads(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar(PROTOCOL_VERSION);
        registrar.playToClient(GuideUnreadSyncPayload.TYPE, GuideUnreadSyncPayload.STREAM_CODEC,
                SYNC_RECEIVER::handle);
        registrar.playToServer(AcknowledgeGuideUnreadPayload.TYPE, AcknowledgeGuideUnreadPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> {
                    if (context.player() instanceof ServerPlayer player) {
                        acknowledge(player, payload.cardId());
                    }
                }));
    }

    /**
     * 服务端单卡确认的纯数据逻辑：只有合法的指南卡 {@code cardId} 且确实在持久未读队列里时才移除
     * （{@link GuideUnreadData#without(ResourceLocation)}）；非法 id / 不在队列里时原样返回同一实例。
     */
    public static GuideUnreadData acknowledge(GuideUnreadData current, @Nullable ResourceLocation cardId) {
        if (cardId == null || !GuideAdvancements.isGuideCard(cardId)) {
            return current;
        }
        return current.without(cardId);
    }

    /**
     * 对在线玩家应用单卡确认：仅当数据真的变化时写回 {@code UNREAD} attachment；处理完（无论是否真的移除）
     * 都回发 {@code animateReplace=false} 的权威同步（Blocking #4），让客户端收到不含该卡的完整未读列表后
     * 安全清掉 {@code pendingAcks} 里的待确认标记。
     *
     * @return 该卡是否真的从持久未读队列中移除了
     */
    public static boolean acknowledge(ServerPlayer player, @Nullable ResourceLocation cardId) {
        GuideUnreadData current = player.getData(GuideUnreadAttachments.UNREAD.get());
        GuideUnreadData next = acknowledge(current, cardId);
        boolean changed = !next.equals(current);
        if (changed) {
            player.setData(GuideUnreadAttachments.UNREAD.get(), next);
        }
        send(player, next.unread(), false);
        return changed;
    }

    public static void send(ServerPlayer player, List<ResourceLocation> unread, boolean animateReplace) {
        PacketDistributor.sendToPlayer(player, new GuideUnreadSyncPayload(unread, animateReplace));
    }

    private GuideUnreadNetwork() {
    }
}