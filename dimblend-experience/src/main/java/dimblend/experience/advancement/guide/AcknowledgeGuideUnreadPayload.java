package dimblend.experience.advancement.guide;

import dimblend.experience.DimBlend;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * C2S 单卡确认：玩家在成就界面真正悬停看过某张未读指南卡后，请求服务端只把该卡从持久未读队列移除。
 *
 * <p>打开成就界面本身不再发送全清包——未悬停确认的卡留在服务端持久化 {@code UNREAD} 里，
 * 重连后仍会同步回来恢复高亮、页签标记与打开自动跳转。</p>
 */
public record AcknowledgeGuideUnreadPayload(ResourceLocation cardId) implements CustomPacketPayload {
    public static final Type<AcknowledgeGuideUnreadPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(DimBlend.MODID, "guide_unread_ack"));

    public static final StreamCodec<ByteBuf, AcknowledgeGuideUnreadPayload> STREAM_CODEC =
            ResourceLocation.STREAM_CODEC.map(AcknowledgeGuideUnreadPayload::new,
                    AcknowledgeGuideUnreadPayload::cardId);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}