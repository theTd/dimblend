package dimblend.experience.compat.starlight.alloyfurnace.client;

import dimblend.experience.compat.starlight.alloyfurnace.AlloyFurnaceAutoRules;
import dimblend.experience.compat.starlight.alloyfurnace.network.AlloyFurnaceAutoSyncPayload;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.item.ItemStack;

/**
 * 客户端缓存的合金炉自动模式状态（按当前打开的 {@code containerId} 匹配）。
 * 状态只来自服务端 S2C 同步包；拖拽涂抹过滤时做一次本地乐观更新。
 */
public final class AlloyFurnaceAutoClient {

    private record SyncState(int containerId, boolean autoMode, boolean stopped, int pausedLitTicks,
            int pausedTotalLitTicks, List<ItemStack> filters) {
    }

    private static final SyncState EMPTY = new SyncState(-1, false, false, 0, 0, List.of());
    private static volatile SyncState state = EMPTY;

    private AlloyFurnaceAutoClient() {
    }

    public static void accept(AlloyFurnaceAutoSyncPayload payload) {
        state = new SyncState(payload.containerId(), payload.autoMode(), payload.stopped(),
                payload.pausedLitTicks(), payload.pausedTotalLitTicks(), payload.filters());
    }

    public static boolean autoMode(int containerId) {
        SyncState current = state;
        return current.containerId() == containerId && current.autoMode();
    }

    /**
     * 自动模式停机冷却期间，界面左下角燃料指示应改画的蓝色进度（0..1，保持停机前的百分比）；
     * 不满足条件（非自动 / 未停机 / 无暂停燃料 / containerId 不匹配）返回 0。
     */
    public static float coolingBlueFuelProgress(int containerId) {
        SyncState current = state;
        if (current.containerId() != containerId) {
            return 0.0F;
        }
        return AlloyFurnaceAutoRules.coolingBlueFuelProgress(current.autoMode(), current.stopped(),
                current.pausedLitTicks(), current.pausedTotalLitTicks());
    }

    public static ItemStack filter(int containerId, int grid) {
        SyncState current = state;
        if (current.containerId() != containerId || grid < 0 || grid >= current.filters().size()) {
            return ItemStack.EMPTY;
        }
        return current.filters().get(grid);
    }

    public static void setFilterLocal(int containerId, int grid, ItemStack stack) {
        SyncState current = state;
        if (current.containerId() != containerId || grid < 0 || grid >= current.filters().size()) {
            return;
        }
        List<ItemStack> copy = new ArrayList<>(current.filters());
        copy.set(grid, stack == null || stack.isEmpty() ? ItemStack.EMPTY : stack.copyWithCount(1));
        state = new SyncState(current.containerId(), current.autoMode(), current.stopped(),
                current.pausedLitTicks(), current.pausedTotalLitTicks(), List.copyOf(copy));
    }

    public static void reset() {
        state = EMPTY;
    }
}