package dimblend.blocks.compat.enderstorage;

import java.util.function.Supplier;

import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.IItemHandlerModifiable;
import net.neoforged.neoforge.items.ItemHandlerHelper;
import net.neoforged.neoforge.items.wrapper.InvWrapper;

/** Never expose InvWrapper or a backing stack, even to callers that cached the unlocked handler. */
final class TrainChestHandler implements IItemHandlerModifiable {
    private final int slots;
    private final Supplier<? extends Container> channel;
    private final Supplier<TrainChestStatus> status;

    TrainChestHandler(int slots, Supplier<? extends Container> channel, Supplier<TrainChestStatus> status) {
        this.slots = slots;
        this.channel = channel;
        this.status = status;
    }

    boolean writable() {
        return status.get() == TrainChestStatus.NORMAL;
    }

    private InvWrapper inventory() {
        return new InvWrapper(channel.get());
    }

    int comparatorOutput() {
        return status.get().usesChannel() ? ItemHandlerHelper.calcRedstoneFromInventory(inventory()) : 0;
    }

    @Override
    public int getSlots() {
        return slots;
    }

    @Override
    public ItemStack getStackInSlot(int slot) {
        return writable() ? inventory().getStackInSlot(slot).copy() : ItemStack.EMPTY;
    }

    @Override
    public void setStackInSlot(int slot, ItemStack stack) {
        if (writable()) {
            inventory().setStackInSlot(slot, stack.copy());
        }
    }

    @Override
    public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
        if (!writable()) {
            return stack;
        }
        ItemStack input = stack.copy();
        ItemStack remainder = inventory().insertItem(slot, input, simulate);
        return remainder == input ? stack : remainder;
    }

    @Override
    public ItemStack extractItem(int slot, int amount, boolean simulate) {
        return writable() ? inventory().extractItem(slot, amount, simulate).copy() : ItemStack.EMPTY;
    }

    @Override
    public int getSlotLimit(int slot) {
        return Item.DEFAULT_MAX_STACK_SIZE;
    }

    @Override
    public boolean isItemValid(int slot, ItemStack stack) {
        return writable() && inventory().isItemValid(slot, stack);
    }
}
