package dimblend.experience.advancement.guide;

import dimblend.experience.DimBlend;
import io.netty.buffer.ByteBuf;
import java.util.List;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * S2C sync of the player's unread page-1 guide cards.
 *
 * <p>{@code animateReplace=true} means a new card was just earned: the HUD slides the old card
 * out left before sliding the newest one in. {@code false} is an authoritative sync on login,
 * respawn, dimension change or revoke cleanup.</p>
 */
public record GuideUnreadSyncPayload(List<ResourceLocation> unread, boolean animateReplace)
        implements CustomPacketPayload {
    public static final Type<GuideUnreadSyncPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(DimBlend.MODID, "guide_unread_sync"));

    public static final StreamCodec<ByteBuf, GuideUnreadSyncPayload> STREAM_CODEC = StreamCodec.composite(
            ResourceLocation.STREAM_CODEC.apply(ByteBufCodecs.list(GuideUnreadData.MAX_UNREAD)),
            GuideUnreadSyncPayload::unread,
            ByteBufCodecs.BOOL,
            GuideUnreadSyncPayload::animateReplace,
            GuideUnreadSyncPayload::new);

    public GuideUnreadSyncPayload {
        unread = GuideUnreadData.normalize(unread);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
