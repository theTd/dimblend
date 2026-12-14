package dimblend.experience.compat.create.stockkeeperrequest;

import dimblend.experience.DimBlend;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * 客户端打开仓库管理员面板后，向服务端索要这台方块上的订货草稿（C2S）。
 *
 * @param pos         仓库管理员方块坐标（服务端按当前打开菜单交叉校验）
 * @param containerId 当前打开的菜单会话 id（用于防同坐标快速重开时旧回包串台）
 */
public record StockKeeperDraftQueryPayload(BlockPos pos, int containerId) implements CustomPacketPayload {

    public static final Type<StockKeeperDraftQueryPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(DimBlend.MODID, "stock_keeper_draft_query"));

    public static final StreamCodec<ByteBuf, StockKeeperDraftQueryPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC,
            StockKeeperDraftQueryPayload::pos,
            ByteBufCodecs.VAR_INT,
            StockKeeperDraftQueryPayload::containerId,
            StockKeeperDraftQueryPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
