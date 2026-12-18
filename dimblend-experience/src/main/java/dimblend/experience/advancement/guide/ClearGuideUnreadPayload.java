package dimblend.experience.advancement.guide;

import dimblend.experience.DimBlend;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** C2S notification: the player opened the advancements screen, clear all unread guide cards. */
public record ClearGuideUnreadPayload() implements CustomPacketPayload {
    public static final Type<ClearGuideUnreadPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(DimBlend.MODID, "guide_unread_clear"));

    public static final StreamCodec<ByteBuf, ClearGuideUnreadPayload> STREAM_CODEC =
            StreamCodec.unit(new ClearGuideUnreadPayload());

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
