package dimblend.experience.compat.starlight.alloyfurnace;

import cn.leolezury.eternalstarlight.common.block.entity.AlloyFurnaceBlockEntity;
import javax.annotation.Nullable;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.IItemHandler;

/**
 * 合金炉的 {@code IItemHandler} 方块能力：虚拟槽位随「面 + 自动模式」动态变化。
 *
 * <ul>
 *   <li><b>自动模式 ON</b>：DOWN 暴露 {11,12,13}（仅抽）；null 暴露 0..13；其余面暴露 {0..10,12,13}，
 *       {@code insertItem} 只接受路由目标槽（{@code slot == route(stack)}），非 DOWN 面一律不可抽。</li>
 *   <li><b>自动模式 OFF</b>：保持 ES 语义并修两处：DOWN 禁止插入；水平面按类别插入
 *       （燃料→9、冷却物→10、非燃料非冷却的原料→0..8 并遵守 ES 原版 top-up 规则）。抽出口径与 ES 一致。</li>
 * </ul>
 */
public final class AlloyFurnaceItemHandler implements IItemHandler {

    private final AlloyFurnaceBlockEntity be;
    private final AlloyFurnaceAutoAccess access;
    @Nullable
    private final Direction side;

    public AlloyFurnaceItemHandler(AlloyFurnaceBlockEntity be, AlloyFurnaceAutoAccess access, @Nullable Direction side) {
        this.be = be;
        this.access = access;
        this.side = side;
    }

    private int[] mapping() {
        return AlloyFurnaceAutoService.slotsForFace(this.side, this.access.dimblend$isAutoMode());
    }

    private int physicalSlot(int virtualSlot) {
        int[] map = mapping();
        if (virtualSlot < 0 || virtualSlot >= map.length) {
            return -1;
        }
        return map[virtualSlot];
    }

    @Override
    public int getSlots() {
        return mapping().length;
    }

    @Override
    public ItemStack getStackInSlot(int slot) {
        int phys = physicalSlot(slot);
        return phys < 0 ? ItemStack.EMPTY : this.be.getItem(phys);
    }

    @Override
    public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
        if (stack == null || stack.isEmpty()) {
            return ItemStack.EMPTY;
        }
        if (this.side == Direction.DOWN) {
            return stack;
        }
        int phys = physicalSlot(slot);
        if (phys < 0) {
            return stack;
        }
        if (this.access.dimblend$isAutoMode()) {
            int target = AlloyFurnaceAutoService.routeSlot(this.access, stack);
            if (target < 0 || target != phys) {
                return stack;
            }
            return AlloyFurnaceAutoService.insertIntoSlot(this.access, phys, stack, simulate);
        }
        if (!acceptsAutoOff(phys, stack)) {
            return stack;
        }
        return AlloyFurnaceAutoService.insertIntoSlot(this.access, phys, stack, simulate);
    }

    private boolean acceptsAutoOff(int phys, ItemStack stack) {
        if (phys < 0 || phys >= AlloyFurnaceAutoRules.SLOT_COUNT) {
            return false;
        }
        if (phys >= AlloyFurnaceAutoRules.MAIN_OUTPUT_SLOT) {
            return false;
        }
        if (this.side == Direction.DOWN) {
            return false;
        }
        boolean burnable = AlloyFurnaceBlockEntity.isFuel(stack);
        boolean coolant = AlloyFurnaceBlockEntity.isCoolingItem(stack);
        if (phys == AlloyFurnaceAutoRules.FUEL_SLOT) {
            return burnable;
        }
        if (phys == AlloyFurnaceAutoRules.COOLANT_SLOT) {
            return coolant;
        }
        if (this.side == Direction.UP || this.side == null) {
            return this.be.canPlaceItemThroughFace(phys, stack, Direction.UP);
        }
        if (burnable || coolant) {
            return false;
        }
        return this.be.canPlaceItemThroughFace(phys, stack, this.side);
    }

    @Override
    public ItemStack extractItem(int slot, int amount, boolean simulate) {
        if (amount <= 0) {
            return ItemStack.EMPTY;
        }
        int phys = physicalSlot(slot);
        if (phys < 0) {
            return ItemStack.EMPTY;
        }
        Direction facing = this.be.getBlockState()
                .getOptionalValue(cn.leolezury.eternalstarlight.common.block.AlloyFurnaceBlock.FACING).orElse(null);
        if (!AlloyFurnaceAutoService.canExtractThroughFace(this.access, facing, phys, this.side)) {
            return ItemStack.EMPTY;
        }
        return AlloyFurnaceAutoService.extractFromSlot(this.access, phys, amount, simulate);
    }

    @Override
    public int getSlotLimit(int slot) {
        int phys = physicalSlot(slot);
        if (phys < 0) {
            return 0;
        }
        ItemStack existing = this.be.getItem(phys);
        int limit = this.be.getMaxStackSize();
        return existing.isEmpty() ? limit : Math.min(limit, existing.getMaxStackSize());
    }

    @Override
    public boolean isItemValid(int slot, ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        return insertItem(slot, stack, true).getCount() < stack.getCount();
    }
}