package dimblend.experience.compat.create.stockkeeperrequest.client;

import com.simibubi.create.content.logistics.BigItemStack;
import dimblend.experience.compat.create.stockkeeperrequest.StockKeeperDraftQueryPayload;
import dimblend.experience.compat.create.stockkeeperrequest.StockKeeperDraftSavePayload;
import dimblend.experience.compat.create.stockkeeperrequest.StockKeeperDraftSyncPayload;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * 客户端草稿信箱：按 {@code BlockPos + containerId} 精确匹配菜单会话，
 * 避免高延迟下关闭后快速重开同坐标界面时被上一轮滞后回包串台。
 */
public final class StockKeeperDraftClient {

    private static volatile StockKeeperDraftSyncPayload pending;

    private StockKeeperDraftClient() {
    }

    public static void accept(StockKeeperDraftSyncPayload payload) {
        if (payload != null) {
            pending = payload;
        }
    }

    public static void clear() {
        pending = null;
    }

    public static List<BigItemStack> consumeFor(BlockPos pos, int containerId) {
        StockKeeperDraftSyncPayload payload = pending;
        if (payload == null || pos == null || !pos.equals(payload.pos()) || payload.containerId() != containerId) {
            return null;
        }
        pending = null;
        return payload.entries();
    }

    public static void requestDraft(BlockPos pos, int containerId) {
        if (pos == null || !canSend()) {
            return;
        }
        PacketDistributor.sendToServer(new StockKeeperDraftQueryPayload(pos, containerId));
    }

    public static void pushDraft(BlockPos pos, int containerId, Optional<UUID> freqId, List<BigItemStack> entries) {
        if (pos == null || !canSend()) {
            return;
        }
        PacketDistributor.sendToServer(new StockKeeperDraftSavePayload(pos, containerId, freqId, entries));
    }

    private static boolean canSend() {
        return Minecraft.getInstance().getConnection() != null;
    }
}
