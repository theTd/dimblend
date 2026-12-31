package dimblend.experience.compat.coldsweat;

import com.momosoftworks.coldsweat.core.init.ModBlockEntities;
import net.minecraft.core.Direction;
import net.minecraft.world.WorldlyContainer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.items.wrapper.SidedInvWrapper;
import org.jetbrains.annotations.Nullable;

/**
 * 为 Cold Sweat 2.4.2 的锅炉（{@code BoilerBlockEntity}）、冷冻盒（{@code IceboxBlockEntity}）与
 * 炉膛（{@code HearthBlockEntity}）补齐 NeoForge {@link Capabilities.ItemHandler#BLOCK} 能力，
 * 使 Create 物品物流（安山/黄铜漏斗、溜槽、打包机、库存链路等）与原版漏斗保持一致的侧面/上下接入行为。
 *
 * <p>Cold Sweat 自身仅注册了 {@code FluidHandler}，未注册 {@code ItemHandler}，导致原版漏斗走
 * {@link WorldlyContainer} 回退可用而 Create 物流全部识别不到容器。本类使用 {@link ColdSweatSidedItemHandler}
 * 包装这三类方块实体，在完全遵循原版 {@code WorldlyContainer} 槽位规则的同时：</p>
 * <ul>
 *   <li>对 {@code side == null} 安全兜底（不调用 {@code getSlotsForFace(null)} 避免 NPE），并照样校验
 *       {@code canTakeItemThroughFace}；</li>
 *   <li>在锅炉/冷冻盒处于泵驱集中温控模式时，即便外部以 {@code side == null} 查询也绝不暴露或允许存取物品槽 1..9；</li>
 *   <li>令 {@code isItemValid} 与 {@code insertItem} 同样校验 {@code canPlaceItemThroughFace}，避免过滤/预检误放行。</li>
 * </ul>
 */
public final class ColdSweatItemCapabilities {

    private ColdSweatItemCapabilities() {
    }

    public static void register(IEventBus modEventBus) {
        modEventBus.addListener(ColdSweatItemCapabilities::onRegisterCapabilities);
    }

    private static void onRegisterCapabilities(RegisterCapabilitiesEvent event) {
        event.registerBlockEntity(Capabilities.ItemHandler.BLOCK, ModBlockEntities.BOILER.value(),
                ColdSweatSidedItemHandler::new);
        event.registerBlockEntity(Capabilities.ItemHandler.BLOCK, ModBlockEntities.ICEBOX.value(),
                ColdSweatSidedItemHandler::new);
        event.registerBlockEntity(Capabilities.ItemHandler.BLOCK, ModBlockEntities.HEARTH.value(),
                ColdSweatSidedItemHandler::new);
    }

    /**
     * 面向 Cold Sweat 温控容器的受控 {@link SidedInvWrapper}（公开静态类便于独立单测验证）。
     */
    public static final class ColdSweatSidedItemHandler extends SidedInvWrapper {

        private final boolean hasItemSlots;

        public ColdSweatSidedItemHandler(WorldlyContainer inv, @Nullable Direction side) {
            super(inv, side);
            this.hasItemSlots = inv.getContainerSize() > 1;
        }

        private boolean isNullSidePumpLocked() {
            return this.side == null && this.hasItemSlots && PumpDrivenHvacAccess.isPumpAttached(this.inv);
        }

        private int resolveInvSlot(int wrapperSlot) {
            if (this.side == null) {
                int limit = isNullSidePumpLocked()
                        ? Math.min(1, this.inv.getContainerSize())
                        : this.inv.getContainerSize();
                return wrapperSlot >= 0 && wrapperSlot < limit ? wrapperSlot : -1;
            }
            return getSlot(this.inv, wrapperSlot, this.side);
        }

        @Override
        public int getSlots() {
            if (isNullSidePumpLocked()) {
                return Math.min(1, this.inv.getContainerSize());
            }
            return super.getSlots();
        }

        @Override
        public ItemStack getStackInSlot(int slot) {
            if (isNullSidePumpLocked() && slot != 0) {
                return ItemStack.EMPTY;
            }
            return super.getStackInSlot(slot);
        }

        @Override
        public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            if (isNullSidePumpLocked() && slot != 0) {
                return stack;
            }
            return super.insertItem(slot, stack, simulate);
        }

        @Override
        public void setStackInSlot(int slot, ItemStack stack) {
            if (isNullSidePumpLocked() && slot != 0) {
                return;
            }
            super.setStackInSlot(slot, stack);
        }

        @Override
        public ItemStack extractItem(int slot, int amount, boolean simulate) {
            if (amount <= 0) {
                return ItemStack.EMPTY;
            }
            int invSlot = resolveInvSlot(slot);
            if (invSlot == -1) {
                return ItemStack.EMPTY;
            }
            ItemStack inSlot = this.inv.getItem(invSlot);
            if (inSlot.isEmpty()) {
                return ItemStack.EMPTY;
            }
            Direction checkSide = this.side != null ? this.side : Direction.DOWN;
            if (!this.inv.canTakeItemThroughFace(invSlot, inSlot, checkSide)) {
                return ItemStack.EMPTY;
            }
            return super.extractItem(slot, amount, simulate);
        }

        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            int invSlot = resolveInvSlot(slot);
            if (invSlot == -1) {
                return false;
            }
            return this.inv.canPlaceItemThroughFace(invSlot, stack, this.side)
                    && this.inv.canPlaceItem(invSlot, stack);
        }
    }
}
