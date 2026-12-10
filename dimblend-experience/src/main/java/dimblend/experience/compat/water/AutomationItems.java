package dimblend.experience.compat.water;

import com.google.common.collect.MapMaker;
import java.util.concurrent.ConcurrentMap;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.IItemHandlerModifiable;

public class AutomationItems implements IItemHandler {
    private static final ConcurrentMap<IItemHandler, IItemHandler> HANDLERS =
            new MapMaker().weakKeys().weakValues().makeMap();

    private final IItemHandler delegate;

    private AutomationItems(IItemHandler delegate) {
        this.delegate = delegate;
    }

    public static IItemHandler guard(IItemHandler handler) {
        if (handler instanceof AutomationItems) {
            return handler;
        }
        return HANDLERS.computeIfAbsent(handler, inventory -> inventory instanceof IItemHandlerModifiable modifiable
                ? new Modifiable(modifiable) : new AutomationItems(inventory));
    }

    @Override
    public int getSlots() {
        return delegate.getSlots();
    }

    @Override
    public ItemStack getStackInSlot(int slot) {
        return delegate.getStackInSlot(slot);
    }

    @Override
    public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
        return WaterItems.dirty(stack) ? stack : delegate.insertItem(slot, stack, simulate);
    }

    @Override
    public ItemStack extractItem(int slot, int amount, boolean simulate) {
        return WaterItems.dirty(delegate.getStackInSlot(slot))
                ? ItemStack.EMPTY : delegate.extractItem(slot, amount, simulate);
    }

    @Override
    public int getSlotLimit(int slot) {
        return delegate.getSlotLimit(slot);
    }

    @Override
    public boolean isItemValid(int slot, ItemStack stack) {
        return !WaterItems.dirty(stack) && delegate.isItemValid(slot, stack);
    }

    private static final class Modifiable extends AutomationItems implements IItemHandlerModifiable {
        private final IItemHandlerModifiable modifiable;

        private Modifiable(IItemHandlerModifiable delegate) {
            super(delegate);
            modifiable = delegate;
        }

        @Override
        public void setStackInSlot(int slot, ItemStack stack) {
            // The setter has no remainder contract. Leave legacy writes and rollback to the caller.
            modifiable.setStackInSlot(slot, stack);
        }
    }
}
