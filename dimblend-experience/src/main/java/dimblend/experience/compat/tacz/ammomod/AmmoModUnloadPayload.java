package dimblend.experience.compat.tacz.ammomod;

import dimblend.experience.DimBlend;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * 「弹种」槽卸载 C2S：把主手枪上的弹种取回背包。
 *
 * <p>非创造模式下背包塞不下时必须<b>拒绝</b>（不在枪上销毁、不丢地），与 TaCZ 的
 * {@code gui.tacz.gun_refit.unload.no_space} 语义一致。</p>
 */
public record AmmoModUnloadPayload(int gunSlotIndex) implements CustomPacketPayload {

    public static final Type<AmmoModUnloadPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(DimBlend.MODID, "ammo_mod_unload"));

    public static final StreamCodec<ByteBuf, AmmoModUnloadPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT,
            AmmoModUnloadPayload::gunSlotIndex,
            AmmoModUnloadPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(AmmoModUnloadPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                AmmoModServerActions.unload(player, payload.gunSlotIndex());
            }
        });
    }
}
