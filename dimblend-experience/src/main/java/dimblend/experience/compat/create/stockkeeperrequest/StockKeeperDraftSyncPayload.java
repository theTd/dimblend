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
 * 服务端回给客户端的草稿副本（S2C），按 {@code pos + containerId} 与当前打开的菜单严格匹配。
 */
public record StockKeeperDraftSyncPayload(BlockPos pos, int containerId, Optional<UUID> freqId, boolean hasDraft,
        List<BigItemStack> entries) implements CustomPacketPayload {

    public static final Type<StockKeeperDraftSyncPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(DimBlend.MODID, "stock_keeper_draft_sync"));

    public static final StreamCodec<RegistryFriendlyByteBuf, StockKeeperDraftSyncPayload> STREAM_CODEC =
            StreamCodec.composite(
                    BlockPos.STREAM_CODEC,
                    StockKeeperDraftSyncPayload::pos,
                    ByteBufCodecs.VAR_INT,
                    StockKeeperDraftSyncPayload::containerId,
                    ByteBufCodecs.optional(UUIDUtil.STREAM_CODEC),
                    StockKeeperDraftSyncPayload::freqId,
                    ByteBufCodecs.BOOL,
                    StockKeeperDraftSyncPayload::hasDraft,
                    BigItemStack.STREAM_CODEC.apply(ByteBufCodecs.list(StockKeeperDraftRules.MAX_ENTRIES)),
                    StockKeeperDraftSyncPayload::entries,
                    StockKeeperDraftSyncPayload::new);

    public StockKeeperDraftSyncPayload {
        freqId = freqId == null ? Optional.empty() : freqId;
        entries = hasDraft ? StockKeeperOrderDraft.copyEntries(entries) : List.of();
    }

    public static StockKeeperDraftSyncPayload none(BlockPos pos, int containerId) {
        return new StockKeeperDraftSyncPayload(pos, containerId, Optional.empty(), false, List.of());
    }

    public static StockKeeperDraftSyncPayload of(StockKeeperOrderDraft draft, int containerId) {
        return new StockKeeperDraftSyncPayload(draft.pos(), containerId, draft.freqId(), draft.hasEntries(),
                draft.entries());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
