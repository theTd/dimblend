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
 * 「弹种」槽装配 C2S：只提交「从背包哪一格装到主手枪上」，弹种 id 与最终键位全部由服务端复核。
 *
 * <p>与 TaCZ {@code ClientMessageRefitGun} 同构（{@code attachmentSlotIndex} 是 {@code Inventory}
 * 容器下标，{@code gunSlotIndex} 是快捷栏下标），但走的是独立键 + 白名单校验。</p>
 */
public record AmmoModRefitPayload(int attachmentSlotIndex, int gunSlotIndex) implements CustomPacketPayload {

    public static final Type<AmmoModRefitPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(DimBlend.MODID, "ammo_mod_refit"));

    public static final StreamCodec<ByteBuf, AmmoModRefitPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT,
            AmmoModRefitPayload::attachmentSlotIndex,
            ByteBufCodecs.VAR_INT,
            AmmoModRefitPayload::gunSlotIndex,
            AmmoModRefitPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(AmmoModRefitPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                AmmoModServerActions.install(player, payload.attachmentSlotIndex(), payload.gunSlotIndex());
            }
        });
    }
}
