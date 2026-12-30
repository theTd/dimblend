package dimblend.experience.compat.coldsweat;

import com.momosoftworks.coldsweat.common.blockentity.HearthBlockEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * 锅炉/冷冻盒物品槽（1..9）的代理包装：当机器处于泵驱集中温控模式时，禁止任何方式放入物品，
 * 仅保留玩家手动取出已有物品的能力；脱离泵驱模式时自动恢复原槽位行为。
 */
public final class PumpLockedExtractOnlySlot extends Slot {

    private final Slot delegate;
    private final HearthBlockEntity blockEntity;

    public PumpLockedExtractOnlySlot(Slot delegate, HearthBlockEntity blockEntity) {
        super(delegate.container, delegate.getContainerSlot(), delegate.x, delegate.y);
        this.delegate = delegate;
        this.blockEntity = blockEntity;
        this.index = delegate.index;
    }

    @Override
    public boolean mayPlace(ItemStack stack) {
        if (PumpDrivenHvacAccess.isPumpAttached(this.blockEntity)) {
            return false;
        }
        return this.delegate.mayPlace(stack);
    }

    @Override
    public boolean mayPickup(Player player) {
        return this.delegate.mayPickup(player);
    }

    @Override
    public void setChanged() {
        this.delegate.setChanged();
    }

    @Override
    public int getMaxStackSize() {
        return this.delegate.getMaxStackSize();
    }

    @Override
    public int getMaxStackSize(ItemStack stack) {
        return this.delegate.getMaxStackSize(stack);
    }

    @Override
    public void onTake(Player player, ItemStack stack) {
        this.delegate.onTake(player, stack);
    }
}
