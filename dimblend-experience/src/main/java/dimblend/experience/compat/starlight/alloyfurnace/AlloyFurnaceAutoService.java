package dimblend.experience.compat.starlight.alloyfurnace;

import cn.leolezury.eternalstarlight.common.block.AlloyFurnaceBlock;
import cn.leolezury.eternalstarlight.common.block.entity.AlloyFurnaceBlockEntity;
import cn.leolezury.eternalstarlight.common.item.menu.AlloyFurnaceMenu;
import cn.leolezury.eternalstarlight.common.registry.ESBlocks;
import dimblend.experience.compat.starlight.alloyfurnace.network.AlloyFurnaceAutoSyncPayload;
import dimblend.experience.compat.starlight.alloyfurnace.network.AlloyFurnaceFilterPayload;
import java.util.Arrays;
import java.util.List;
import java.util.function.IntPredicate;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.WorldlyContainer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * 合金炉自动模式的公共粘合层：路由插入 / 快捷移动 / 菜单点击拦截 / 过滤同步 / 方块能力注册。
 *
 * <p>所有入口都只会在 ES（{@code eternal_starlight}）在场时被加载或调用（mixin 门控 + 注册门控）。</p>
 */
public final class AlloyFurnaceAutoService {

    private AlloyFurnaceAutoService() {
    }

    // ------------------------------------------------------------------ 客户端钩子（B4）

    /** 客户端乐观更新一格幽灵过滤的回调（由 {@code DimBlendClient} 在 ES 门控内安装）。 */
    @FunctionalInterface
    public interface ClientFilterSetter {
        void setFilter(int containerId, int slotIndex, ItemStack filter);
    }

    /**
     * 客户端菜单（{@code AlloyFurnaceMenu} 在客户端只包 {@code SimpleContainer(14)}，拿不到
     * {@code AlloyFurnaceBlockEntity}）解析自动模式 / 乐观更新过滤用的静态钩子。
     * 默认全部为空操作，保证公共侧不引用任何客户端类。
     */
    private static volatile IntPredicate clientAutoModeLookup = containerId -> false;
    private static volatile ClientFilterSetter clientFilterSetter = (containerId, slotIndex, filter) -> {
    };

    /** 由 {@code DimBlendClient} 在 {@code eternal_starlight} 门控内安装；传 null 恢复空操作。 */
    public static void installClientHooks(@Nullable IntPredicate autoModeLookup,
            @Nullable ClientFilterSetter filterSetter) {
        clientAutoModeLookup = autoModeLookup != null ? autoModeLookup : containerId -> false;
        clientFilterSetter = filterSetter != null ? filterSetter : (containerId, slotIndex, filter) -> {
        };
    }

    /** 测试 / 断线复位用：恢复默认空钩子。 */
    public static void resetClientHooks() {
        installClientHooks(null, null);
    }

    /** 自动模式解析：服务端看方块实体；客户端（furnace == null）查客户端同步缓存。 */
    public static boolean resolveAutoMode(int containerId, @Nullable AlloyFurnaceAutoAccess furnace) {
        if (furnace != null) {
            return furnace.dimblend$isAutoMode();
        }
        IntPredicate lookup = clientAutoModeLookup;
        return lookup != null && lookup.test(containerId);
    }

    /** {@code quickMoveStack} HEAD 拦截判定：自动模式下禁止把玩家背包槽（非 0..13）shift-click 塞进炉内。 */
    public static boolean shouldBlockQuickMove(int containerId, @Nullable AlloyFurnaceAutoAccess furnace, int slotIndex) {
        return resolveAutoMode(containerId, furnace) && !AlloyFurnaceAutoRules.isFurnaceSlot(slotIndex);
    }

    // ------------------------------------------------------------------ 物品身份键

    /** 以 item + components 判等的轻量键；同种不同组件视为不同物品。 */
    private static final class StackKey {
        private final ItemStack stack;

        private StackKey(ItemStack stack) {
            this.stack = stack;
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof StackKey key && ItemStack.isSameItemSameComponents(this.stack, key.stack);
        }

        @Override
        public int hashCode() {
            return ItemStack.hashItemAndComponents(this.stack);
        }
    }

    private static Object key(ItemStack stack) {
        return new StackKey(stack);
    }

    // ------------------------------------------------------------------ 视图 / 路由 / 插入取出

    private static AlloyFurnaceAutoRules.ContainerView view(Container container, AlloyFurnaceAutoAccess access) {
        return new AlloyFurnaceAutoRules.ContainerView() {
            @Override
            public boolean isEmpty(int slot) {
                return container.getItem(slot).isEmpty();
            }

            @Override
            @Nullable
            public Object kind(int slot) {
                ItemStack stack = container.getItem(slot);
                return stack.isEmpty() ? null : key(stack);
            }

            @Override
            public int count(int slot) {
                return container.getItem(slot).getCount();
            }

            @Override
            public int maxStack(int slot) {
                ItemStack stack = container.getItem(slot);
                int limit = container.getMaxStackSize();
                return stack.isEmpty() ? limit : Math.min(limit, stack.getMaxStackSize());
            }

            @Override
            @Nullable
            public Object filter(int grid) {
                ItemStack filter = access.dimblend$getFilter(grid);
                return filter.isEmpty() ? null : key(filter);
            }
        };
    }

    /** 自动模式路由目标物理槽；无处可去返回 -1。 */
    public static int routeSlot(AlloyFurnaceAutoAccess access, ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return -1;
        }
        Container container = (Container) access;
        return AlloyFurnaceAutoRules.route(view(container, access), key(stack), stack.getMaxStackSize(),
                AlloyFurnaceBlockEntity.isFuel(stack), AlloyFurnaceBlockEntity.isCoolingItem(stack),
                access.dimblend$getRr());
    }

    /**
     * 把 {@code stack} 尽量并入物理槽 {@code target}（仅同物品可堆叠 / 空槽）。
     *
     * @return 未插入的余量（全部插入返回 {@link ItemStack#EMPTY}）
     */
    public static ItemStack insertIntoSlot(AlloyFurnaceAutoAccess access, int target, ItemStack stack, boolean simulate) {
        if (stack == null || stack.isEmpty()) {
            return ItemStack.EMPTY;
        }
        Container container = (Container) access;
        AlloyFurnaceAutoRules.ContainerView view = view(container, access);
        int room = AlloyFurnaceAutoRules.room(view, target, key(stack), stack.getMaxStackSize());
        if (room <= 0) {
            return stack;
        }
        int moved = Math.min(room, stack.getCount());
        if (!simulate) {
            ItemStack existing = container.getItem(target);
            ItemStack result = existing.isEmpty()
                    ? stack.copyWithCount(moved)
                    : existing.copyWithCount(existing.getCount() + moved);
            container.setItem(target, result);
            if (access.dimblend$isAutoMode() && AlloyFurnaceAutoRules.isGridSlot(target)) {
                access.dimblend$setRr(AlloyFurnaceAutoRules.nextRrStart(access.dimblend$getRr(), target));
            }
            access.dimblend$markChanged();
        }
        return moved >= stack.getCount() ? ItemStack.EMPTY : stack.copyWithCount(stack.getCount() - moved);
    }

    /** 从物理槽 {@code slot} 取出最多 {@code amount} 件。 */
    public static ItemStack extractFromSlot(AlloyFurnaceAutoAccess access, int slot, int amount, boolean simulate) {
        if (amount <= 0 || !AlloyFurnaceAutoRules.isFurnaceSlot(slot)) {
            return ItemStack.EMPTY;
        }
        Container container = (Container) access;
        ItemStack existing = container.getItem(slot);
        if (existing.isEmpty()) {
            return ItemStack.EMPTY;
        }
        int take = Math.min(amount, existing.getCount());
        ItemStack out = existing.copyWithCount(take);
        if (!simulate) {
            container.setItem(slot, take >= existing.getCount()
                    ? ItemStack.EMPTY
                    : existing.copyWithCount(existing.getCount() - take));
            access.dimblend$markChanged();
        }
        return out;
    }

    /** 虚拟槽映射 = 物理槽列表（按面与自动模式动态选择）。 */
    public static int[] slotsForFace(@Nullable Direction side, boolean autoMode) {
        if (side == null) {
            return AlloyFurnaceAutoRules.slotsAll();
        }
        if (side == Direction.DOWN) {
            return AlloyFurnaceAutoRules.slotsDown();
        }
        if (side == Direction.UP && !autoMode) {
            return AlloyFurnaceAutoRules.slotsGrid();
        }
        return autoMode ? AlloyFurnaceAutoRules.slotsAutoInputs() : AlloyFurnaceAutoRules.slotsHorizontalInputs();
    }

    // ------------------------------------------------------------------ WorldlyContainer 面规则（mixin 调用）

    /** {@code canPlaceItemThroughFace} 的 RETURN 修正：{@code original} 为 ES 原逻辑结果。 */
    public static boolean adjustCanPlaceThroughFace(AlloyFurnaceBlockEntity be, int index, ItemStack stack,
            @Nullable Direction side, boolean original) {
        AlloyFurnaceAutoAccess access = (AlloyFurnaceAutoAccess) (Object) be;
        if (access.dimblend$isAutoMode()) {
            if (side == Direction.DOWN) {
                return false;
            }
            return index >= 0 && index == routeSlot(access, stack);
        }
        if (index >= AlloyFurnaceAutoRules.MAIN_OUTPUT_SLOT) {
            return false;
        }
        if (side == Direction.DOWN) {
            return false;
        }
        if (AlloyFurnaceAutoRules.isGridSlot(index) && side != null && side != Direction.UP
                && (AlloyFurnaceBlockEntity.isFuel(stack) || AlloyFurnaceBlockEntity.isCoolingItem(stack))) {
            return false;
        }
        return original;
    }

    /** {@code canTakeItemThroughFace} 的完整判定（自动开/关两套口径）。 */
    public static boolean canExtractThroughFace(AlloyFurnaceAutoAccess access, @Nullable Direction facing, int index,
            @Nullable Direction side) {
        if (!AlloyFurnaceAutoRules.isFurnaceSlot(index)) {
            return false;
        }
        if (access.dimblend$isAutoMode()) {
            return (side == null || side == Direction.DOWN) && index >= AlloyFurnaceAutoRules.MAIN_OUTPUT_SLOT;
        }
        if (side == null) {
            return true;
        }
        if (side == Direction.DOWN) {
            return index >= AlloyFurnaceAutoRules.MAIN_OUTPUT_SLOT;
        }
        if (side == Direction.UP) {
            return index < AlloyFurnaceAutoRules.GRID_COUNT;
        }
        boolean frontOrBack = facing != null && side.getAxis() == facing.getAxis();
        return frontOrBack ? index == AlloyFurnaceAutoRules.FUEL_SLOT : index == AlloyFurnaceAutoRules.COOLANT_SLOT;
    }

    // ------------------------------------------------------------------ 菜单交互

    /**
     * 自动模式下的 {@code clicked} 拦截判定（客户端与服务端都会走到；返回 true 表示丢弃这次原版点击）。
     */
    public static boolean handleMenuClick(AlloyFurnaceMenu menu, @Nullable AlloyFurnaceAutoAccess furnace, Player player,
            int slotId, int button, ClickType clickType) {
        ItemStack slotStack = AlloyFurnaceAutoRules.isFurnaceSlot(slotId) && slotId < menu.slots.size()
                ? menu.getSlot(slotId).getItem()
                : ItemStack.EMPTY;
        return handleMenuClick(menu.containerId, menu.getCarried(), slotStack, player, furnace, slotId, button,
                clickType);
    }

    /**
     * {@link #handleMenuClick(AlloyFurnaceMenu, AlloyFurnaceAutoAccess, Player, int, int, ClickType)} 的纯逻辑重载：
     * 不依赖具体菜单 / 玩家实现，双端共用同一套规则，便于单测直接覆盖客户端（{@code furnace == null}）路径。
     */
    public static boolean handleMenuClick(int containerId, @Nullable ItemStack carried, @Nullable ItemStack slotItem,
            @Nullable Player player, @Nullable AlloyFurnaceAutoAccess furnace, int slotId, int button,
            ClickType clickType) {
        if (!resolveAutoMode(containerId, furnace)) {
            return false;
        }
        if (!AlloyFurnaceAutoRules.isFurnaceSlot(slotId)) {
            return false;
        }
        switch (clickType) {
            case PICKUP -> {
                if (carried != null && !carried.isEmpty()) {
                    // 手动插入任何炉内槽 0..13 一律丢弃；落在 3×3 网格时改设为该格幽灵过滤。
                    if (AlloyFurnaceAutoRules.isGridSlot(slotId)) {
                        applyFilterClick(containerId, player, furnace, slotId, carried);
                    }
                    return true;
                }
                // 空手：空的网格槽 → 清除该格幽灵过滤；非空网格槽与其它炉内槽交给原版取出
                if (AlloyFurnaceAutoRules.isGridSlot(slotId) && (slotItem == null || slotItem.isEmpty())) {
                    applyFilterClick(containerId, player, furnace, slotId, ItemStack.EMPTY);
                    return true;
                }
                return false;
            }
            case QUICK_MOVE -> {
                // 交给原版 doClick -> quickMoveStack（mixin 注入）：炉内槽 0..13 仍可按 ES 原逻辑取出到背包，
                // 背包槽 14..49 禁止手动 shift-click 塞入炉内。
                return false;
            }
            case SWAP -> {
                // 快捷栏兑换：热键槽非空会把物品塞进炉内 → 拦截；热键槽为空只是把炉内物品换出 → 放行。
                if (button >= 0 && (button < 9 || button == 40) && player != null) {
                    ItemStack swapStack = player.getInventory().getItem(button);
                    if (swapStack != null && !swapStack.isEmpty()) {
                        return true;
                    }
                }
                return false;
            }
            case CLONE -> {
                return false;
            }
            case QUICK_CRAFT -> {
                // 拖拽分配：落在炉内槽（0..13）上的分配一律丢弃
                return true;
            }
            default -> {
                // THROW / PICKUP_ALL 等放行
                return false;
            }
        }
    }

    private static void applyFilterClick(int containerId, @Nullable Player player, @Nullable AlloyFurnaceAutoAccess furnace,
            int grid, ItemStack stack) {
        if (furnace != null) {
            // 服务端：写方块实体并广播同步给所有打开该菜单的玩家
            applyFilterIfServer(player, furnace, grid, stack);
            return;
        }
        // 客户端：菜单只包 SimpleContainer，乐观更新本地过滤缓存（服务端随后以同步包确认）
        ClientFilterSetter setter = clientFilterSetter;
        if (setter != null) {
            setter.setFilter(containerId, grid, stack);
        }
    }

    private static void applyFilterIfServer(Player player, AlloyFurnaceAutoAccess furnace, int grid, ItemStack stack) {
        if (player instanceof ServerPlayer serverPlayer && serverPlayer.level() instanceof ServerLevel level) {
            applyFilter(level, furnace, grid, stack);
        }
    }

    /** 设置/清除一格幽灵过滤并广播同步（服务端）。 */
    public static void applyFilter(ServerLevel level, AlloyFurnaceAutoAccess furnace, int grid, ItemStack stack) {
        if (!AlloyFurnaceAutoRules.isGridSlot(grid)) {
            return;
        }
        ItemStack desired = stack == null || stack.isEmpty() ? ItemStack.EMPTY : stack.copyWithCount(1);
        if (ItemStack.matches(furnace.dimblend$getFilter(grid), desired)) {
            return;
        }
        furnace.dimblend$setFilter(grid, desired);
        furnace.dimblend$markChanged();
        broadcastSync(level, (AlloyFurnaceBlockEntity) (Object) furnace);
    }

    /** 菜单按钮：id 0 为单向开启自动模式；返回 true 表示已处理。 */
    public static boolean handleMenuButton(AlloyFurnaceMenu menu, @Nullable AlloyFurnaceAutoAccess furnace, Player player,
            int id) {
        if (furnace == null || id != AlloyFurnaceAutoRules.BUTTON_ID_AUTO_MODE) {
            return false;
        }
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return true;
        }
        if (!furnace.dimblend$tryEnableAutoMode()) {
            return true;
        }
        furnace.dimblend$markChanged();
        if (serverPlayer.level() instanceof ServerLevel level) {
            broadcastSync(level, (AlloyFurnaceBlockEntity) (Object) furnace);
        }
        return true;
    }

    // ------------------------------------------------------------------ 网络

    /** 把同一座合金炉的自动模式状态发给所有正打开它菜单的玩家。 */
    public static void broadcastSync(ServerLevel level, AlloyFurnaceBlockEntity be) {
        AlloyFurnaceAutoAccess access = (AlloyFurnaceAutoAccess) (Object) be;
        BlockPos pos = be.getBlockPos();
        for (ServerPlayer player : level.players()) {
            if (!(player.containerMenu instanceof AlloyFurnaceMenu menu)) {
                continue;
            }
            AlloyFurnaceAutoAccess menuFurnace = ((AlloyFurnaceMenuAutoAccess) menu).dimblend$getAutoFurnace();
            if (menuFurnace == access) {
                PacketDistributor.sendToPlayer(player, syncPayload(access, pos, menu.containerId));
            }
        }
    }

    /**
     * 方块实体 tick 检测到 {@code stopped} / 暂停燃料 / 自动模式变化后调用：状态变化即推给所有
     * 正打开该界面的玩家，保证挂机等待进入/退出停机时 UI 蓝色燃料条与 BER 蓝焰实时切换。
     */
    public static void broadcastStateChange(Level level, AlloyFurnaceBlockEntity be) {
        if (level instanceof ServerLevel serverLevel) {
            broadcastSync(serverLevel, be);
        }
    }

    private static AlloyFurnaceAutoSyncPayload syncPayload(AlloyFurnaceAutoAccess access, BlockPos pos,
            int containerId) {
        AlloyFurnaceAutoSyncPayload.FuelPause pause = new AlloyFurnaceAutoSyncPayload.FuelPause(
                access.dimblend$isStopped(), access.dimblend$getPausedLitTicks(),
                access.dimblend$getPausedTotalLitTicks());
        return new AlloyFurnaceAutoSyncPayload(pos, containerId, access.dimblend$isAutoMode(), pause,
                Arrays.asList(access.dimblend$copyFilters()));
    }

    public static void onContainerOpen(PlayerContainerEvent.Open event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        if (!(event.getContainer() instanceof AlloyFurnaceMenu menu)) {
            return;
        }
        AlloyFurnaceAutoAccess furnace = ((AlloyFurnaceMenuAutoAccess) menu).dimblend$getAutoFurnace();
        if (furnace == null) {
            return;
        }
        AlloyFurnaceBlockEntity be = (AlloyFurnaceBlockEntity) (Object) furnace;
        PacketDistributor.sendToPlayer(player, syncPayload(furnace, be.getBlockPos(), menu.containerId));
    }

    public static void handleFilterPacket(ServerPlayer player, AlloyFurnaceFilterPayload payload) {
        if (!(player.containerMenu instanceof AlloyFurnaceMenu menu)) {
            return;
        }
        if (menu.containerId != payload.containerId()) {
            return;
        }
        if (!menu.stillValid(player)) {
            return;
        }
        if (!AlloyFurnaceAutoRules.isGridSlot(payload.gridSlot())) {
            return;
        }
        AlloyFurnaceAutoAccess furnace = ((AlloyFurnaceMenuAutoAccess) menu).dimblend$getAutoFurnace();
        if (furnace == null || !furnace.dimblend$isAutoMode()) {
            return;
        }
        if (!(player.level() instanceof ServerLevel level)) {
            return;
        }
        applyFilter(level, furnace, payload.gridSlot(), payload.stack());
    }

    // ------------------------------------------------------------------ 方块能力

    public static void onRegisterCapabilities(RegisterCapabilitiesEvent event) {
        event.registerBlock(Capabilities.ItemHandler.BLOCK, AlloyFurnaceAutoService::resolveItemHandler,
                ESBlocks.ALLOY_FURNACE.get(), ESBlocks.WAXED_ALLOY_FURNACE.get(),
                ESBlocks.OXIDIZED_ALLOY_FURNACE.get());
    }

    @Nullable
    public static IItemHandler resolveItemHandler(Level level, BlockPos pos, BlockState state,
            @Nullable BlockEntity blockEntity, @Nullable Direction side) {
        if (!(state.getBlock() instanceof AlloyFurnaceBlock block)) {
            return null;
        }
        WorldlyContainer container = block.getContainer(state, level, pos);
        if (container instanceof AlloyFurnaceBlockEntity be) {
            return new AlloyFurnaceItemHandler(be, (AlloyFurnaceAutoAccess) (Object) be, side);
        }
        return null;
    }
}