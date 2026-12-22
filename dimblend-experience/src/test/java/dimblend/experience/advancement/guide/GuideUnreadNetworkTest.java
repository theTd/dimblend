package dimblend.experience.advancement.guide;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.netty.buffer.Unpooled;
import java.util.List;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

/**
 * Blocking #6：单卡确认协议（{@link AcknowledgeGuideUnreadPayload}）与服务端按单卡移除逻辑，
 * 以及 {@code guide_unread_sync} 载荷的编解码回归。
 */
class GuideUnreadNetworkTest {
    private static ResourceLocation card(String path) {
        return ResourceLocation.fromNamespaceAndPath("dimblend_experience", "guide/" + path);
    }

    private static final ResourceLocation SURVIVAL_NEWEST = card("survival/ice_making");
    private static final ResourceLocation TRAIN_SECOND = card("train/vehicle_armor");
    private static final ResourceLocation NOT_GUIDE = ResourceLocation.fromNamespaceAndPath(
            "dimblend_experience", "dbl/scatter_0");
    private static final ResourceLocation OTHER_NAMESPACE = ResourceLocation.fromNamespaceAndPath(
            "minecraft", "guide/survival/ice_making");
    private static final ResourceLocation GUIDE_ROOT = card("survival/root");

    @Test
    void protocolVersionIsBumpedForSingleCardAckReplacingLegacyClearPacket() {
        assertEquals("2", GuideUnreadNetwork.PROTOCOL_VERSION,
                "guide_unread_ack 替换旧 guide_unread_clear 后协议版本必须升到 \"2\"，避免新旧版握手混包");
    }

    @Test
    void acknowledgePayloadRoundTripsThroughStreamCodecWithDedicatedId() {
        assertEquals(ResourceLocation.fromNamespaceAndPath("dimblend_experience", "guide_unread_ack"),
                AcknowledgeGuideUnreadPayload.TYPE.id(), "单卡确认包必须有独立 payload id");
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            AcknowledgeGuideUnreadPayload original = new AcknowledgeGuideUnreadPayload(SURVIVAL_NEWEST);
            AcknowledgeGuideUnreadPayload.STREAM_CODEC.encode(buffer, original);
            AcknowledgeGuideUnreadPayload decoded = AcknowledgeGuideUnreadPayload.STREAM_CODEC.decode(buffer);
            assertEquals(original, decoded);
            assertEquals(SURVIVAL_NEWEST, decoded.cardId());
            assertTrue(original.type() == AcknowledgeGuideUnreadPayload.TYPE);
        } finally {
            buffer.release();
        }
    }

    @Test
    void acknowledgeRemovesOnlyThatGuideCardFromPersistedUnread() {
        GuideUnreadData current = GuideUnreadData.EMPTY.plus(TRAIN_SECOND).plus(SURVIVAL_NEWEST);
        GuideUnreadData next = GuideUnreadNetwork.acknowledge(current, SURVIVAL_NEWEST);
        assertEquals(List.of(TRAIN_SECOND), next.unread(), "只移除被确认的那一张，其它未读保留");
        assertEquals(List.of(TRAIN_SECOND, SURVIVAL_NEWEST), current.unread(), "原数据不变");

        // 重复确认已移除的卡：无变化，原样返回同一实例（调用方不会写回 attachment）。
        assertSame(next, GuideUnreadNetwork.acknowledge(next, SURVIVAL_NEWEST));
    }

    @Test
    void acknowledgeRejectsIllegalIdsAndNullWithoutChangingPersistedUnread() {
        GuideUnreadData current = GuideUnreadData.EMPTY.plus(TRAIN_SECOND).plus(SURVIVAL_NEWEST);
        assertSame(current, GuideUnreadNetwork.acknowledge(current, null), "null 不得改未读");
        assertSame(current, GuideUnreadNetwork.acknowledge(current, NOT_GUIDE), "非指南成就不得改未读");
        assertSame(current, GuideUnreadNetwork.acknowledge(current, OTHER_NAMESPACE), "其它命名空间不得改未读");
        assertSame(current, GuideUnreadNetwork.acknowledge(current, GUIDE_ROOT), "指南根节点不得被当作卡片");
        assertEquals(List.of(TRAIN_SECOND, SURVIVAL_NEWEST), current.unread());
    }

    @Test
    void acknowledgeMissingGuideCardOrEmptyQueueIsANoOp() {
        assertSame(GuideUnreadData.EMPTY,
                GuideUnreadNetwork.acknowledge(GuideUnreadData.EMPTY, SURVIVAL_NEWEST),
                "空队列确认无操作");
        GuideUnreadData onlyTrain = GuideUnreadData.EMPTY.plus(TRAIN_SECOND);
        assertSame(onlyTrain, GuideUnreadNetwork.acknowledge(onlyTrain, SURVIVAL_NEWEST),
                "不在队列里的指南卡确认无操作");
    }

    @Test
    void syncPayloadRoundTripsUnreadListAndAnimateFlag() {
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            GuideUnreadSyncPayload authoritative =
                    new GuideUnreadSyncPayload(List.of(TRAIN_SECOND, SURVIVAL_NEWEST), false);
            GuideUnreadSyncPayload.STREAM_CODEC.encode(buffer, authoritative);
            GuideUnreadSyncPayload decoded = GuideUnreadSyncPayload.STREAM_CODEC.decode(buffer);
            assertEquals(List.of(TRAIN_SECOND, SURVIVAL_NEWEST), decoded.unread());
            assertFalse(decoded.animateReplace(), "登录/重生/换维度/撤销的权威同步 animateReplace=false");

            GuideUnreadSyncPayload earned = new GuideUnreadSyncPayload(List.of(SURVIVAL_NEWEST), true);
            GuideUnreadSyncPayload.STREAM_CODEC.encode(buffer, earned);
            GuideUnreadSyncPayload decodedEarned = GuideUnreadSyncPayload.STREAM_CODEC.decode(buffer);
            assertEquals(List.of(SURVIVAL_NEWEST), decodedEarned.unread());
            assertTrue(decodedEarned.animateReplace(), "新解锁同步 animateReplace=true");
        } finally {
            buffer.release();
        }
    }
}