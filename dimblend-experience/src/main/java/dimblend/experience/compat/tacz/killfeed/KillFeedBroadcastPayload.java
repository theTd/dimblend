package dimblend.experience.compat.tacz.killfeed;

import dimblend.experience.DimBlend;
import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * 击杀信息全局广播 S2C 包（批次 1219）：服务端在 {@code TaczKillFeedGlobal} 里组好一条
 * 击杀事件的结构化字段，全服所有玩家都收一份，由客户端本地渲染成自己那一行
 * （「自己击杀」的 Aqua 高亮按 {@code attackerUuid} 与本地玩家 UUID 比对，而不是服务端写死）。
 *
 * <p>只含原版类型（{@link UUID} / {@link Component} / {@link ResourceLocation}），
 * 不 import 任何 TaCZ 或 {@code tacz_kill_feed} 的类，因此本包与 {@code KillFeedNetwork}
 * 在两端无条件注册也不会在缺 TaCZ 的环境里炸。</p>
 */
public record KillFeedBroadcastPayload(
        UUID attackerUuid,
        Component attackerName,
        Component victimName,
        boolean headshot,
        ResourceLocation gunId,
        int distance,
        boolean victimIsPlayer) implements CustomPacketPayload {

    public static final Type<KillFeedBroadcastPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(DimBlend.MODID, "kill_feed_broadcast"));

    /**
     * 手写 {@link StreamCodec#of} 而不是 {@code StreamCodec.composite}：{@code UUIDUtil} /
     * {@code ResourceLocation} 的 codec 是 {@code StreamCodec<ByteBuf, ?>}，{@code Component} 的是
     * {@code StreamCodec<RegistryFriendlyByteBuf, Component>}，7 元 composite 的泛型推导把缓冲类型
     * 推不出共同上界；这里统一以 {@link RegistryFriendlyByteBuf} 为缓冲类型逐字段编解码。
     */
    public static final StreamCodec<RegistryFriendlyByteBuf, KillFeedBroadcastPayload> STREAM_CODEC =
            StreamCodec.of(KillFeedBroadcastPayload::encode, KillFeedBroadcastPayload::decode);

    private static void encode(RegistryFriendlyByteBuf buf, KillFeedBroadcastPayload payload) {
        UUIDUtil.STREAM_CODEC.encode(buf, payload.attackerUuid());
        ComponentSerialization.STREAM_CODEC.encode(buf, payload.attackerName());
        ComponentSerialization.STREAM_CODEC.encode(buf, payload.victimName());
        buf.writeBoolean(payload.headshot());
        ResourceLocation.STREAM_CODEC.encode(buf, payload.gunId());
        buf.writeVarInt(payload.distance());
        buf.writeBoolean(payload.victimIsPlayer());
    }

    private static KillFeedBroadcastPayload decode(RegistryFriendlyByteBuf buf) {
        return new KillFeedBroadcastPayload(
                UUIDUtil.STREAM_CODEC.decode(buf),
                ComponentSerialization.STREAM_CODEC.decode(buf),
                ComponentSerialization.STREAM_CODEC.decode(buf),
                buf.readBoolean(),
                ResourceLocation.STREAM_CODEC.decode(buf),
                buf.readVarInt(),
                buf.readBoolean());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}