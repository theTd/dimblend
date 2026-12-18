package dimblend.experience.compat.starlight.alloyfurnace.network;

import dimblend.experience.DimBlend;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * 自动模式幽灵过滤设置（C2S）：{@code gridSlot} 为 0..8 的网格格；{@code stack} 为空表示清除该格过滤。
 */
public record AlloyFurnaceFilterPayload(int containerId, int gridSlot, ItemStack stack) implements CustomPacketPayload {

    public static final Type<AlloyFurnaceFilterPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(DimBlend.MODID, "alloy_furnace_filter"));

    public static final StreamCodec<RegistryFriendlyByteBuf, AlloyFurnaceFilterPayload> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.VAR_INT,
                    AlloyFurnaceFilterPayload::containerId,
                    ByteBufCodecs.VAR_INT,
                    AlloyFurnaceFilterPayload::gridSlot,
                    ItemStack.OPTIONAL_STREAM_CODEC,
                    AlloyFurnaceFilterPayload::stack,
                    AlloyFurnaceFilterPayload::new);

    public AlloyFurnaceFilterPayload {
        stack = stack == null || stack.isEmpty() ? ItemStack.EMPTY : stack.copyWithCount(1);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(AlloyFurnaceFilterPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                dimblend.experience.compat.starlight.alloyfurnace.AlloyFurnaceAutoService.handleFilterPacket(
                        player, payload);
            }
        });
    }
}