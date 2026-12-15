package dimblend.experience.compat.create.stockkeeperrequest;

import com.simibubi.create.AllMenuTypes;
import com.simibubi.create.content.logistics.BigItemStack;
import com.simibubi.create.content.logistics.packagerLink.LogisticallyLinkedBehaviour;
import com.simibubi.create.content.logistics.stockTicker.StockKeeperCategoryMenu;
import com.simibubi.create.content.logistics.stockTicker.StockKeeperRequestMenu;
import com.simibubi.create.content.logistics.stockTicker.StockTickerBlockEntity;
import com.simibubi.create.foundation.gui.menu.MenuBase;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * 服务端的草稿读写：全部以「玩家当前真的打开着这台管理员的面板（含 containerId）」为前置条件。
 *
 * <p>关屏时 {@code ServerboundContainerClosePacket} 会比 {@code Screen#removed()} 的最终补存包先到服务端，
 * 因此在 {@code PlayerContainerEvent.Close}（服务端确认该面板关闭的精确时刻）记录一次性宽限令牌
 * {@link ClosedTicker}：仅在关闭后 {@value StockKeeperDraftRules#CLOSE_FLUSH_TTL_TICKS} tick（2 秒）内、
 * 且 {@code dimension + pos + containerId} 全部精确一致时放行一次性补存（命中即删），
 * 无论面板先前开了多久都不会丢单。</p>
 */
public final class StockKeeperDraftServerHandler {

    private record ClosedTicker(ResourceKey<Level> dimension, BlockPos pos, Optional<UUID> frequency,
            int containerId, long closedAtServerTick) {
    }

    private static final Map<UUID, ClosedTicker> RECENTLY_CLOSED = new ConcurrentHashMap<>();

    private StockKeeperDraftServerHandler() {
    }

    /**
     * 服务端确认关闭仓库管理员订货面板时开启 40 tick 一次性补存宽限。
     *
     * <p>Create 6.0.10 的 {@code StockKeeperRequestMenu.create} 在服务端实际构造
     * {@code StockKeeperCategoryMenu}（菜单类型仍是 {@code STOCK_KEEPER_REQUEST}），
     * 必须通过 {@link #asRequestTicker} 同时接受两种实现类。</p>
     */
    public static void onContainerClosed(ServerPlayer player, AbstractContainerMenu container) {
        if (player == null) {
            return;
        }
        StockTickerBlockEntity ticker = asRequestTicker(container);
        if (ticker == null) {
            return;
        }
        RECENTLY_CLOSED.put(player.getUUID(), new ClosedTicker(
                ticker.getLevel().dimension(),
                ticker.getBlockPos().immutable(),
                frequencyOf(ticker),
                container.containerId,
                serverTick(player)));
    }

    public static void clearSession(UUID playerId) {
        if (playerId != null) {
            RECENTLY_CLOSED.remove(playerId);
        }
    }

    public static void clearAllSessions() {
        RECENTLY_CLOSED.clear();
    }

    /** 打开面板后的查询：命中同一管理员回草稿副本；点击了任意其他管理员立刻清空缓存。 */
    public static void handleQuery(StockKeeperDraftQueryPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) {
                return;
            }
            StockTickerBlockEntity ticker = openTicker(player, payload.pos(), payload.containerId());
            if (ticker == null) {
                send(player, StockKeeperDraftSyncPayload.none(payload.pos(), payload.containerId()));
                return;
            }

            RECENTLY_CLOSED.remove(player.getUUID());
            ResourceKey<Level> dimension = ticker.getLevel().dimension();
            BlockPos pos = ticker.getBlockPos().immutable();
            Optional<UUID> frequency = frequencyOf(ticker);

            StockKeeperOrderDraft stored = player.getData(StockKeeperOrderDraftAttachments.ORDER_DRAFT.get());
            if (!stored.hasEntries()) {
                send(player, StockKeeperDraftSyncPayload.none(pos, payload.containerId()));
                return;
            }
            if (stored.matches(dimension, pos, frequency)) {
                send(player, StockKeeperDraftSyncPayload.of(stored, payload.containerId()));
                return;
            }
            // 点击了其他仓库管理员（坐标/维度/物流频率任一不匹配）：按规则立即清空玩家订货缓存。
            player.setData(StockKeeperOrderDraftAttachments.ORDER_DRAFT.get(), StockKeeperOrderDraft.EMPTY);
            send(player, StockKeeperDraftSyncPayload.none(pos, payload.containerId()));
        });
    }

    /** 客户端节流上推或关屏补存的订单改动：先净化再落盘，空单直接清空缓存。 */
    public static void handleSave(StockKeeperDraftSavePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) {
                return;
            }
            ResourceKey<Level> dimension;
            BlockPos pos;
            Optional<UUID> frequency;
            long now = serverTick(player);

            StockTickerBlockEntity ticker = openTicker(player, payload.pos(), payload.containerId());
            if (ticker != null) {
                dimension = ticker.getLevel().dimension();
                pos = ticker.getBlockPos().immutable();
                frequency = frequencyOf(ticker);
            } else {
                ClosedTicker recent = RECENTLY_CLOSED.get(player.getUUID());
                if (recent == null || !StockKeeperDraftRules.canAcceptCloseFlush(
                        recent.dimension(), recent.pos(), recent.containerId(), recent.closedAtServerTick(),
                        player.level().dimension(), payload.pos(), payload.containerId(), now)) {
                    return;
                }
                RECENTLY_CLOSED.remove(player.getUUID(), recent);
                dimension = recent.dimension();
                pos = recent.pos();
                frequency = recent.frequency();
            }

            List<BigItemStack> entries = payload.entries();
            List<StockKeeperOrderDraft.RecipeEntry> recipes = payload.recipes();
            StockKeeperOrderDraft next = entries.isEmpty() && recipes.isEmpty()
                    ? StockKeeperOrderDraft.EMPTY
                    : new StockKeeperOrderDraft(dimension, pos, frequency, entries, recipes);
            player.setData(StockKeeperOrderDraftAttachments.ORDER_DRAFT.get(), next);
        });
    }

    private static StockTickerBlockEntity openTicker(ServerPlayer player, BlockPos expected, int expectedContainerId) {
        if (expected == null) {
            return null;
        }
        AbstractContainerMenu container = player.containerMenu;
        if (container == null || container.containerId != expectedContainerId) {
            return null;
        }
        StockTickerBlockEntity ticker = asRequestTicker(container);
        if (ticker == null || !ticker.getBlockPos().equals(expected)) {
            return null;
        }
        return ticker;
    }

    /**
     * 当前菜单是否为仓库管理员订货面板并返回其管理员方块实体。
     *
     * <p>Create 6.0.10：客户端构造 {@link StockKeeperRequestMenu}，服务端由
     * {@code StockKeeperRequestMenu.create} 构造 {@link StockKeeperCategoryMenu}，
     * 两者都是 {@link MenuBase} 子类且类型同为 {@link AllMenuTypes#STOCK_KEEPER_REQUEST}；
     * 分类编辑面板使用 {@code STOCK_KEEPER_CATEGORY}，必须排除。先判实现类再读
     * {@code getType()}，避免原版空 MenuType 菜单抛 {@code UnsupportedOperationException}。</p>
     */
    private static StockTickerBlockEntity asRequestTicker(AbstractContainerMenu container) {
        if (container == null) {
            return null;
        }
        boolean knownRequestMenuClass = container instanceof StockKeeperRequestMenu
                || container instanceof StockKeeperCategoryMenu;
        if (!StockKeeperDraftRules.isRequestMenu(knownRequestMenuClass,
                knownRequestMenuClass ? container.getType() : null,
                AllMenuTypes.STOCK_KEEPER_REQUEST.get())) {
            return null;
        }
        if (!(container instanceof MenuBase<?> menu)) {
            return null;
        }
        return menu.contentHolder instanceof StockTickerBlockEntity ticker && ticker.getLevel() != null
                ? ticker : null;
    }

    private static long serverTick(ServerPlayer player) {
        return player.server == null ? 0L : player.server.getTickCount();
    }

    private static Optional<UUID> frequencyOf(StockTickerBlockEntity ticker) {
        LogisticallyLinkedBehaviour behaviour = ticker.behaviour;
        return behaviour == null ? Optional.empty() : Optional.ofNullable(behaviour.freqId);
    }

    private static void send(ServerPlayer player, CustomPacketPayload payload) {
        PacketDistributor.sendToPlayer(player, payload);
    }
}
