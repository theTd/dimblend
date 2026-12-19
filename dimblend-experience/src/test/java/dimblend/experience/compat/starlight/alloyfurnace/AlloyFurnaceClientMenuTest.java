package dimblend.experience.compat.starlight.alloyfurnace;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.experience.compat.bowls.BowlTestBootstrap;
import dimblend.experience.compat.starlight.alloyfurnace.client.AlloyFurnaceAutoClient;
import dimblend.experience.compat.starlight.alloyfurnace.network.AlloyFurnaceAutoSyncPayload;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * B4 客户端菜单路径单测：客户端 {@code AlloyFurnaceMenu} 只包 {@code SimpleContainer(14)}，
 * {@code furnace == null}，自动模式与幽灵过滤必须走 {@code AlloyFurnaceAutoService} 的客户端钩子解析。
 */
class AlloyFurnaceClientMenuTest {

    private static final int CONTAINER_ID = 7;

    @BeforeAll
    static void bootstrapMinecraft() {
        BowlTestBootstrap.initialize();
    }

    @AfterEach
    void resetHooksAndClientState() {
        AlloyFurnaceAutoService.resetClientHooks();
        AlloyFurnaceAutoClient.reset();
    }

    private static void syncAutoMode(int containerId, boolean autoMode) {
        AlloyFurnaceAutoClient.accept(new AlloyFurnaceAutoSyncPayload(BlockPos.ZERO, containerId, autoMode,
                AlloyFurnaceAutoSyncPayload.FuelPause.NONE, List.of()));
        AlloyFurnaceAutoService.installClientHooks(AlloyFurnaceAutoClient::autoMode,
                AlloyFurnaceAutoClient::setFilterLocal);
    }

    @Test
    void clientCachesPausedFuelForTheCoolingBlueBar() {
        AlloyFurnaceAutoClient.accept(new AlloyFurnaceAutoSyncPayload(BlockPos.ZERO, CONTAINER_ID, true,
                new AlloyFurnaceAutoSyncPayload.FuelPause(true, 30, 60), List.of()));
        assertEquals(0.5F, AlloyFurnaceAutoClient.coolingBlueFuelProgress(CONTAINER_ID), 1e-6F,
                "stopped auto furnace keeps the paused fuel percentage for the blue bar");
        assertEquals(0.0F, AlloyFurnaceAutoClient.coolingBlueFuelProgress(CONTAINER_ID + 1), 1e-6F,
                "other container ids must not show the blue bar");

        AlloyFurnaceAutoClient.setFilterLocal(CONTAINER_ID, 0, new ItemStack(Items.IRON_INGOT));
        assertEquals(0.5F, AlloyFurnaceAutoClient.coolingBlueFuelProgress(CONTAINER_ID), 1e-6F,
                "optimistic filter edit must keep the paused fuel snapshot");

        AlloyFurnaceAutoClient.accept(new AlloyFurnaceAutoSyncPayload(BlockPos.ZERO, CONTAINER_ID, true,
                new AlloyFurnaceAutoSyncPayload.FuelPause(false, 0, 0), List.of()));
        assertEquals(0.0F, AlloyFurnaceAutoClient.coolingBlueFuelProgress(CONTAINER_ID), 1e-6F,
                "resumed furnace goes back to the vanilla orange bar");

        AlloyFurnaceAutoClient.accept(new AlloyFurnaceAutoSyncPayload(BlockPos.ZERO, CONTAINER_ID, false,
                new AlloyFurnaceAutoSyncPayload.FuelPause(true, 30, 60), List.of()));
        assertEquals(0.0F, AlloyFurnaceAutoClient.coolingBlueFuelProgress(CONTAINER_ID), 1e-6F,
                "manual mode never draws the blue bar");
    }

    @Test
    void defaultClientHooksNeverEnableAutoMode() {
        AlloyFurnaceAutoService.resetClientHooks();
        assertFalse(AlloyFurnaceAutoService.resolveAutoMode(CONTAINER_ID, null));
        assertFalse(AlloyFurnaceAutoService.shouldBlockQuickMove(CONTAINER_ID, null, 14));
        assertFalse(AlloyFurnaceAutoService.handleMenuClick(CONTAINER_ID, new ItemStack(Items.IRON_INGOT),
                ItemStack.EMPTY, null, null, 3, 0, ClickType.PICKUP));
    }

    @Test
    void clientMenuClicksBlockInsertionAndOptimisticallyUpdateFilter() {
        syncAutoMode(CONTAINER_ID, true);
        assertTrue(AlloyFurnaceAutoService.resolveAutoMode(CONTAINER_ID, null));
        assertFalse(AlloyFurnaceAutoService.resolveAutoMode(CONTAINER_ID + 1, null));

        ItemStack iron = new ItemStack(Items.IRON_INGOT, 16);
        // 拖/点到 3×3 网格：取消原版点击（item 不会落进客户端 SimpleContainer），并乐观写入该格幽灵过滤
        assertTrue(AlloyFurnaceAutoService.handleMenuClick(CONTAINER_ID, iron, ItemStack.EMPTY, null, null, 3, 0,
                ClickType.PICKUP), "client-side carried click on grid must be blocked");
        ItemStack filter = AlloyFurnaceAutoClient.filter(CONTAINER_ID, 3);
        assertFalse(filter.isEmpty(), "client optimistic filter must be updated");
        assertEquals(Items.IRON_INGOT, filter.getItem());
        assertEquals(1, filter.getCount());

        // 点到非网格炉内槽 9..13：一律拦截手动插入，且不写任何过滤
        assertTrue(AlloyFurnaceAutoService.handleMenuClick(CONTAINER_ID, iron, ItemStack.EMPTY, null, null, 9, 0,
                ClickType.PICKUP), "client-side carried click on fuel slot must be blocked");
        assertTrue(AlloyFurnaceAutoService.handleMenuClick(CONTAINER_ID, iron, ItemStack.EMPTY, null, null, 12, 0,
                ClickType.PICKUP), "client-side carried click on waste slot must be blocked");
        assertTrue(AlloyFurnaceAutoClient.filter(CONTAINER_ID, 2).isEmpty());
        assertEquals(Items.IRON_INGOT, AlloyFurnaceAutoClient.filter(CONTAINER_ID, 3).getItem());

        // 点到玩家背包槽：放行（不属于炉内 0..13）
        assertFalse(AlloyFurnaceAutoService.handleMenuClick(CONTAINER_ID, iron, new ItemStack(Items.STONE), null, null,
                30, 0, ClickType.PICKUP), "player inventory slots must stay untouched");

        // 空手点空的网格槽：清除该格幽灵过滤并拦截原版点击
        assertTrue(AlloyFurnaceAutoService.handleMenuClick(CONTAINER_ID, ItemStack.EMPTY, ItemStack.EMPTY, null, null,
                3, 0, ClickType.PICKUP), "empty-hand click on empty grid must clear the filter");
        assertTrue(AlloyFurnaceAutoClient.filter(CONTAINER_ID, 3).isEmpty());

        // 空手点非空网格槽：交给原版取出（与服务端同一套规则）
        assertFalse(AlloyFurnaceAutoService.handleMenuClick(CONTAINER_ID, ItemStack.EMPTY,
                new ItemStack(Items.IRON_INGOT), null, null, 3, 0, ClickType.PICKUP),
                "empty-hand click on an occupied grid slot must let vanilla extraction proceed");

        // QUICK_CRAFT 落在炉内槽：丢弃；QUICK_MOVE / CLONE / THROW 不在 clicked 层拦截
        assertTrue(AlloyFurnaceAutoService.handleMenuClick(CONTAINER_ID, iron, ItemStack.EMPTY, null, null, 3, 0,
                ClickType.QUICK_CRAFT));
        assertFalse(AlloyFurnaceAutoService.handleMenuClick(CONTAINER_ID, iron, ItemStack.EMPTY, null, null, 3, 0,
                ClickType.QUICK_MOVE));
        assertFalse(AlloyFurnaceAutoService.handleMenuClick(CONTAINER_ID, iron, ItemStack.EMPTY, null, null, 3, 0,
                ClickType.CLONE));
        assertFalse(AlloyFurnaceAutoService.handleMenuClick(CONTAINER_ID, iron, ItemStack.EMPTY, null, null, 3, 0,
                ClickType.THROW));
    }

    @Test
    void clientMenuWithoutAutoModeLeavesVanillaClicksAndQuickMoveAlone() {
        syncAutoMode(CONTAINER_ID, false);
        ItemStack iron = new ItemStack(Items.IRON_INGOT, 16);
        assertFalse(AlloyFurnaceAutoService.resolveAutoMode(CONTAINER_ID, null));
        assertFalse(AlloyFurnaceAutoService.handleMenuClick(CONTAINER_ID, iron, ItemStack.EMPTY, null, null, 3, 0,
                ClickType.PICKUP));
        assertFalse(AlloyFurnaceAutoService.shouldBlockQuickMove(CONTAINER_ID, null, 14));
        assertTrue(AlloyFurnaceAutoClient.filter(CONTAINER_ID, 3).isEmpty());
    }

    @Test
    void clientQuickMoveBlocksInventoryInsertionButAllowsFurnaceExtraction() {
        syncAutoMode(CONTAINER_ID, true);
        assertTrue(AlloyFurnaceAutoService.shouldBlockQuickMove(CONTAINER_ID, null, 14),
                "player inventory shift-click must be blocked on the client too");
        assertTrue(AlloyFurnaceAutoService.shouldBlockQuickMove(CONTAINER_ID, null, 49));
        for (int furnaceSlot = 0; furnaceSlot < AlloyFurnaceAutoRules.SLOT_COUNT; furnaceSlot++) {
            assertFalse(AlloyFurnaceAutoService.shouldBlockQuickMove(CONTAINER_ID, null, furnaceSlot),
                    "furnace slot " + furnaceSlot + " must still allow extraction via quickMoveStack");
        }
        assertFalse(AlloyFurnaceAutoService.shouldBlockQuickMove(CONTAINER_ID + 1, null, 14),
                "a different containerId must not be treated as auto mode");
    }
}