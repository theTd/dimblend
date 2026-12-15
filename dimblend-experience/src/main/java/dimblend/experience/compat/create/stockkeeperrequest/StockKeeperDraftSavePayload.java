package dimblend.experience.compat.create.stockkeeperrequest;

import com.simibubi.create.content.logistics.BigItemStack;
import dimblend.experience.DimBlend;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * 客户端把当前订货条目与合成配方条目推给服务端落盘（C2S）。
 *
 * @param pos         仓库管理员方块坐标
 * @param containerId 当前菜单会话 id（用于服务端验证会话一致性及一次性关屏补存）
 * @param freqId      客户端看到的物流频率 id
 * @param entries     订货条目（已在客户端净化过，服务端会再净化一次）
 * @param recipes     合成配方条目（只存配方 id + 数量，已在客户端净化过）
 */
public record StockKeeperDraftSavePayload(BlockPos pos, int containerId, Optional<UUID> freqId,
        List<BigItemStack> entries, List<StockKeeperOrderDraft.RecipeEntry> recipes) implements CustomPacketPayload {

    public static final Type<StockKeeperDraftSavePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(DimBlend.MODID, "stock_keeper_draft_save"));

    public static final StreamCodec<RegistryFriendlyByteBuf, StockKeeperDraftSavePayload> STREAM_CODEC =
            StreamCodec.composite(
                    BlockPos.STREAM_CODEC,
                    StockKeeperDraftSavePayload::pos,
                    ByteBufCodecs.VAR_INT,
                    StockKeeperDraftSavePayload::containerId,
                    ByteBufCodecs.optional(UUIDUtil.STREAM_CODEC),
                    StockKeeperDraftSavePayload::freqId,
                    BigItemStack.STREAM_CODEC.apply(ByteBufCodecs.list(StockKeeperDraftRules.MAX_ENTRIES)),
                    StockKeeperDraftSavePayload::entries,
                    StockKeeperOrderDraft.RecipeEntry.STREAM_CODEC
                            .apply(ByteBufCodecs.list(StockKeeperDraftRules.MAX_ENTRIES)),
                    StockKeeperDraftSavePayload::recipes,
                    StockKeeperDraftSavePayload::new);

    public StockKeeperDraftSavePayload {
        freqId = freqId == null ? Optional.empty() : freqId;
        entries = StockKeeperOrderDraft.copyEntries(entries);
        recipes = StockKeeperOrderDraft.copyRecipes(recipes);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
